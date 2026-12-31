// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

/**
 * The patience in a network gap of the car stream that starts. Nightjar gives it to the connection from its settings,
 * which it reads again there: a patch asks here first. So its settings stay as they are.
 */
public final class CarGrace {
    private static volatile int seconds = -1;

    private CarGrace() {
    }

    /** For the stream that starts now; -1: it is no car stream. */
    public static void set(int value) {
        seconds = value;
    }

    public static int or(int own) {
        int car = seconds;
        return car < 0 ? own : car;
    }
}
