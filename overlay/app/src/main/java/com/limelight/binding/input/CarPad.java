// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.input;

/**
 * NordJar: the person can have the on-screen controller on the phone although a real one is connected. Both are player 1
 * then. The one that was used last vibrates: the phone for the on-screen controller, or the real one.
 */
public final class CarPad {
    private final ControllerHandler handler;
    /** True while the on-screen controller is wanted on the phone. */
    public volatile java.util.function.BooleanSupplier inUse = () -> false;
    private volatile boolean onscreenLast;
    /** The phone vibrates for the on-screen controller. */
    private boolean rumbles;

    CarPad(ControllerHandler handler) {
        this.handler = handler;
    }

    /** The person took the on-screen controller (true), or the real one. A vibration that is on moves there. */
    public void taken(boolean onscreen) {
        onscreenLast = onscreen;
        synchronized (handler.rumbleLock) {
            short[] levels = handler.rumbleLevels.get((short) 0);
            short low = levels == null ? 0 : levels[0];
            short high = levels == null ? 0 : levels[1];
            if (rumbles || low != 0 || high != 0) {
                handler.rumble.handleRumble((short) 0, low, high);
            }
        }
    }

    void onscreenInput() {
        if (!onscreenLast && inUse.getAsBoolean()) {
            taken(true);
        }
    }

    void input(ControllerHandler.GenericControllerContext context) {
        // A stick that lies still can send small numbers: only a real press or push counts.
        if (onscreenLast && context != handler.defaultContext && (context.inputMap != 0
                || context.leftTrigger != 0 || context.rightTrigger != 0
                || pushed(context.leftStickX) || pushed(context.leftStickY)
                || pushed(context.rightStickX) || pushed(context.rightStickY))) {
            taken(false);
        }
    }

    private static boolean pushed(short stick) {
        return Math.abs((int) stick) > 0x3000;
    }

    /** One vibration from the computer. */
    Turn turn(short controllerNumber) {
        return new Turn(controllerNumber, controllerNumber == 0 && handler.prefConfig.vibrateOsc
                && !handler.prefConfig.onlyL3R3 && inUse.getAsBoolean());
    }

    /** What the vibration code of Nightjar asks about one vibration. */
    final class Turn {
        private final short controllerNumber;
        private final boolean shown, onscreen;
        private boolean phoneForPad;

        private Turn(short controllerNumber, boolean shown) {
            this.controllerNumber = controllerNumber;
            this.shown = shown;
            this.onscreen = shown && onscreenLast;
        }

        /** The level for a real controller. */
        short real(short level) {
            return onscreen ? 0 : level;
        }

        /** For the rule of Nightjar for the vibrator of the phone. */
        boolean found(boolean realController) {
            return realController && !onscreen;
        }

        /** True if the vibration for the on-screen controller must stop on the phone. */
        boolean leaves(boolean realController) {
            // The rule lets the phone vibrate only when no real controller is player 1.
            phoneForPad = shown && (onscreen || !realController);
            if (controllerNumber != 0 || phoneForPad || !rumbles) {
                return false;
            }
            rumbles = false;
            return true;
        }

        /** The rule gave the vibration to the phone. */
        void phone(boolean on) {
            rumbles = phoneForPad && on;
        }
    }
}
