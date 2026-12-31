// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

/** The sizes of the picture. No Android calls: testable on a PC. */
final class Sizes {
    /**
     * The sizes for games, the largest first: all have the shape 7:8 of the car's place. A landscape size filled only
     * a part of the display.
     */
    static final int[][] GAME = {{896, 1024}, {784, 896}, {748, 856}, {672, 768}, {560, 640}, {448, 512}};
    /** One point of the stream for one point of the place of an IHU 3.0. */
    static final int[] EXACT = {748, 856};

    /** True if the size has the shape of the place, 7:8. */
    static boolean game(int width, int height) {
        return height > 0 && width * 100 >= height * 86 && width * 100 <= height * 89;
    }

    /** The density of the car's display. The 9 inch screen is seen from an arm's length. */
    static final int DPI = 240;

    /**
     * The size of the display for a car that is no display of the stream: with exact, the place itself (in even
     * numbers) if it has the shape 7:8, an encoder and the car can take it; otherwise 896x1024.
     */
    static int[] display(int placeWidth, int placeHeight, boolean exact) {
        if (exact && game(placeWidth, placeHeight) && placeWidth >= 128 && placeHeight <= 1088) {
            return new int[] {placeWidth & ~1, placeHeight & ~1};
        }
        return GAME[0].clone();
    }

    /** Pictures a second that go to the car: what it asks, at most 60; 30 if it asks nothing. */
    static int fps(int asked) {
        return asked <= 0 ? 30 : Math.min(60, asked);
    }

    /** Pictures a second that are asked from the host: the chosen rate, but no more than the car takes. */
    static int streamFps(int chosen, int carFps) {
        return carFps > 0 ? Math.min(chosen, carFps) : chosen;
    }

    /** The lowest H.264 level (31 is 3.1) that holds the size, the rate and the bits. */
    static int level(int width, int height, int fps, int bitRate) {
        int blocks = (width + 15) / 16 * ((height + 15) / 16);
        long second = (long) blocks * fps;
        if (second <= 108000 && blocks <= 3600 && bitRate <= 14000000) {
            return 31;
        }
        if (second <= 216000 && blocks <= 5120 && bitRate <= 20000000) {
            return 32;
        }
        return second <= 245760 && bitRate <= 20000000 ? 40 : 42;
    }
}
