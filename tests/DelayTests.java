// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** The calculation of the delay measurement, with made-up signals of a known delay. Run by Tests. */
final class DelayTests {
    private static final long MS = 1_000_000;
    private static final long SECOND = 1000 * MS;

    private static void yes(String what, boolean good) {
        Tests.same(what, true, good);
    }

    /** What a camera sees of a screen that is white for 150 ms from each time of "on" on. */
    static DelayRun.Light camera(List<Long> on, long from, long to, int fps, long exposure, double dark,
            double white, double noise, Random random) {
        DelayRun.Light l = new DelayRun.Light();
        l.period = SECOND / fps;
        l.exposure = exposure;
        int n = (int) ((to - from) / l.period);
        l.ns = new long[n];
        l.light = new double[n];
        long start = from + (long) (random.nextDouble() * l.period);
        for (int i = 0; i < n; i++) {
            long begin = start + i * l.period;
            long end = begin + Math.max(1, exposure);
            long lit = 0;
            for (long t : on) {
                lit += Math.max(0, Math.min(end, t + 150 * MS) - Math.max(begin, t));
            }
            l.ns[i] = begin;
            l.light[i] = Math.max(0, Math.min(255, dark + (white - dark) * lit / (end - begin)
                    + noise * random.nextGaussian()));
        }
        return l;
    }

    /** Silence with noise, and a click of the given strength from each time on, with an echo 12 ms later. */
    static DelayRun.Sound microphone(List<Long> at, long from, long to, double strength, double noise, Random random) {
        DelayRun.Sound s = new DelayRun.Sound();
        s.first = from;
        s.pcm = new short[(int) ((to - from) * Signal.RATE / SECOND)];
        double[] v = new double[s.pcm.length];
        for (int i = 0; i < v.length; i++) {
            v[i] = noise * random.nextGaussian();
        }
        short[] tone = Signal.tone();
        for (long t : at) {
            int first = (int) ((t - from) * Signal.RATE / SECOND);
            for (int i = 0; i < tone.length; i++) {
                for (int echo = 0; echo <= 1; echo++) {
                    int k = first + i + echo * 576;
                    if (k >= 0 && k < v.length) {
                        v[k] += tone[i] * strength * (echo == 0 ? 1 : 0.8);
                    }
                }
            }
        }
        for (int i = 0; i < v.length; i++) {
            s.pcm[i] = (short) Math.max(-32768, Math.min(32767, v[i]));
        }
        return s;
    }

    private static long[] sent(int n, Random random) {
        long[] at = new long[n];
        long t = SECOND;
        for (int i = 0; i < n; i++) {
            at[i] = t;
            t += 650 * MS + (long) (random.nextDouble() * 250 * MS);
        }
        return at;
    }

    private static List<Long> later(long[] sent, long delay, int without) {
        List<Long> t = new ArrayList<>();
        for (int i = 0; i < sent.length; i++) {
            if (i != without) {
                t.add(sent[i] + delay);
            }
        }
        return t;
    }

    private static void flashes() {
        Random random = new Random(1);
        for (int fps : new int[] {30, 60, 120}) {
            double half = 500.0 / fps;
            for (double part : new double[] {0, 0.25, 0.5, 1}) {
                for (double white : new double[] {120, 300}) {
                    double worst = 0;
                    for (int run = 0; run < 40; run++) {
                        long[] at = sent(8, random);
                        long delay = 30 * MS + (long) (random.nextDouble() * 400 * MS);
                        long exposure = (long) (part * SECOND / fps);
                        DelayRun.Light l = camera(later(at, delay, -1), 0, at[7] + SECOND, fps, exposure, 20, white,
                                2, random);
                        List<Long> seen = Signal.flashes(l.ns, l.light, l.ns.length, exposure);
                        DelayResult.Stat s = DelayResult.Stat.of(DelayRun.match(at, seen), half);
                        worst = Math.max(worst, s.n == 8 ? Math.abs(s.median - delay / (double) MS) : 999);
                    }
                    yes("flash " + fps + " fps, exposure " + part + " of a picture, white " + white
                            + ": worst error of the median " + worst + " ms is under " + half, worst < half);
                }
            }
        }
        long[] at = sent(8, random);
        DelayRun.Light l = camera(later(at, 90 * MS, 3), 0, at[7] + SECOND, 60, 4 * MS, 20, 200, 2, random);
        DelayResult.Stat s = DelayResult.Stat.of(
                DelayRun.match(at, Signal.flashes(l.ns, l.light, l.ns.length, l.exposure)), 8);
        Tests.same("a missing flash is one value less", 7, s.n);
        yes("and the others are right: " + s.median, Math.abs(s.median - 90) < 9);
        l = camera(new ArrayList<>(), 0, 5 * SECOND, 60, 4 * MS, 20, 200, 3, random);
        Tests.same("a screen that stays dark has no flash", 0,
                Signal.flashes(l.ns, l.light, l.ns.length, l.exposure).size());
    }

    private static void clicks() {
        Random random = new Random(2);
        for (double strength : new double[] {0.01, 0.1, 1}) {
            long[] at = sent(8, random);
            long delay = 137 * MS;
            DelayRun.Sound s = microphone(later(at, delay, -1), 0, at[7] + SECOND, strength, 40, random);
            double[] found = Signal.strength(s.pcm, s.pcm.length);
            double least = Signal.threshold(found);
            int good = 0;
            for (long t : at) {
                int k = Signal.click(found, least, (int) (t * 48 / MS), (int) ((t + 640 * MS) * 48 / MS));
                if (k >= 0 && Math.abs(k * (double) MS / 48 - (t + delay)) < MS) {
                    good++;
                }
            }
            Tests.same("clicks of strength " + strength + " are found to 1 ms, not their echoes", 8, good);
        }
        DelayRun.Sound s = microphone(new ArrayList<>(), 0, 3 * SECOND, 0, 100, random);
        double[] found = Signal.strength(s.pcm, s.pcm.length);
        Tests.same("noise alone is no click", -1,
                Signal.click(found, Signal.threshold(found), 0, found.length));
        found = Signal.strength(new short[48000], 48000);
        Tests.same("a silent sound is no click", -1, Signal.click(found, Signal.threshold(found), 0, found.length));
    }

    private static DelayResult result(int width, int height, int kbps, double video, double lost, int gaps) {
        DelayResult r = new DelayResult();
        r.of.width = width;
        r.of.height = height;
        r.of.kbps = kbps;
        if (video > 0) {
            r.video = new DelayResult.Stat(video, video + 10, 8, 9);
            r.audio = new DelayResult.Stat(video + 40, video + 50, 8, 3);
        }
        r.lost = lost;
        r.gaps = gaps;
        return r;
    }

    private static void numbers() {
        DelayResult.Stat s = DelayResult.Stat.of(java.util.Arrays.asList(10.0, 30.0, 20.0, 40.0), 8);
        Tests.same("median of four", 25.0, s.median);
        Tests.same("p90 of four", 40.0, s.p90);
        yes("uncertainty not under the floor", s.unc >= 8);
        DelayResult r = result(896, 1024, 7500, 90, 0.5, 0);
        r.of.net = "wifi";
        r.of.udp = true;
        r.of.bufferMs = 20;
        r.of.buffers = 3;
        r.shown = 29.5;
        r.car = "decoder:12,renderer:3";
        DelayResult again = DelayResult.read(r.line());
        Tests.same("a line is read back", r.line(), again == null ? null : again.line());
        yes("lips in the line", r.line().contains(" lips_ms=40 "));
        yes("nothing measured says so", result(896, 1024, 7500, 0, -1, -1).line().contains("video_ms=-/-/0 "));
        yes("a result of another sending path does not count", DelayResult.read(r.line()
                .replaceFirst(" send=[0-9]+", " send=999")) == null);
        yes("an old result without the number does not count", DelayResult.read(
                "delay case=896x1024-30-7500-tcp-base-10x4-2-0-usb size=896x1024 fps=30 video_ms=90/100/8") == null);
        yes("another line is no result", DelayResult.read("delay measurement ends: done") == null);
    }

    private static void report() {
        DelayResult r = new DelayResult();
        DelayRun.car(r, java.util.Arrays.asList(java.util.Collections.singletonMap("lost", "3")), 3, 240);
        Tests.same("a picture that the phone dropped counts once", 1.25, r.lost);
        DelayRun.car(r, java.util.Arrays.asList(java.util.Collections.singletonMap("lost", "5")), 3, 100);
        Tests.same("the larger of the two counts", 5.0, r.lost);
    }

    private static void check() {
        DelayResult r = new DelayResult();
        r.lost = 80;
        Tests.same("no flash because the pictures did not arrive", "link", DelayRun.failed(r));
        r.lost = 1;
        Tests.same("neither flash nor click on a good link", "both", DelayRun.failed(r));
        r.audio = new DelayResult.Stat(100, 110, 4, 3);
        Tests.same("no flash on a good link", "flash", DelayRun.failed(r));
        r.video = r.audio;
        yes("the check is good", DelayRun.failed(r) == null);
    }

    private static void table() {
        DelayResult fast = result(448, 512, 7500, 60, 0, 0);
        DelayResult near = result(896, 1024, 15000, 72, 0, 0);
        DelayResult sharp = result(896, 1024, 25000, 140, 0, 0);
        DelayResult lossy = result(560, 640, 7500, 40, 3, 0);
        DelayResult gaps = result(560, 640, 3000, 50, 0, 2);
        DelayResult nothing = result(672, 768, 7500, 0, 0, 0);
        List<DelayResult> all = java.util.Arrays.asList(nothing, sharp, gaps, near, lossy, fast);
        Tests.same("sorted by delay, marked after, unmeasured last",
                java.util.Arrays.asList(fast, near, sharp, lossy, gaps, nothing), DelayResult.table(all));
        Map<String, DelayResult> best = DelayResult.recommend(all);
        Tests.same("lowest delay", fast, best.get("lowest"));
        Tests.same("compromise: sharper, at most 15 ms later", near, best.get("compromise"));
        Tests.same("films: the sharpest", sharp, best.get("films"));
        Tests.same("sound: the earliest click without gaps, whatever the pictures did", lossy, DelayResult.sound(all));
        DelayResult pixel = result(748, 856, 7500, 74, 0, 0);
        Tests.same("748x856 at 30 wins the compromise within 15 ms of the best", pixel,
                DelayResult.recommend(java.util.Arrays.asList(fast, near, pixel)).get("compromise"));
        DelayResult slow = result(448, 512, 7500, 30, 0, 0);
        slow.of.fps = 60;
        slow.shown = 29;
        Tests.same("60 sent and 29 shown does not count", fast,
                DelayResult.recommend(java.util.Arrays.asList(slow, fast)).get("lowest"));
        slow.shown = 56;
        Tests.same("60 sent and 56 shown counts", slow,
                DelayResult.recommend(java.util.Arrays.asList(slow, fast)).get("lowest"));
        slow.shown = -1;
        Tests.same("an old car app tells nothing: 60 does not count", fast,
                DelayResult.recommend(java.util.Arrays.asList(slow, fast)).get("lowest"));
        yes("a landscape result of before does not count",
                DelayResult.read(result(1280, 720, 7500, 60, 0, 0).line()) == null);
        DelayResult odd = result(896, 1024, 25000, 70, 0, 0);
        odd.of.fps = 45;
        Tests.same("apply: what the app has, and the sound delay is not raised",
                "{size=896x1024, rate=60, channels=2}", odd.settings(40).toString());
        Tests.same("the 200 ms that films once set are taken back", 60, odd.settings(200).get("soundDelay"));
        yes("nothing to recommend", DelayResult.recommend(java.util.Arrays.asList(lossy, nothing)).isEmpty());
    }

    private static void plan() {
        Caps old = Caps.read("app=0.8.0\nplace=748x856\nsizes=896x1024,1280x720\nsound_channels=6\n");
        List<DelayCase> cases = DelayPlan.cases(old, "usb", false, new LinkedHashMap<>());
        for (DelayCase c : cases) {
            yes("without switches no case needs one: " + c.id(), !c.udp && c.bufferMs == 0 && c.present == 0);
            yes("only 896x1024 of an old car: " + c.id(), c.size().equals("896x1024"));
        }
        Caps all = Caps.read("sizes=896x1024,784x896,748x856,672x768,560x640,448x512,1280x720\nexact=good\nprobe=1\n"
                + "probe_present=2\nsound_channels=6\n");
        cases = DelayPlan.cases(all, "usb", true, new LinkedHashMap<>());
        yes("the first is the base", cases.get(0).id().equals("896x1024-30-7500-tcp-base-10x4-2-0-usb"));
        // With about 9 s a case the first pass stays under 8 minutes.
        yes("cases: " + cases.size(), cases.size() * DelayRun.SECONDS < 8 * 60);
        Map<String, DelayResult> done = new LinkedHashMap<>();
        for (int i = 0; i < 200; i++) {
            DelayCase next = null;
            for (DelayCase c : DelayPlan.cases(all, "usb", false, done)) {
                if (!done.containsKey(c.id())) {
                    next = c;
                    break;
                }
            }
            if (next == null) {
                break;
            }
            DelayResult r = result(next.width, next.height, next.kbps,
                    80 - (next.fps == 60 ? 20 : 0) - (next.width == 560 ? 15 : 0), 0, 0);
            r.of = next;
            r.shown = 29;       // the car shows no more
            done.put(next.id(), r);
        }
        yes("the run ends", done.size() < 60);
        for (String size : new String[] {"896x1024", "784x896", "748x856", "672x768", "560x640", "448x512"}) {
            yes("at 30 and 60: " + size, done.containsKey(size + "-30-7500-tcp-base-10x4-2-0-usb")
                    && done.containsKey(size + "-60-7500-tcp-base-10x4-2-0-usb"));
        }
        yes("no 45 and no landscape", done.keySet().stream().noneMatch(k -> k.contains("-45-") || k.startsWith("1280")));
        yes("60 that the car does not show is not used later, the best size is",
                done.containsKey("560x640-30-25000-tcp-base-10x4-2-0-usb")
                        && !done.containsKey("560x640-60-25000-tcp-base-10x4-2-0-usb"));
    }

    /** The encoder of the phone does not open: that is the reason, not "no flash, no click". */
    private static void encoder() {
        DelayRun.Rig rig = (DelayRun.Rig) java.lang.reflect.Proxy.newProxyInstance(DelayRun.class.getClassLoader(),
                new Class<?>[] {DelayRun.Rig.class}, (proxy, method, args) -> {
                    if (method.getName().equals("open")) {
                        throw new java.io.IOException("no encoder");
                    }
                    return method.getReturnType() == long.class ? (Object) 0L
                            : method.getReturnType() == int.class ? (Object) 0 : null;
                });
        String[] why = new String[1];
        new DelayRun(new CarServer(new android.content.Context(), new Tests.App()), rig, Caps.read(""), "usb", false,
                new LinkedHashMap<>(), new DelayRun.Listener() {
                    public void step(int number, int total, int seconds, DelayCase c) { }
                    public void result(DelayResult r) { }
                    public void end(String reason) {
                        why[0] = reason;
                    }
                }).run();
        Tests.same("the encoder fails", "encoder", why[0]);
    }

    /** The model of the page "Supported here". */
    private static void page() {
        Map<String, String> now = new java.util.HashMap<>();
        now.put("fps", "60");
        now.put("kbps", "12000");
        now.put("lower", "off");
        now.put("fec", "host");
        now.put("grace", "0");
        now.put("scale", "100");
        now.put("channels", "0");
        now.put("sound_delay", "200");
        Caps old = Caps.read("app=0.8.7\nplace=748x856\nsizes=896x1024");
        Tests.same("no computer yet", "UNKNOWN", state(Techniques.items(now, "", old), "fec"));
        Tests.same("an older car app", "NOT_HERE", state(Techniques.items(now, "", old), "even"));
        Tests.same("no car yet", "UNKNOWN", state(Techniques.items(now, "", Caps.read("")), "even"));
        Caps car = Caps.read("app=0.8.8\nplace=748x856\nsizes=896x1024");
        List<Techniques.Item> items = Techniques.items(now, "fec=0\nbitrate=1\nroaming=0\nscale=1\nrtx=0\n", car);
        Tests.same("a new car app", "HERE", state(items, "even"));
        Tests.same("the computer lacks it", "NOT_HERE", state(items, "fec"));
        Tests.same("frame generation is set in the game", "HERE", state(items, "framegen"));
        Tests.same("what the button changes: nothing that is not here", "{fps=30, kbps=0, lower=on, grace=30, sound_delay=60}",
                Techniques.changes(items).toString());
        Tests.same("after that nothing is left", "{}", Techniques.changes(
                Techniques.items(new java.util.HashMap<>(), "", car)).toString());
    }

    private static String state(List<Techniques.Item> items, String id) {
        return items.stream().filter(i -> i.id.equals(id)).findFirst().get().state.name();
    }

    static void all() {
        Tests.same("patience: the page, else Nightjar's if changed, else the car's", "0 60 30",
                Techniques.ofCar("0", "60", "0", "30") + " " + Techniques.ofCar(null, "60", "0", "30") + " "
                        + Techniques.ofCar(null, "0", "0", "30"));
        page();
        flashes();
        clicks();
        numbers();
        report();
        check();
        table();
        plan();
        encoder();
    }
}
