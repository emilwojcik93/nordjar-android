// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

import com.limelight.R;
import com.limelight.nvstream.jni.MoonBridge;

import java.io.IOException;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;

/**
 * Runs while a car is awaited or connected: the server, and while a car is connected a display "Volvo Sensus"
 * with its encoder. Nightjar puts its stream on that display like on a monitor. For a car with the bit "display" the
 * picture of the computer can go to the car directly: then nothing draws on the display and nothing is encoded.
 */
public final class CarService extends Service implements CarServer.Host {
    private static final String STOP = "net.ihuprobe.stream.CAR_STOP";
    /** Nightjar keeps its settings for a screen by its name: it must never change. */
    static final String DISPLAY_NAME = "Volvo Sensus";
    /**
     * The display stays this long after the car has gone, so that a short break does not move the stream: moving it
     * starts a new stream.
     */
    private static final long GRACE_MS = 30000;
    /** While another app has the port: how long until the next try. */
    static final long PORT_AGAIN_MS = 5000;

    // Read by the screens of the same process.
    static volatile CarServer server;
    static volatile boolean portTaken;
    /** The display for the car, or -1. */
    static volatile int displayId = -1;
    static volatile int width;
    static volatile int height;
    static volatile int fps;
    static volatile Numbers numbers;
    static volatile LinkNumbers link;
    static volatile CarService self;
    /** The car that is connected, or was a moment ago, is a display. */
    static volatile boolean displayCar;
    /** The token hash of the last accepted car. */
    static volatile String carHash = "";
    /** The running stream: its size (0: none), and the picture of the computer if it goes directly. */
    static volatile int streamWidth;
    static volatile int streamHeight;
    static volatile CarPicture picture;
    /** The test without a computer or the delay measurement, or null. */
    static volatile CarSource test;
    /** A display car may be away this long during a stream (docs: 60 s). */
    private static final long DISPLAY_GRACE_MS = 60000;

    private CarSettings settings;
    private SharedPreferences.OnSharedPreferenceChangeListener changed;
    /** {pictures, bytes} of the direct picture at the last reading. */
    private long[] direct = new long[2];
    /** The screen, its {lost, host time sum, host time count, ..} at the last reading, and its last host time. */
    private CarLink.Screen counted;
    private long[] countsBefore;
    private long hostMs = -1;

    private HandlerThread thread;
    private Handler handler;
    private VirtualDisplay display;
    private Encoder encoder;
    /** Takes the pictures of the display while no encoder does, so that the display is never off. */
    private ImageReader idle;

    private long[] totals = new long[8];
    private long[] encoded = new long[2];
    private long[] logTotals = new long[8];
    private long[] logEncoded = new long[2];
    private long read;
    private long logged;
    private long queueMost;
    private long ackMost;
    private CarMetrics metrics;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Journal.start(this);
        thread = new HandlerThread("car-video");
        thread.start();
        handler = new Handler(thread.getLooper());
        self = this;
        settings = new CarSettings(this);
        metrics = new CarMetrics(new CarMetrics.Out() {
            @Override public boolean on() {
                return settings.metrics();
            }

            @Override public void journal(String line) {
                Journal.say(line);
            }

            @Override public boolean car(String text) {
                CarServer s = server;
                return s != null && s.metrics(text);
            }
        });
        changed = (p, key) -> handler.post(() -> {
            if ("remoteLog".equals(key)) {
                remoteLog();
            }
            apply();
        });
        settings.preferences().registerOnSharedPreferenceChangeListener(changed);
        remoteLog();
    }

    private void remoteLog() {
        if (settings.remoteLog()) {
            RemoteLog.start(this);
        } else {
            RemoteLog.stop();
        }
    }

    /** SETTINGS to the car; the size of the display, and of a running test, follow the settings and CAPS. */
    private void apply() {
        CarServer s = server;
        if (s == null) {
            return;
        }
        s.settings(settings.message(CarLink.phoneTaken()));
        Plan plan = CarLink.plan(this);
        if (displayCar && plan != null && streamWidth == 0 && display != null) {
            show(plan.width, plan.height);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            CarLink.setOn(this, false);
            return START_NOT_STICKY;
        }
        try {
            startForeground(0x1c4, running(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } catch (RuntimeException e) {
            Journal.error("start", e);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (server == null) {
            handler.removeCallbacks(listen);
            handler.post(listen);
        }
        return START_NOT_STICKY;
    }

    private boolean backToStream;

    /** The text of the notification that shows. */
    private String shown = "";

    /** The notification of the service: what the link does now, and a button that switches it off. */
    private Notification running() {
        shown = portTaken ? getString(R.string.car_port_taken)
                : server != null && server.connected() ? getString(R.string.car_connected_notification, width, height)
                : getString(R.string.car_waiting_notification);
        Notification.Builder n = notification("car", portTaken ? getString(R.string.car_title) : shown);
        if (portTaken) {
            // It says what to do: in the text, which can be read as a whole.
            n.setContentText(shown).setStyle(new Notification.BigTextStyle().bigText(shown));
        }
        // By name: the screen of the car's settings comes with the screens.
        Intent car = new Intent().setClassName(this, "net.ihuprobe.stream.car.CarSettingsActivity");
        // With a direct stream, a tap goes back to it: it runs on while the app is away.
        return n.setContentIntent(CarLink.direct() ? com.limelight.utils.ServerHelper.returnToStream(this)
                : PendingIntent.getActivity(this, 2, car, PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, getString(R.string.car_stop),
                        PendingIntent.getService(this, 1, new Intent(this, CarService.class).setAction(STOP),
                                PendingIntent.FLAG_IMMUTABLE)).build())
                .build();
    }

    private void notifyState() {
        String before = shown;
        boolean back = backToStream;
        Notification n = running();
        backToStream = CarLink.direct();
        if (!shown.equals(before) || back != backToStream) {
            getSystemService(NotificationManager.class).notify(0x1c4, n);
        }
    }

    /** Opens the port; while another app holds it, tries again. */
    private final Runnable listen = new Runnable() {
        @Override
        public void run() {
            if (server != null) {
                return;
            }
            CarServer next = new CarServer(CarService.this, CarService.this);
            try {
                next.start();
            } catch (IOException e) {
                if (!portTaken) {
                    portTaken = true;
                    Journal.say("port " + CarServer.PORT + " is taken (another app?): " + e);
                    notifyState();
                }
                handler.postDelayed(this, PORT_AGAIN_MS);
                return;
            }
            portTaken = false;
            server = next;
            next.settings(settings.message(CarLink.phoneTaken()));
            notifyState();
            read = logged = SystemClock.elapsedRealtime();
            handler.removeCallbacks(statistics);
            handler.postDelayed(statistics, 1000);
        }
    };

    private final Runnable statistics = new Runnable() {
        @Override
        public void run() {
            CarServer s = server;
            if (s == null) {
                return;
            }
            long now = SystemClock.elapsedRealtime();
            long[] total = s.totals();
            long[] enc = encoder == null ? encoded.clone() : new long[] {encoder.pictures, encoder.delayTotal};
            if (enc[0] < encoded[0]) {
                encoded = logEncoded = new long[2]; // a new encoder
            }
            notifyState();
            s.question(); // ends an old question and its notification
            numbers = s.connected() ? new Numbers(totals, total, encoded, enc, now - read) : null;
            link = s.connected() ? link(s, total, now - read) : null;
            long[] most = s.takeMaxima();
            queueMost = Math.max(queueMost, most[0]);
            ackMost = Math.max(ackMost, most[1]);
            if (metrics.running()) {
                metrics.tick(now, sample(s, most[0]));
            }
            String message = settings.message(CarLink.phoneTaken());
            if (settings.detailedLog() && !message.equals(lastSettings)) {
                Journal.say("settings to the car: " + message.replace('\n', ' '));
            }
            lastSettings = message;
            s.settings(message);
            CarLink.tick();
            totals = total;
            encoded = enc;
            read = now;
            // "Detailed log": the numbers each second in place of each 5 seconds.
            if (now - logged >= (settings.detailedLog() ? 1000 : 5000)) {
                if (s.connected()) {
                    Numbers n = new Numbers(logTotals, total, logEncoded, enc, now - logged);
                    Journal.say("last " + (now - logged) / 1000 + " s: " + n.pictures + " pictures/s, " + n.kbps
                            + " kbit/s, key pictures asked " + (total[6] - logTotals[6]) + " (car "
                            + (total[7] - logTotals[7]) + "), send queue avg " + n.queueMs + " ms, max " + queueMost
                            + " ms, dropped so far " + total[2] + ", ACK age avg " + Numbers.or(n.ackMs)
                            + " ms, max " + ackMost + " ms, encoder delay " + Numbers.or(n.encodeMs) + " ms");
                }
                logTotals = total;
                logEncoded = enc;
                logged = now;
                queueMost = ackMost = 0;
            }
            handler.postDelayed(this, 1000);
        }
    };

    private String lastSettings = "";

    private LinkNumbers link(CarServer s, long[] total, long ms) {
        CarPicture p = picture;
        long[] now = p == null ? new long[2] : new long[] {p.pictures, p.bytes};
        long[] before = p == null || now[0] < direct[0] ? new long[2] : direct;
        direct = now;
        long pictures = p != null ? now[0] - before[0] : total[0] - totals[0];
        long bytes = p != null ? now[1] - before[1] : total[1] - totals[1];
        long sent = total[0] - totals[0];
        long rtt = streamWidth > 0 && test == null ? MoonBridge.getEstimatedRttInfo() : -1;
        CarLink.Screen screen = CarLink.screen();
        long[] counts = counts(p, screen);
        if (screen != counted) {
            counted = screen;
            countsBefore = null;
            hostMs = -1;
        }
        long lost = -1;
        if (counts != null) {
            long[] last = countsBefore == null || counts[0] < countsBefore[0] ? new long[counts.length] : countsBefore;
            lost = counts[0] - last[0];
            long told = counts[2] - last[2];
            if (told > 0) {             // the computer tells its time only with some pictures: the last one stays
                hostMs = (counts[1] - last[1] + 5 * told) / told / 10;
            }
            countsBefore = counts;
        }
        ms = Math.max(1, ms);
        return new LinkNumbers((pictures * 1000 + ms / 2) / ms, bytes * 8 / ms, total[2] - totals[2],
                sent <= 0 ? 0 : (total[3] - totals[3]) / sent, hostMs, rtt < 0 ? -1 : rtt >>> 32, lost,
                phoneMs(p != null, counts, numbers), Collections.unmodifiableMap(s.report()));
    }

    /** {lost, host time sum in tenths of a ms, its count[, decode time sum in ms, pictures decoded]}, or null. */
    private long[] counts(CarPicture p, CarLink.Screen screen) {
        return p != null ? new long[] {p.lost, p.hostSum, p.hostCount}
                : screen != null && test == null ? screen.counts() : null;
    }

    /** What the phone adds to the delay: nothing on the direct way, else decode and encode; -1 while unknown. */
    static long phoneMs(boolean direct, long[] counts, Numbers encoder) {
        if (direct) {
            return 0;
        }
        return counts == null || counts.length < 5 || counts[3] <= 0 || counts[4] <= 0 || encoder == null
                || encoder.encodeMs < 0 ? -1 : counts[3] / counts[4] + encoder.encodeMs;
    }

    /** The numbers that METRICS are made of. queuedMost: of the last second. */
    private CarMetrics.Sample sample(CarServer s, long queuedMost) {
        CarMetrics.Sample m = new CarMetrics.Sample();
        long[] total = s.totals();
        m.pictures = total[0];
        m.bytes = total[1];
        m.dropped = total[2];
        m.queuedMs = total[3];
        m.keys = total[6];
        m.soundDroppedMs = s.soundDroppedMs();
        m.queueMost = queuedMost;
        CarPicture p = picture;
        CarLink.Screen screen = CarLink.screen();
        long[] counts = counts(p, screen);
        if (counts != null) {
            m.lost = counts[0];
            m.hostTenths = counts[1];
            m.hostCount = counts[2];
        }
        long rtt = streamWidth > 0 && test == null ? MoonBridge.getEstimatedRttInfo() : -1;
        if (rtt >= 0) {
            m.rtt = rtt >>> 32;
            m.rttVar = rtt & 0xffffffffL;
        }
        m.delay = link == null ? -1 : CarStatistics.delayMs(link);
        PowerManager power = getSystemService(PowerManager.class);
        if (Build.VERSION.SDK_INT >= 29 && power != null) {
            m.temp = power.getCurrentThermalStatus();
        }
        BatteryManager battery = getSystemService(BatteryManager.class);
        if (battery != null) {
            int percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            m.battery = percent >= 0 && percent <= 100 ? percent : -1;
        }
        return m;
    }

    /** A stream to the car begins; codec is that from the computer to the phone. */
    void metricsBegin(int rate, boolean direct, String codec, int kbps, int channels) {
        CarServer s = server;
        if (s == null || metrics.running()) {
            return;
        }
        String version = null;
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        CarMetrics.Sample first = sample(s, -1);
        first.lost = first.lost < 0 && picture == null && test != null ? -1 : Math.max(0, first.lost);
        metrics.begin(SystemClock.elapsedRealtime(), first, streamWidth, streamHeight, rate, direct, codec, kbps,
                channels, version, net(), link(s));
    }

    void metricsEnd(int code, String by) {
        metrics.end(SystemClock.elapsedRealtime(), code, by);
    }

    private String net() {
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        NetworkCapabilities c = manager == null ? null : manager.getNetworkCapabilities(manager.getActiveNetwork());
        if (c == null) {
            return null;
        }
        return c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "wifi"
                : c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "mobile"
                : c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "ethernet" : "other";
    }

    /** True while the phone's internet is mobile data, also under a VPN that names what it runs over. */
    static boolean mobileData(Context context) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        NetworkCapabilities c = manager == null ? null : manager.getNetworkCapabilities(manager.getActiveNetwork());
        return c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
    }

    /** The way to the car, or null while none is connected. */
    static String link(CarServer s) {
        return link(s.localAddress());
    }

    private static String link(InetAddress address) {
        if (address == null) {
            return null;
        }
        try {
            NetworkInterface i = NetworkInterface.getByInetAddress(address);
            return CarMetrics.link(i == null ? null : i.getName());
        } catch (SocketException e) {
            return null;
        }
    }

    private PowerManager.WakeLock wake;

    /** A direct stream goes on with the phone's screen off: the processor stays awake for it. */
    void awake(boolean on) {
        if (wake == null) {
            wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NordJar:car");
            wake.setReferenceCounted(false);
        }
        if (on) {
            wake.acquire();
        } else if (wake.isHeld()) {
            wake.release();
        }
    }

    private Notification.Builder notification(String channel, String title) {
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel("car",
                getString(R.string.car_title), NotificationManager.IMPORTANCE_LOW));
        notifications.createNotificationChannel(new NotificationChannel("car-ask",
                getString(R.string.car_ask_title), NotificationManager.IMPORTANCE_HIGH));
        Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
        return new Notification.Builder(this, channel)
                .setSmallIcon(R.drawable.ic_car_notification)
                .setContentTitle(title)
                .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE));
    }

    private ImageReader reader(int w, int h) {
        ImageReader r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
        r.setOnImageAvailableListener(from -> {
            try (Image image = from.acquireLatestImage()) {
                // Nothing to do with it.
            } catch (IllegalStateException ignored) { // closed meanwhile
            }
        }, handler);
        return r;
    }

    /**
     * Makes the display, or a new one for another size: Nightjar then moves the stream to it. For a display car the
     * same display gets the new size, and only while no encoder runs: a new size ends what Nightjar shows on it.
     */
    synchronized void show(int w, int h) {
        if (display != null && w == width && h == height) {
            return;
        }
        if (display != null && displayCar) {
            if (encoder != null && !encoder.running()) {
                ImageReader old = idle;
                idle = reader(w, h);
                width = w;
                height = h;
                display.resize(w, h, Sizes.DPI);
                encoder.idle = idle.getSurface();
                display.setSurface(idle.getSurface());
                old.close();
            }
            return;
        }
        release();
        width = w;
        height = h;
        idle = reader(w, h);
        try {
            // Not public: only this app draws on the car's screen.
            display = getSystemService(DisplayManager.class).createVirtualDisplay(DISPLAY_NAME, w, h, Sizes.DPI,
                    idle.getSurface(), DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
                            | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
            displayId = display.getDisplay().getDisplayId();
            encoder = new Encoder(handler, display, server);
            encoder.idle = idle.getSurface();
            encoded = new long[2];
            logEncoded = new long[2];
            Journal.say("display " + w + "x" + h + " at " + Sizes.DPI + " dpi");
        } catch (RuntimeException e) {
            Journal.error("display", e);
            release();
        }
    }

    private synchronized void release() {
        displayId = -1;
        if (encoder != null) {
            encoder.stop();
            encoder = null;
        }
        if (display != null) {
            display.release();
            display = null;
            Journal.say("display released");
        }
        if (idle != null) {
            idle.close();
            idle = null;
        }
    }

    private final Runnable gone = () -> {
        displayCar = false;
        CarLink.stopTest();
        CarLink.orphaned();
        release();
    };

    @Override
    public int[] picture(int placeWidth, int placeHeight, boolean exact) {
        Plan plan = displayCar ? CarLink.plan(this) : null;
        return plan != null ? new int[] {plan.width, plan.height} : Sizes.display(placeWidth, placeHeight, exact);
    }

    @Override
    public void attached(String hash, boolean isDisplay) {
        handler.removeCallbacks(gone);
        carHash = hash;
        displayCar = isDisplay;
        CarLink.prefs(this).edit().putString("lastCar", hash).apply();
    }

    @Override
    public void caps(String text) {
        String before = settings.caps().carId;
        settings.keepCaps(text);        // the listener applies it
        String carId = settings.caps().carId;
        if (!carId.isEmpty() && !carId.equals(before)) {
            Journal.say("car id=" + carId);
        }
    }

    @Override
    public void touch(int finger, int phase, int x, int y) {
        CarLink.touched(finger, phase, x, y);
    }

    @Override
    public void cannot(int w, int h, String reason) {
        CarLink.cannot(this, w, h, reason);
    }

    @Override
    public void sized(int w, int h, int rate) {
        fps = rate;
        handler.removeCallbacks(gone);
        handler.post(() -> show(w, h));
    }

    @Override
    public void startVideo(int rate, int w, int h) {
        CarSource running = test;
        CarPicture direct = picture;
        if (running != null) {
            running.video();
        } else if (direct != null) {
            direct.wantKey();
            CarLink.newStart();         // the way to the car may be another one now
        } else {
            handler.post(() -> {
                show(w, h);
                if (encoder != null) {
                    int chosen = settings.kbps();
                    int kbps = Plan.over(carWay(), mobileData(CarService.this), chosen, Plan.kbps(w, h, rate, chosen));
                    encoder.start(rate, Math.min(20000, kbps) * 1000, w, h);
                }
            });
        }
    }

    @Override
    public void stopVideo() {
        CarSource running = test;
        if (running != null) {
            running.pause();
        }
        handler.post(() -> {
            if (encoder != null) {
                encoder.stop();
            }
        });
    }

    @Override
    public void keyFrame() {
        CarSource running = test;
        CarPicture direct = picture;
        if (running != null) {
            running.key();
        } else if (direct != null) {
            direct.wantKey();
        }
        handler.post(() -> {
            if (encoder != null) {
                encoder.keyFrame();
            }
        });
    }

    @Override
    public void carGone() {
        CarLink.carGone();
        handler.removeCallbacks(gone);
        handler.postDelayed(gone, displayCar ? DISPLAY_GRACE_MS : GRACE_MS);
    }

    @Override
    public boolean acceptsNew(InetAddress local) {
        return CarMetrics.acceptsNew(settings.newCar(), way(local));
    }

    @Override
    public boolean overMobile(InetAddress local) {
        return way(local).equals("mobile");
    }

    /** The way to the car as of CarMetrics.way(), or null while none is connected. */
    static String carWay() {
        CarService service = self;
        CarServer s = server;
        InetAddress local = s == null ? null : s.localAddress();
        return service == null || local == null ? null : service.way(local);
    }

    @SuppressWarnings("deprecation") // getAllNetworks: the only way to ask for all of them at this moment
    private String way(InetAddress local) {
        String name = null;
        try {
            NetworkInterface i = NetworkInterface.getByInetAddress(local);
            name = i == null ? null : i.getName();
        } catch (SocketException ignored) {
        }
        boolean cellular = false;
        boolean client = false;
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        for (android.net.Network network : manager.getAllNetworks()) {
            android.net.LinkProperties link = manager.getLinkProperties(network);
            NetworkCapabilities what = manager.getNetworkCapabilities(network);
            if (name != null && link != null && what != null && name.equals(link.getInterfaceName())) {
                client = true;
                cellular |= what.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
            }
        }
        return CarMetrics.way(name, cellular, client);
    }

    @Override
    public void asking(String name) {
        NotificationManager notifications = getSystemService(NotificationManager.class);
        if (name == null) {
            notifications.cancel(0x1c5);
        } else {
            notifications.notify(0x1c5, notification("car-ask", getString(R.string.car_ask_title))
                    .setContentText(getString(R.string.car_ask_text, name))
                    .build());
        }
    }

    @Override
    public void onDestroy() {
        CarServer s = server;
        server = null;
        asking(null);
        portTaken = false;
        numbers = null;
        link = null;
        CarLink.stopTest();
        CarLink.orphaned();
        awake(false);
        metricsEnd(0, "person");
        settings.preferences().unregisterOnSharedPreferenceChangeListener(changed);
        displayCar = false;
        self = null;
        handler.removeCallbacksAndMessages(null);
        if (s != null) {
            s.close();
        }
        handler.post(this::release);
        thread.quitSafely();
        RemoteLog.stop();
        super.onDestroy();
    }
}
