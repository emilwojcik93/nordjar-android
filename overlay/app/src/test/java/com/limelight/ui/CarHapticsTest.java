// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.view.View;

import com.limelight.binding.input.pad.PadHapticStyle;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class CarHapticsTest {
    @After
    public void quiet() {
        CarHaptics.gameRumble = false;
    }

    /** The last click of a view that played one, or -1. */
    private static int clicked(java.util.function.Consumer<View> what) {
        View view = new View(RuntimeEnvironment.getApplication());
        what.accept(view);
        return shadowOf(view).lastHapticFeedbackPerformed();
    }

    @Test
    public void noClickEndsTheVibrationOfTheGame() {
        com.limelight.LeftOut.assumeIn("haptics");
        assertNotEquals(-1, clicked(v -> Haptics.perform(v, Haptics.Kind.CLICK)));
        CarHaptics.gameRumble = true;
        assertEquals(-1, clicked(v -> Haptics.perform(v, Haptics.Kind.CLICK)));
        assertEquals(-1, clicked(v -> Haptics.performStyle(v, PadHapticStyle.INHERIT, Haptics.Kind.CLICK)));
        // A style of its own goes to the vibrator, past perform().
        assertEquals(-1, clicked(v -> Haptics.performStyle(v, PadHapticStyle.HEAVY, Haptics.Kind.CLICK)));
        assertEquals(false, shadowOf(vibrator()).isVibrating());
        CarHaptics.gameRumble = false;
        clicked(v -> Haptics.performStyle(v, PadHapticStyle.HEAVY, Haptics.Kind.CLICK));
        assertEquals(true, shadowOf(vibrator()).isVibrating());
    }

    private static Vibrator vibrator() {
        return RuntimeEnvironment.getApplication().getSystemService(VibratorManager.class).getDefaultVibrator();
    }
}
