// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Runs the cases of the delay measurement: sends a picture with white flashes and a sound with clicks, and compares the
 * times with what the camera and the microphone of the phone saw and heard. All of the phone that is Android is behind
 * {@link Rig}, so that a whole run is tested on a PC.
 */
final class DelayRun extends Thread implements CarSource {
    /** The camera and the microphone, the encoder and the clock that all of them use. */
    interface Rig {
        /** Nanoseconds on the clock of the camera and of the microphone. */
        long now();
        /** An encoder for this case; it gives CONFIG and FRAME to the server. */
        void open(DelayCase c) throws Exception;
        /** A picture into the encoder, white or dark in the middle; when it went in. */
        long draw(boolean white);
        /** Sends what the encoder has ready; how many pictures that were since open(). */
        int drain();
        void keyPicture();
        void close();
        Light light(long from, long to);
        Sound sound(long from, long to);
        /** 48 kHz mono to the media device of the phone; waits while its buffer is full. When it was written. */
        long play(short[] samples);
    }

    /** ns[i] is the begin of the exposure of the middle of picture i. */
    static final class Light {
        long[] ns = new long[0];
        double[] light = new double[0];
        long exposure;
        /** The time between two pictures of the camera. */
        long period = 33_333_333;
    }

    static final class Sound {
        short[] pcm = new short[0];
        /** The time of pcm[0]. */
        long first;
    }

    interface Listener {
        /** The case that is measured now; number of total, with about this many seconds left. */
        void step(int number, int total, int seconds, DelayCase c);
        void result(DelayResult r);
        /** why: "done", "stopped", "car", "phone", "link", "flash" or "click" (the check at the start), "encoder", "both" (also later). */
        void end(String why);
    }

    private static final long MS = 1_000_000;
    private static final long FLASH = 150 * MS;
    /** The longest delay that is looked for; also the least time between two flashes plus its margin. */
    private static final long WINDOW = 900 * MS;
    private static final long SETTLE = 1500 * MS;
    /** About what one case takes, for "time left". */
    static final int SECONDS = 9;

    private final CarServer server;
    private final Rig rig;
    private final Caps caps;
    private final String net;
    private final boolean bluetooth;
    private final Map<String, DelayResult> done;
    private final Listener listener;
    private final Random random = new Random();
    /** The number that names the UDP way of this run. */
    private final long udpKey = random.nextInt() & 0xffffffffL;
    /** Flashes of one case. Smaller in a test. */
    int flashes = 8;
    private volatile boolean ended;
    private volatile boolean started;
    private volatile boolean cannot;
    private volatile boolean keyWanted;

    DelayRun(CarServer server, Rig rig, Caps caps, String net, boolean bluetooth, Map<String, DelayResult> done,
            Listener listener) {
        super("car-delay");
        this.server = server;
        this.rig = rig;
        this.caps = caps;
        this.net = net;
        this.bluetooth = bluetooth;
        this.done = new LinkedHashMap<>(done);
        this.listener = listener;
    }

    @Override
    public void video() {
        keyWanted = false;      // a new encoder starts with a key picture
        started = true;
    }

    @Override
    public void pause() {
        started = false;
    }

    @Override
    public void key() {
        keyWanted = true;
    }

    @Override
    public void end() {
        ended = true;
    }

    void cannot() {
        cannot = true;
    }

    @Override
    public void run() {
        String why = "stopped";
        try {
            why = cases();
        } catch (InterruptedException e) {
            why = "stopped";
        } catch (RuntimeException e) {
            Journal.error("delay", e);
            why = "phone";
        } finally {
            server.stream(0, 0, 0, 0);
            if (caps.probe) {
                server.probe(DelayCase.PROBE_OFF);
                server.probe(null);
            }
            Journal.say("delay measurement ends: " + why);
            listener.end(why);
        }
    }

    /** Per cent of lost pictures in the check: with more, a missing flash says nothing about the camera. */
    private static final int BLOCKED = 30;

    /** Why no case can run after the check at the start, or null. */
    static String failed(DelayResult check) {
        boolean sees = check.video.n >= 2;
        boolean hears = check.audio.n >= 2;
        if (!sees && check.lost > BLOCKED) {
            return "link";      // the pictures did not arrive: the camera cannot see them
        }
        return sees && hears ? null : sees ? "click" : hears ? "flash" : "both";
    }

    private String cases() throws InterruptedException {
        List<DelayCase> all = DelayPlan.cases(caps, net, bluetooth, done);
        Journal.say("delay measurement: " + all.size() + " cases, car switches " + (caps.probe ? "yes" : "no"));
        // Does the camera see and the microphone hear? With the first case, a few flashes.
        DelayCase first = all.get(0);
        listener.step(0, all.size(), all.size() * SECONDS, null);
        DelayResult check = measure(first, 4, 30000);
        if (ended) {
            return "stopped";
        }
        if (check.note.equals("encoder")) {
            return "encoder";       // no case can run, and the camera is not the reason
        }
        if (check.note.equals("nostart") || !server.connected()) {
            return "car";
        }
        String why = failed(check);
        if (why != null) {
            return why;
        }
        int blind = 0;      // cases in a row with neither a flash nor a click
        while (!ended) {
            all = DelayPlan.cases(caps, net, bluetooth, done);
            DelayCase next = null;
            int left = 0;
            for (DelayCase c : all) {
                if (!done.containsKey(c.id())) {
                    next = next == null ? c : next;
                    left++;
                }
            }
            if (next == null) {
                return "done";
            }
            listener.step(all.size() - left + 1, all.size(), left * SECONDS, next);
            DelayResult r = measure(next, flashes, 8000);
            if (ended) {
                break;
            }
            if (!server.connected() || r.note.equals("nostart")) {
                return "car";
            }
            // The phone was taken away from the screen, or the car app is not in front.
            blind = r.note.equals("noflash,noclick") ? blind + 1 : 0;
            if (blind == 3) {
                return "both";
            }
            done.put(next.id(), r);
            Journal.say(r.line());
            listener.result(r);
        }
        return "stopped";
    }

    private boolean waitFor(java.util.function.BooleanSupplier what, long ms) throws InterruptedException {
        for (long left = ms; !what.getAsBoolean(); left -= 20) {
            if (left <= 0 || ended || cannot) {
                return false;
            }
            Thread.sleep(20);
        }
        return true;
    }

    private DelayResult measure(DelayCase c, int count, long startMs) throws InterruptedException {
        DelayResult r = new DelayResult();
        r.of = c;
        server.stream(0, 0, 0, 0);
        if (caps.probe) {
            server.probe(c.probe(udpKey));
        }
        Thread.sleep(300);
        started = cannot = false;
        try {
            rig.open(c);
        } catch (Exception e) {
            Journal.error("delay: encoder for " + c.id(), e);
            r.note = "encoder";
            return r;
        }
        try {
            server.stream(c.width, c.height, c.fps, 2);
            if (!waitFor(() -> started, startMs)) {
                r.note = cannot ? "cannot" : "nostart";
                return r;
            }
            if (c.udp && !waitFor(server::udpReady, 3000)) {
                r.note = "noudp";
                return r;
            }
            send(c, count, r);
            return r;
        } finally {
            server.stream(0, 0, 0, 0);
            rig.close();
        }
    }

    private void send(DelayCase c, int count, DelayResult r) throws InterruptedException {
        long begin = rig.now();
        long[] at = new long[count];
        long t = begin + SETTLE;
        for (int i = 0; i < count; i++) {
            at[i] = t;
            t += (WINDOW - 250 * MS) + (long) (random.nextDouble() * 250 * MS);
        }
        long end = at[count - 1] + WINDOW + 100 * MS;
        long[] white = new long[count];
        long[] click = new long[count];
        Thread sound = new Thread(() -> sound(c, begin, end, at, click), "car-delay-sound");
        sound.start();

        List<Map<String, String>> reports = new ArrayList<>();
        long droppedBefore = server.totals()[2];
        long period = 1_000_000_000L / c.fps;
        long due = begin;
        long report = begin + SETTLE + 1000 * MS;
        int drawn = 0;
        int encoded = 0;
        int next = 0;
        while (!ended && rig.now() < end) {
            long now = rig.now();
            while (next < count && now >= at[next] + FLASH) {
                next++;
            }
            boolean flash = next < count && now >= at[next];
            if (keyWanted) {
                keyWanted = false;
                rig.keyPicture();
            }
            long in = rig.draw(flash);
            drawn++;
            if (flash && white[next] == 0) {
                white[next] = in;
            }
            encoded = rig.drain();
            if (now >= report) {
                report += 1000 * MS;
                Map<String, String> told = server.report();
                // Each REPORT of the car once.
                if (!told.isEmpty() && (reports.isEmpty() || reports.get(reports.size() - 1) != told)) {
                    reports.add(told);
                }
            }
            due += period;
            // The encoder gives a picture some ms after it got it: look again while waiting for the next one.
            for (long left = due - rig.now(); left > 0; left = due - rig.now()) {
                Thread.sleep(Math.min(3, left / MS), (int) (left < 3 * MS ? left % MS : 0));
                encoded = rig.drain();
            }
        }
        sound.join(2000);
        if (ended) {
            return;
        }
        long took = Math.max(1, rig.now() - begin);
        video(r, white, begin, end);
        audio(r, click, begin, end);
        car(r, reports, server.totals()[2] - droppedBefore, drawn);
        if (encoded * 1_000_000_000.0 / took < 0.85 * c.fps) {
            r.note = "encfps:" + Math.round(encoded * 1_000_000_000.0 / took);
        }
        if (!r.video.measured() || !r.audio.measured()) {
            r.note = !r.video.measured() && !r.audio.measured() ? "noflash,noclick"
                    : r.video.measured() ? "noclick" : "noflash";
        }
    }

    /** 5 ms of sound each 5 ms, silence but for the clicks; click[i]: when the sound of click i was given away. */
    private void sound(DelayCase c, long begin, long end, long[] at, long[] click) {
        short[] tone = Signal.tone();
        int next = 0;
        long chunk = 0;
        try {
            while (!ended && rig.now() < end) {
                if (!c.bluetooth) {
                    long wait = begin + chunk * 5 * MS - rig.now();
                    if (wait > 0) {
                        Thread.sleep(wait / MS, (int) (wait % MS));
                        continue;
                    }
                }
                long now = rig.now();
                boolean now5 = next < at.length && now >= at[next];
                short[] mono = now5 ? tone : new short[Signal.CLICK];
                long given;
                if (c.bluetooth) {
                    given = rig.play(mono);
                } else {
                    short[] data = new short[Signal.CLICK * c.channels];
                    for (int i = 0; i < Signal.CLICK; i++) {
                        for (int ch = 0; ch < c.channels; ch++) {
                            data[i * c.channels + ch] = mono[i];
                        }
                    }
                    given = rig.now();
                    server.audio(CarSound.message((int) (chunk * 5), c.channels, data, 0, Signal.CLICK), Signal.CLICK);
                }
                if (now5) {
                    click[next++] = given;
                }
                chunk++;
            }
        } catch (InterruptedException e) {
            // ends
        }
    }

    private void video(DelayResult r, long[] white, long from, long to) {
        Light light = rig.light(from, to);
        List<Long> seen = Signal.flashes(light.ns, light.light, light.ns.length, light.exposure);
        r.video = DelayResult.Stat.of(match(white, seen), light.period / 2.0 / MS);
    }

    private void audio(DelayResult r, long[] click, long from, long to) {
        Sound sound = rig.sound(from, to);
        double[] strength = Signal.strength(sound.pcm, sound.pcm.length);
        double least = Signal.threshold(strength);
        List<Double> delays = new ArrayList<>();
        for (int i = 0; i < click.length; i++) {
            if (click[i] == 0) {
                continue;
            }
            long until = i + 1 < click.length && click[i + 1] != 0 ? Math.min(click[i + 1], click[i] + WINDOW)
                    : click[i] + WINDOW;
            int start = (int) ((click[i] - sound.first) * Signal.RATE / 1_000_000_000L);
            int stop = (int) ((until - sound.first) * Signal.RATE / 1_000_000_000L);
            int found = Signal.click(strength, least, start, stop);
            if (found >= 0) {
                delays.add((sound.first + found * 1_000_000_000L / Signal.RATE - click[i]) / (double) MS);
            }
        }
        r.audio = DelayResult.Stat.of(delays, 3);
    }

    /** The delay of each sent time to the first seen one after it, before the next one is sent. */
    static List<Double> match(long[] sent, List<Long> seen) {
        List<Double> delays = new ArrayList<>();
        for (int i = 0; i < sent.length; i++) {
            if (sent[i] == 0) {
                continue;
            }
            long until = i + 1 < sent.length && sent[i + 1] != 0 ? Math.min(sent[i + 1], sent[i] + WINDOW)
                    : sent[i] + WINDOW;
            for (long t : seen) {
                if (t > sent[i] && t < until) {
                    delays.add((t - sent[i]) / (double) MS);
                    break;
                }
            }
        }
        return delays;
    }

    /** The numbers of the REPORTs of one case. dropped: pictures that the phone itself did not send. */
    static void car(DelayResult r, List<Map<String, String>> reports, long dropped, int drawn) {
        double shown = median(reports, "shown");
        r.shown = shown;
        long carLost = 0;
        int gaps = -1;
        for (Map<String, String> report : reports) {
            carLost += Math.max(0, Text.number(report.get("lost"), 0));
            int g = Text.number(report.get("sound_gaps"), -1);
            if (g >= 0) {
                gaps = Math.max(0, gaps) + g;
            }
        }
        // The car counts a picture that the phone dropped as lost too: each missing picture counts once.
        long lost = Math.max(dropped, carLost);
        r.lost = drawn > 0 ? Math.min(100, 100.0 * lost / drawn) : -1;
        r.gaps = gaps;
        StringBuilder car = new StringBuilder();
        for (String key : new String[] {"decoder", "decoder_median", "decoder_p90", "renderer", "sound_wait", "rtt"}) {
            double v = median(reports, key);
            if (v >= 0) {
                car.append(car.length() == 0 ? "" : ",").append(key).append(':').append(Math.round(v));
            }
        }
        r.car = car.toString();
    }

    private static double median(List<Map<String, String>> reports, String key) {
        List<Double> v = new ArrayList<>();
        for (Map<String, String> report : reports) {
            int n = Text.number(report.get(key), -1);
            if (n >= 0) {
                v.add((double) n);
            }
        }
        DelayResult.Stat s = DelayResult.Stat.of(v, 0);
        return s.n == 0 ? -1 : s.median;
    }
}
