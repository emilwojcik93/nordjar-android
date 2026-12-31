// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

/**
 * The fingers on the screen of the car, as input for the computer: as touch, or as the mouse with the left button.
 * One thread only. No Android calls: testable on a PC.
 */
public final class Fingers {
    public static final int DOWN = 0;
    public static final int MOVED = 1;
    public static final int UP = 2;
    public static final int CANCELLED = 3;

    public interface Input {
        /** x, y: 0 to 1 of the stream. */
        void touch(int phase, int finger, float x, float y);
        /** The pointer at x, y of a picture of width and height. */
        void mouse(int x, int y, int width, int height);
        void button(boolean down);
    }

    private final Input input;
    private final int[][] at = new int[10][];
    /** The finger that holds the button, or -1. */
    private int held = -1;
    private boolean asMouse;

    public Fingers(Input input) {
        this.input = input;
    }

    /** x, y: 0 to 65535 of the stream, as TOUCH has them. mode: "touch", "mouse" or "off". */
    public void finger(String mode, int finger, int phase, int x, int y, int width, int height) {
        if (finger < 0 || finger >= at.length || phase < DOWN || phase > CANCELLED || "off".equals(mode)) {
            return;
        }
        if (phase != DOWN && at[finger] == null) {
            return;
        }
        boolean mouse = "mouse".equals(mode);
        if (mouse != asMouse) {
            release();
            asMouse = mouse;
            if (phase != DOWN) {
                return;
            }
        }
        boolean ends = phase == UP || phase == CANCELLED;
        at[finger] = ends ? null : new int[] {x, y};
        if (!mouse) {
            input.touch(phase, finger, x / 65535f, y / 65535f);
            return;
        }
        if (phase == DOWN && held < 0) {
            held = finger;
        } else if (finger != held) {
            return;
        }
        input.mouse((int) ((long) x * (width - 1) / 65535), (int) ((long) y * (height - 1) / 65535), width, height);
        if (phase == DOWN || ends) {
            input.button(!ends);
        }
        if (ends) {
            held = -1;
        }
    }

    /** All fingers up: the car has gone, or the stream ends. */
    public void release() {
        for (int finger = 0; finger < at.length; finger++) {
            if (at[finger] != null) {
                if (!asMouse) {
                    input.touch(CANCELLED, finger, at[finger][0] / 65535f, at[finger][1] / 65535f);
                }
                at[finger] = null;
            }
        }
        if (held >= 0) {
            input.button(false);
            held = -1;
        }
    }
}
