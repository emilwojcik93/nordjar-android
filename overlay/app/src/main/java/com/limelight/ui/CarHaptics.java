// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.ui;

/**
 * NordJar: the phone vibrates for the game. Android ends that vibration when a view plays its click, and the PC sends
 * only changes, so the game's vibration would be gone. No view makes a click meanwhile.
 */
public final class CarHaptics {
    public static volatile boolean gameRumble;

    private CarHaptics() {
    }
}
