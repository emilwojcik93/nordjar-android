// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The numbers of one case, their line, the table and the recommendation. No Android calls: testable on a PC. */
final class DelayResult {
    /** Fewer values than this is no measurement. */
    static final int LEAST = 3;
    /** Raise this number when the way that pictures and sound are sent changes: older results then do not count. */
    static final int SENDING = 1;

    /** Median and 90th percentile of delays in ms, their number and the uncertainty of the median. */
    static final class Stat {
        final double median;
        final double p90;
        final int n;
        final double unc;

        Stat(double median, double p90, int n, double unc) {
            this.median = median;
            this.p90 = p90;
            this.n = n;
            this.unc = unc;
        }

        static final Stat NONE = new Stat(-1, -1, 0, -1);

        boolean measured() {
            return n >= LEAST;
        }

        /** floor: what one value cannot say better, for example half a picture of the camera. */
        static Stat of(List<Double> values, double floor) {
            if (values.isEmpty()) {
                return NONE;
            }
            double[] v = new double[values.size()];
            for (int i = 0; i < v.length; i++) {
                v[i] = values.get(i);
            }
            Arrays.sort(v);
            int n = v.length;
            double median = (v[(n - 1) / 2] + v[n / 2]) / 2;
            double p90 = v[(int) Math.ceil(0.9 * n) - 1];
            double mean = 0;
            for (double x : v) {
                mean += x / n;
            }
            double square = 0;
            for (double x : v) {
                square += (x - mean) * (x - mean);
            }
            double spread = n < 2 ? floor : 1.25 * Math.sqrt(square / (n - 1) / n);
            return new Stat(median, p90, n, Math.max(floor, spread));
        }

        String text() {
            return n == 0 ? "-/-/0" : String.format(Locale.ROOT, "%.0f/%.0f/%d", median, p90, n);
        }

        static Stat read(String text, String unc) {
            String[] p = text == null ? new String[0] : text.split("/");
            if (p.length != 3 || p[2].equals("0")) {
                return NONE;
            }
            return new Stat(number(p[0]), number(p[1]), Text.number(p[2], 0), number(unc));
        }
    }

    DelayCase of = new DelayCase();
    Stat video = Stat.NONE;
    Stat audio = Stat.NONE;
    /** Pictures that the car showed in a second; -1: not told. */
    double shown = -1;
    /** Per cent of the pictures that did not arrive; -1: not told. */
    double lost = -1;
    /** Gaps in the sound; -1: not told. */
    int gaps = -1;
    /** Numbers of the car itself, as "decoder=12,renderer=3"; empty if none. */
    String car = "";
    /** One word, or empty: why something is missing. */
    String note = "";

    /** The case loses pictures or has holes in the sound. */
    boolean marked() {
        return lost > 2 || gaps > 0;
    }

    /**
     * The car showed at least 90 % of the pictures that were sent. An older car app does not tell: then only 30 a
     * second or less is safe.
     */
    private boolean shows() {
        int sent = note.startsWith("encfps:") ? Text.number(note.substring(7), of.fps) : of.fps;
        return shown < 0 ? of.fps <= 30 : shown >= 0.9 * sent;
    }

    /** Good for a recommendation. */
    boolean usable() {
        return video.measured() && !marked() && shows();
    }

    private static double number(String text) {
        try {
            return text == null ? -1 : Double.parseDouble(text);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String one(double value) {
        return value < 0 ? "-" : String.format(Locale.ROOT, "%.1f", value);
    }

    String line() {
        return "delay case=" + of.id() + " send=" + SENDING + " size=" + of.size() + " fps=" + of.fps + " kbps=" + of.kbps + " link="
                + (of.udp ? "udp" : "tcp") + " net=" + of.net + " enc=" + of.encoder + " buf=" + of.buffer() + " ch="
                + of.channels + " present=" + of.present + " bt=" + (of.bluetooth ? 1 : 0) + " video_ms="
                + video.text() + " video_unc=" + one(video.unc) + " audio_ms=" + audio.text() + " audio_unc="
                + one(audio.unc) + " lips_ms="
                + (video.measured() && audio.measured() ? String.format(Locale.ROOT, "%.0f", audio.median - video.median)
                        : "-")
                + " shown=" + one(shown) + " lost=" + one(lost) + " gaps=" + (gaps < 0 ? "-" : String.valueOf(gaps))
                + (car.isEmpty() ? "" : " car=" + car) + (note.isEmpty() ? "" : " note=" + note);
    }

    /** A line of line() with the present SENDING, or null for any other line. */
    static DelayResult read(String line) {
        if (!line.startsWith("delay case=")) {
            return null;
        }
        Map<String, String> v = Text.read(line.substring(6).replace(' ', '\n'));
        int[] size = Caps.size(v.get("size"));
        if (size == null || !Sizes.game(size[0], size[1]) || Text.number(v.get("send"), 0) != SENDING) {
            return null;
        }
        DelayResult r = new DelayResult();
        DelayCase c = r.of;
        c.width = size[0];
        c.height = size[1];
        c.fps = Text.number(v.get("fps"), 30);
        c.kbps = Text.number(v.get("kbps"), 7500);
        c.udp = "udp".equals(v.get("link"));
        c.net = v.getOrDefault("net", "other");
        c.encoder = v.getOrDefault("enc", "base");
        String buffer = v.getOrDefault("buf", "car");
        int x = buffer.indexOf('x');
        c.bufferMs = x < 0 ? 0 : Text.number(buffer.substring(0, x), 10);
        c.buffers = x < 0 ? 4 : Text.number(buffer.substring(x + 1), 4);
        c.channels = Text.number(v.get("ch"), 2);
        c.present = Text.number(v.get("present"), 0);
        c.bluetooth = "1".equals(v.get("bt"));
        r.video = Stat.read(v.get("video_ms"), v.get("video_unc"));
        r.audio = Stat.read(v.get("audio_ms"), v.get("audio_unc"));
        r.shown = number(v.get("shown"));
        r.lost = number(v.get("lost"));
        r.gaps = Text.number(v.get("gaps"), -1);
        r.car = v.getOrDefault("car", "");
        r.note = v.getOrDefault("note", "");
        return r;
    }

    private int rank() {
        return !video.measured() ? 2 : marked() ? 1 : 0;
    }

    /** By the delay of the picture; marked cases after the others, cases without a picture delay last. */
    static List<DelayResult> table(Iterable<DelayResult> results) {
        List<DelayResult> t = new ArrayList<>();
        results.forEach(t::add);
        t.sort(Comparator.<DelayResult>comparingInt(DelayResult::rank).thenComparingDouble(r -> r.video.median)
                .thenComparingDouble(r -> r.audio.measured() ? r.audio.median : Double.MAX_VALUE));
        return t;
    }

    /** The sound delay that the app starts with. The measurement does not try the values of this setting. */
    static final int SOUND_DELAY = 60;

    /**
     * The bit rate is not among it: the measurement tries the way to the car, not the mobile network, and a stored rate
     * would end the limit for mobile data.
     *
     * What "apply" writes into the settings of the car (the keys of CarSettings). soundDelay: the present one; more
     * than the start value is taken back, as a game must not keep what a film was given.
     */
    Map<String, Object> settings(int soundDelay) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("size", of.size());
        out.put("rate", of.fps <= 30 ? 30 : 60);
        out.put("channels", 2);
        if (soundDelay > SOUND_DELAY) {
            out.put("soundDelay", SOUND_DELAY);
        }
        return out;
    }

    private long sharpness() {
        return (long) of.width * of.height * 100000 + of.kbps;
    }

    /** "lowest", "compromise" and "films"; empty if no case is usable. */
    static Map<String, DelayResult> recommend(Iterable<DelayResult> results) {
        List<DelayResult> clean = new ArrayList<>();
        for (DelayResult r : table(results)) {
            if (r.usable() && !r.of.bluetooth) {
                clean.add(r);
            }
        }
        Map<String, DelayResult> out = new LinkedHashMap<>();
        if (clean.isEmpty()) {
            return out;
        }
        DelayResult lowest = clean.get(0);
        DelayResult compromise = lowest;
        DelayResult films = lowest;
        for (DelayResult r : clean) {
            if (r.video.median <= lowest.video.median + 15 && r.sharpness() > compromise.sharpness()) {
                compromise = r;
            }
            if (r.sharpness() > films.sharpness()) {
                films = r;
            }
        }
        // One point for one point at 30, if it is about as fast as the best.
        DelayResult exact = null;
        for (DelayResult r : clean) {
            if (r.of.width == Sizes.EXACT[0] && r.of.height == Sizes.EXACT[1] && r.of.fps <= 30
                    && r.video.median <= lowest.video.median + 15
                    && (exact == null || r.sharpness() > exact.sharpness())) {
                exact = r;
            }
        }
        if (exact != null) {
            compromise = exact;
        }
        out.put("lowest", lowest);
        out.put("compromise", compromise);
        out.put("films", films);
        return out;
    }

    /** The case with the lowest delay of the sound and no gap, or null. */
    static DelayResult sound(Iterable<DelayResult> results) {
        DelayResult best = null;
        for (DelayResult r : results) {
            if (r.audio.measured() && r.gaps <= 0 && !r.of.bluetooth
                    && (best == null || r.audio.median < best.audio.median)) {
                best = r;
            }
        }
        return best;
    }
}
