// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;

import com.limelight.R;
import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.av.video.VideoDecoderRenderer;

import java.util.List;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** The car link as the rest of the app sees it. All methods: main thread. */
public final class CarLink {
    private static final String PREFS = "car";

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isOn(Context context) {
        return prefs(context).getBoolean("on", false);
    }

    static void setOn(Context context, boolean on) {
        prefs(context).edit().putBoolean("on", on).apply();
        Intent service = new Intent(context, CarService.class);
        if (on) {
            context.startForegroundService(service);
        } else {
            context.stopService(service);
        }
    }

    /** The display of the car, or null while no car is connected. */
    public static Display display(Context context) {
        int id = CarService.displayId;
        return id < 0 ? null : context.getSystemService(DisplayManager.class).getDisplay(id);
    }

    public static boolean isCar(Display display) {
        return display != null && display.getDisplayId() != Display.DEFAULT_DISPLAY
                && CarService.DISPLAY_NAME.equals(display.getName());
    }

    /** The frames a second that the host is asked for while the stream is on the car. */
    public static int streamFps(Context context) {
        int chosen = new CarSettings(context).fps();
        return Sizes.streamFps(chosen > 0 ? chosen : 60, CarService.fps);
    }

    // ---- a car that is a display ----

    /** The screen of the running stream: where touches go, and what is told about the car. */
    public interface Screen extends Fingers.Input {
        /** True while an on-screen controller or keyboard needs the screen of the phone. */
        boolean phoneTaken();
        /** The car cannot show this size; next: the size from now on. The screen starts its stream again. */
        void cannot(String size, String next);
        /** The screen ended without a word. */
        boolean gone();
        /** True while a call silences the stream: the car gets no sound then. */
        boolean silent();
        /** The car starts the direct picture (again): the way to it may have changed. */
        void newStart();
        /** No car is left that the stream could be for. */
        void orphaned();
        /** {lost pictures, host time sum in tenths of a ms, how many told it, decode time sum in ms, pictures} or null. */
        long[] counts();
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile Screen screen;
    private static boolean failed;
    /** How the running stream ends, for METRICS; null: the person ends it. */
    private static volatile String endBy;
    private static volatile int endCode;
    private static int streamRate;
    private static boolean streamDirect;

    /** The first reason counts: "person", "computer", "network" or "car". */
    public static void ending(String by, int code) {
        if (endBy == null) {
            endBy = by;
            endCode = code;
        }
    }

    static Screen screen() {
        return screen;
    }

    private static void metricsEnd() {
        CarService service = CarService.self;
        CarServer s = CarService.server;
        if (service != null) {
            boolean away = CarService.displayCar && s != null && !s.connected();
            service.metricsEnd(endCode, endBy != null ? endBy : away ? "car" : "person");
        }
        endBy = null;
        endCode = 0;
    }
    private static Fingers fingers;

    /** True if the car that is connected, or was a moment ago, takes the picture, the sound and the settings. */
    public static boolean isDisplayCar() {
        return CarService.displayCar && CarService.server != null;
    }

    /** What the computer is asked for, without the sizes that this car cannot show; null if none is left. */
    public static Plan plan(Context context) {
        CarSettings s = new CarSettings(context);
        Caps caps = s.caps();
        return CarPlan.of(caps, s.size(), s.fps(), s.channels(), cannotSizes(context, caps));
    }

    /** "usb", "hotspot" or "other": how the car is connected; null without a car. */
    public static String way() {
        return CarService.carWay();
    }

    private static String cannotKey(Context context, Caps caps) {
        String hash = CarService.carHash.isEmpty() ? prefs(context).getString("lastCar", "") : CarService.carHash;
        return "cannot." + hash + "." + caps.app;       // a new car app may show more
    }

    private static Set<String> cannotSizes(Context context, Caps caps) {
        return prefs(context).getStringSet(cannotKey(context, caps), Collections.emptySet());
    }

    /** True if the car has said that it cannot show this size. */
    static boolean refused(Context context, String size) {
        return cannotSizes(context, new CarSettings(context).caps()).contains(size);
    }

    /** Forgets that the car refused this size. */
    static void tryAgain(Context context, String size) {
        Caps caps = new CarSettings(context).caps();
        Set<String> sizes = new HashSet<>(cannotSizes(context, caps));
        if (sizes.remove(size)) {
            prefs(context).edit().putStringSet(cannotKey(context, caps), sizes).apply();
        }
    }

    /** The size of the display of the car follows the plan; before Nightjar shows its stream on it. */
    public static void fit(Context context) {
        CarService service = CarService.self;
        Plan plan = plan(context);
        if (service != null && plan != null && CarService.streamWidth == 0) {
            service.show(plan.width, plan.height);
        }
    }

    /** A stream of the computer begins: STATE 1 and READY with the size. */
    public static void streamBegins(Context context, Screen of, int width, int height, int fps, boolean direct) {
        stopTest();
        screen = of;
        failed = false;
        endBy = null;
        endCode = 0;
        streamRate = fps;
        streamDirect = direct;
        fingers = new Fingers(of);
        CarService.picture = null;
        CarService.streamWidth = width;
        CarService.streamHeight = height;
        CarServer s = CarService.server;
        if (s != null) {
            s.state(1, words(context, R.string.car_state_connecting));
            // Direct: the size only when the computer's picture comes, or the car would get the empty display.
            s.stream(direct ? 0 : width, direct ? 0 : height, fps, 2);
        }
        CarService service = CarService.self;
        if (service != null) {
            service.awake(direct);
        }
    }

    /** codec: from the computer to the phone; kbps: asked from it; channels: of the sound to the car, 0: none. */
    public static void streamConnected(Screen of, String codec, int kbps, int channels) {
        CarServer s = CarService.server;
        if (screen == of && of != null && s != null) {
            s.state(2, "");
            if (streamDirect) {
                s.stream(CarService.streamWidth, CarService.streamHeight, streamRate, 3);
            }
            CarService service = CarService.self;
            if (service != null) {
                service.metricsBegin(streamRate, streamDirect, codec, kbps, channels);
            }
        }
    }

    public static void streamFailed(Context context, Screen of, int errorCode) {
        CarServer s = CarService.server;
        if (screen == of && of != null && s != null) {
            failed = true;
            s.state(3, errorCode == 0 ? words(context, R.string.car_state_failed)
                    : words(context, R.string.car_state_error, errorCode));
        }
    }

    public static void streamEnded(Screen of) {
        if (screen != of || of == null) {
            return;
        }
        metricsEnd();
        CarService service = CarService.self;
        if (service != null) {
            service.awake(false);
        }
        fingers.release();
        screen = null;
        CarService.streamWidth = CarService.streamHeight = 0;
        CarService.picture = null;
        CarServer s = CarService.server;
        if (s != null) {
            s.stream(0, 0, 0, 0);
            if (!failed) {
                s.state(0, "");
            }
        }
    }

    /** The picture of the computer goes to the car as it comes. After streamBegins. */
    public static VideoDecoderRenderer picture(int kbps) {
        CarPicture p = new CarPicture(new CarPicture.Out() {
            @Override public void config(byte[] config) {
                CarServer s = CarService.server;
                if (s != null) {
                    s.config(config);
                }
            }

            @Override public void frame(byte[] data, boolean key, int captureMs) {
                CarServer s = CarService.server;
                if (s != null) {
                    s.frame(data, key, captureMs);
                }
            }
        }, kbps * 1000, android.os.SystemClock::elapsedRealtime);
        CarService.picture = p;
        return p;
    }

    public static boolean pictureCame() {
        CarPicture p = CarService.picture;
        return p != null && p.pictures > 0;
    }

    /** The sound of the computer goes to the car. */
    public static AudioRenderer sound() {
        return new CarSound(CarLink::audio);
    }

    static void audio(byte[] payload, int samples) {
        CarServer s = CarService.server;
        Screen of = screen;
        if (s != null && (of == null || !of.silent())) {
            s.audio(payload, samples);
        }
    }

    static void touched(int finger, int phase, int x, int y) {
        MAIN.post(() -> {
            CarService service = CarService.self;
            if (screen != null && service != null) {
                fingers.finger(new CarSettings(service).touch(), finger, phase, x, y, CarService.streamWidth,
                        CarService.streamHeight);
            }
        });
    }

    static void newStart() {
        MAIN.post(() -> {
            if (screen != null) {
                screen.newStart();
            }
        });
    }

    /** True while the phone's internet is mobile data. */
    public static boolean mobileData(Context context) {
        return CarService.mobileData(context);
    }

    static void carGone() {
        MAIN.post(() -> {
            if (screen != null) {
                fingers.release();
            }
        });
    }

    /** The car is gone for good, or the link is switched off. */
    static void orphaned() {
        MAIN.post(() -> {
            if (screen != null) {
                screen.orphaned();
            }
        });
    }

    /** True while the picture of the computer goes to the car without the phone's screen. */
    static boolean direct() {
        return screen != null && streamDirect;
    }

    /** CANNOT: this size is not possible for this car. */
    static void cannot(Context context, int width, int height, String reason) {
        MAIN.post(() -> {
            if (CarService.test instanceof DelayRun) {
                // A size of a case is not one that a stream may not use: only the case says it.
                ((DelayRun) CarService.test).cannot();
                return;
            }
            Caps caps = new CarSettings(context).caps();
            Set<String> sizes = new HashSet<>(cannotSizes(context, caps));
            String size = width + "x" + height;
            sizes.add(size);
            prefs(context).edit().putStringSet(cannotKey(context, caps), sizes).apply();
            Journal.say("the car cannot show " + size + ": " + reason.replaceAll("\\p{Cntrl}", " "));
            Plan next = plan(context);
            CarServer s = CarService.server;
            if (next == null) {
                if (s != null) {
                    s.state(3, words(context, R.string.car_state_no_size));
                }
            } else if (CarService.test != null) {
                stopTest();
                startTest(context);
            } else if (screen != null) {
                screen.cannot(size, next.width + "x" + next.height);
            } else {
                fit(context);
            }
        });
    }

    /** Once a second, from the service. */
    static void tick() {
        MAIN.post(() -> {
            if (screen != null && screen.gone()) {
                streamEnded(screen);
            }
            phoneTaken = screen != null && screen.phoneTaken();
        });
    }

    private static volatile boolean phoneTaken;

    private static String words(Context context, int text, Object... with) {
        return context.getString(text, with);
    }

    /** The numbers of the last second, or null while no car is connected. */
    public static LinkNumbers numbers() {
        return CarService.link;
    }

    /** The last REPORT of the car; empty if no car is connected or it sent none. */
    public static Map<String, String> report() {
        CarServer s = CarService.server;
        return s == null ? Collections.emptyMap() : s.report();
    }

    /** One line for the strip under the picture in the car (OVERLAY, at most 200 bytes). Empty: clear it. */
    public static void overlay(String line) {
        CarServer s = CarService.server;
        if (s != null) {
            s.overlay(line);
        }
    }

    /** True while an on-screen controller or keyboard needs the screen of the phone. */
    public static boolean phoneTaken() {
        return phoneTaken;
    }

    /**
     * The test without a computer: a moving picture and a tone to the car. Nothing happens without a car that is a
     * display, or while a stream of the computer runs.
     */
    public static void startTest(Context context) {
        CarServer s = CarService.server;
        Plan plan = plan(context);
        if (s == null || !CarService.displayCar || plan == null || screen != null || CarService.test != null) {
            return;
        }
        CarTest test = new CarTest(s, plan);
        CarService.test = test;
        CarService.streamWidth = plan.width;
        CarService.streamHeight = plan.height;
        s.state(2, words(context, R.string.car_state_test));
        s.stream(plan.width, plan.height, plan.fps, 2);
        test.start();
        CarService service = CarService.self;
        if (service != null) {
            service.metricsBegin(plan.fps, false, "h264", plan.kbps(0), plan.channels);
        }
    }

    /** The delay measurement in the place of the test; false if it cannot run now. */
    static boolean startDelay(Context context, DelayRun run) {
        if (CarService.server == null || !CarService.displayCar || screen != null || CarService.test != null) {
            return false;
        }
        CarService.test = run;
        CarService.server.state(2, words(context, R.string.car_measure_title));
        run.start();
        return true;
    }

    public static void stopTest() {
        CarSource test = CarService.test;
        if (test == null) {
            return;
        }
        test.end();
        if (test instanceof DelayRun) {
            // It ends its stream itself: wait, so that it cannot end a stream that begins now.
            try {
                ((DelayRun) test).join(3000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        metricsEnd();
        CarService.test = null;
        CarService.streamWidth = CarService.streamHeight = 0;
        CarServer s = CarService.server;
        if (s != null) {
            s.stream(0, 0, 0, 0);
            s.state(0, "");
        }
    }

    static String state(Context context) {
        if (!isOn(context)) {
            return context.getString(R.string.car_off);
        }
        if (CarService.portTaken) {
            return context.getString(R.string.car_port_taken);
        }
        CarServer s = CarService.server;
        if (s != null && s.pending() != null) {
            return context.getString(R.string.car_ask_title);
        }
        if (s == null || !s.connected()) {
            return context.getString(R.string.car_waiting);
        }
        Numbers n = CarService.numbers;
        return context.getString(R.string.car_connected, CarService.width, CarService.height,
                n == null ? 0 : n.pictures);
    }

    /** Android can also start a second process of the app, for example for a widget. It has no car. */
    private static boolean mainProcess(Context context) {
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        List<ActivityManager.RunningAppProcessInfo> all = manager.getRunningAppProcesses();
        if (all != null) {
            for (ActivityManager.RunningAppProcessInfo one : all) {
                if (one.pid == android.os.Process.myPid()) {
                    return context.getPackageName().equals(one.processName);
                }
            }
        }
        return true;
    }

    /**
     * Starts the link when a screen of the app comes to the front and the switch is on (Android starts no
     * foreground service from the background), and shows the question "Allow the car?" on the screen in front.
     */
    public static void install(Application application) {
        if (!mainProcess(application)) {
            return;
        }
        Install.start(application);
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            private final Handler handler = new Handler(Looper.getMainLooper());
            private Activity front;
            private AllowDialog dialog;
            private final Runnable look = new Runnable() {
                @Override
                public void run() {
                    if (front != null && dialog != null && !front.isFinishing()) {
                        dialog.update(CarService.server);
                        handler.postDelayed(this, 500);
                    }
                }
            };

            @Override
            public void onActivityResumed(Activity activity) {
                front = activity;
                dialog = new AllowDialog(activity);
                handler.removeCallbacks(look);
                handler.post(look);
                if (isOn(activity) && CarService.server == null && !CarService.portTaken) {
                    try {
                        activity.startForegroundService(new Intent(activity, CarService.class));
                    } catch (RuntimeException e) {
                        Journal.error("start of the service", e);
                    }
                }
            }

            @Override
            public void onActivityPaused(Activity activity) {
                if (front == activity) {
                    handler.removeCallbacks(look);
                    dialog.dismiss();
                    dialog = null;
                    front = null;
                }
            }

            @Override public void onActivityCreated(Activity activity, Bundle state) { }
            @Override public void onActivityStarted(Activity activity) { }
            @Override public void onActivityStopped(Activity activity) { }
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle out) { }
            @Override public void onActivityDestroyed(Activity activity) { }
        });
    }
}
