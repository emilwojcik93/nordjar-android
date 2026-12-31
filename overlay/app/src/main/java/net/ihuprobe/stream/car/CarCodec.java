// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

/** The codec from the computer to the phone. The picture to the car is H.264 always. Testable on a PC. */
public final class CarCodec {
    private CarCodec() {
    }

    /**
     * chosen: "auto", "h265", "h264" or "av1"; h265, av1: the phone has a hardware decoder for it. The direct way is
     * "h264". "auto", and a choice without a decoder, is H.265 if the phone can, else H.264.
     */
    public static String pick(String chosen, boolean direct, boolean h265, boolean av1) {
        if (direct || chosen.equals("h264")) {
            return "h264";
        }
        if (chosen.equals("av1") && av1) {
            return "av1";
        }
        return h265 ? "h265" : "h264";
    }
}
