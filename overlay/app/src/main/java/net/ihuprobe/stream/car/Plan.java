// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

/** What the host is asked for, from the settings and from what the car can do. No Android calls: testable on a PC. */
public final class Plan {
    public final int width;
    public final int height;
    public final int fps;
    /** 2, 6 or 8. */
    public final int channels;

    private Plan(int width, int height, int fps, int channels) {
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.channels = channels;
    }

    /**
     * kbit/s that the computer is asked for: the chosen rate, or with 0 ("auto") the best that fits the picture: 0.4 bit
     * for each point of each picture at 30 a second, 1.5 times that at 60, rounded to 500, from 3000 to 20000.
     */
    public int kbps(int chosen) {
        return kbps(width, height, fps, chosen);
    }

    /**
     * The most that "auto" takes while the phone's internet is mobile data, or for a car on the phone's hotspot (its
     * link carries less than a cable).
     */
    static final int MOBILE_KBPS = 6000;

    /**
     * As kbps(chosen), for the way to the car ("usb", "hotspot" or "other", null if not known) and for the phone's
     * internet.
     */
    public int kbps(int chosen, String way, boolean mobile) {
        return over(way, mobile, chosen, kbps(chosen));
    }

    /** kbps as it is here: "auto" (chosen 0) takes at most MOBILE_KBPS over a hotspot or with mobile data. */
    static int over(String way, boolean mobile, int chosen, int kbps) {
        return chosen <= 0 && (mobile || "hotspot".equals(way)) ? Math.min(kbps, MOBILE_KBPS) : kbps;
    }

    /**
     * A direct stream was asked at this rate, and the car now starts its picture over this way: true if "auto" would
     * ask another rate, so the stream has to start again. A rate that the person chose stays.
     */
    public boolean otherRate(int asked, int chosen, String way, boolean mobile) {
        return chosen <= 0 && way != null && kbps(chosen, way, mobile) != asked;
    }

    /** As kbps(chosen), for any size and rate. */
    static int kbps(int width, int height, int fps, int chosen) {
        if (chosen > 0) {
            return chosen;
        }
        double best = 0.4 * width * height * 30 / 1000 * (fps >= 60 ? 1.5 : 1);
        return (int) Math.max(3000, Math.min(20000, Math.round(best / 500) * 500));
    }

    /**
     * size: "auto" or "896x1024". fps: 0 (automatic), 30 or 60. channels: 0 (automatic), 2, 6 or 8.
     * Automatic is the size of best(), 30 pictures a second, and stereo. A car drew 30 pictures a second at most in its
     * full place, 60 only made the delay longer (39 ms in place of 16), and it took six channels without an error and
     * stayed silent.
     */
    public static Plan of(Caps caps, String size, int fps, int channels) {
        int[] chosen = Caps.size(size);
        Caps.Size s = chosen == null ? null : caps.find(chosen[0], chosen[1]);
        if (s == null) {
            s = best(caps);
        }
        int rate = fps == 60 ? 60 : 30;
        int sound = channels == 6 || channels == 8 ? channels : 2;
        return new Plan(s.width, s.height, rate, sound);
    }

    /**
     * 748x856 if the car says that it takes a picture as large as its place: nothing is scaled, and a car showed it
     * after 46 ms and 896x1024 after 67 ms. Otherwise 896x1024.
     */
    private static Caps.Size best(Caps caps) {
        Caps.Size own = "good".equals(caps.exact) ? caps.find(Sizes.EXACT[0], Sizes.EXACT[1]) : null;
        if (own == null) {
            own = caps.find(Sizes.GAME[0][0], Sizes.GAME[0][1]);
        }
        return own != null ? own : caps.sizes.get(0);
    }

    /** The order in which sizes are tried after one that the car could not show: the exact one, then from the largest. */
    private static final int[][] FALLBACK = {Sizes.EXACT, {896, 1024}, {784, 896}, {672, 768}, {560, 640}, {448, 512}};

    /** The next size after one that the car could not show, or null. */
    public static Caps.Size after(Caps caps, int width, int height) {
        boolean past = false;
        for (int[] size : FALLBACK) {
            Caps.Size s = caps.find(size[0], size[1]);
            if (past && s != null) {
                return s;
            }
            past |= size[0] == width && size[1] == height;
        }
        return null;
    }
}
