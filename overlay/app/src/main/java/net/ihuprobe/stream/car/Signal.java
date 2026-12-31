// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Finds the white flash in brightness values and the click in samples. No Android calls: testable on a PC. */
final class Signal {
    static final int RATE = 48000;
    /** The click: this tone, this many samples. */
    static final int HERTZ = 3000;
    static final int CLICK = 240;
    /** The least difference between a dark and a white picture, of 255, that counts as a flash. */
    private static final double LEAST_LIGHT = 25;
    /** The least amplitude of a click, of 32767. */
    private static final double LEAST_SOUND = 50;

    private Signal() {
    }

    /**
     * The times at which the screen turned white. ns[i] is when the exposure of value i began, exposure its length (0:
     * not known), light[i] the mean brightness, 0 to 255. A picture that is white for a part of its exposure tells the
     * time inside it; else the time is in the middle between the last dark exposure and the first white one.
     */
    static List<Long> flashes(long[] ns, double[] light, int n, long exposure) {
        List<Long> found = new ArrayList<>();
        if (n < 3) {
            return found;
        }
        double[] sorted = Arrays.copyOf(light, n);
        Arrays.sort(sorted);
        double dark = sorted[n / 5];
        double white = sorted[(int) (n * 0.97)];
        double span = white - dark;
        if (span < LEAST_LIGHT) {
            return found;
        }
        boolean on = light[0] > dark + span / 2;
        for (int i = 1; i < n; i++) {
            if (on) {
                on = light[i] > dark + span / 4;
                continue;
            }
            if (light[i] <= dark + span / 2) {
                continue;
            }
            on = true;
            int first = i;
            while (first > 1 && light[first - 1] > dark + span / 10) {
                first--;
            }
            double part = (light[first] - dark) / span;
            boolean clipped = white >= 250;         // the camera cuts the white off: the part says nothing
            long at;
            if (part < 0.9 && exposure > 0 && !clipped) {
                at = ns[first] + (long) (exposure * (1 - part));
            } else {
                long after = ns[first - 1] + exposure;
                long before = ns[first] + (part < 0.9 ? exposure : 0);
                at = after > before ? ns[first] : (after + before) / 2;
            }
            found.add(at);
        }
        return found;
    }

    /** How strong the tone of the click is in the CLICK samples from each place on; as large as the amplitude times 120. */
    static double[] strength(short[] pcm, int n) {
        double[] re = new double[n + 1];
        double[] im = new double[n + 1];
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * HERTZ * i / RATE;
            re[i + 1] = re[i] + pcm[i] * Math.cos(a);
            im[i + 1] = im[i] + pcm[i] * Math.sin(a);
        }
        double[] s = new double[Math.max(0, n - CLICK + 1)];
        for (int i = 0; i < s.length; i++) {
            s[i] = Math.hypot(re[i + CLICK] - re[i], im[i + CLICK] - im[i]);
        }
        return s;
    }

    /** What a click must reach: well over the noise of this recording. */
    static double threshold(double[] strength) {
        if (strength.length == 0) {
            return Double.MAX_VALUE;
        }
        double[] some = new double[(strength.length + 47) / 48];
        for (int i = 0; i < some.length; i++) {
            some[i] = strength[i * 48];
        }
        Arrays.sort(some);
        return Math.max(LEAST_SOUND * CLICK / 2, 8 * some[some.length / 2]);
    }

    /**
     * The sample at which the click begins that is in [from, to), or -1. Of several, the first strong one: a later one
     * is an echo.
     */
    static int click(double[] strength, double least, int from, int to) {
        from = Math.max(0, from);
        to = Math.min(strength.length, to);
        double most = 0;
        for (int i = from; i < to; i++) {
            most = Math.max(most, strength[i]);
        }
        if (most < least) {
            return -1;
        }
        int at = from;
        while (strength[at] < Math.max(least, most / 2)) {
            at++;
        }
        for (int i = at + 1; i < Math.min(to, at + CLICK); i++) {
            if (strength[i] > strength[at]) {
                at = i;
            }
        }
        return at;
    }

    /** The samples of a click for one channel. */
    static short[] tone() {
        short[] s = new short[CLICK];
        for (int i = 0; i < CLICK; i++) {
            s[i] = (short) (24000 * Math.sin(2 * Math.PI * HERTZ * i / RATE));
        }
        return s;
    }
}
