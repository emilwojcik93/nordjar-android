// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;
import android.graphics.Rect;

import com.limelight.binding.input.pad.PadDefaultsForTest;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class CarKeepsTest {
    /** Without a stream to a car nothing is held back: the stream screen stops as Nightjar stops it. */
    @Test
    public void withoutACarStreamNothingIsKept() {
        Game game = Robolectric.buildActivity(Game.class, new Intent()).get();
        assertEquals(false, CarOutput.keeps(game));
        assertEquals(false, CarOutput.stopped(game));
    }

    /** The row Pad, Keyboard, Menu on an upright and a sideways phone of 1080x2340 at density 3. */
    @Test
    public void theRowOfButtonsCoversNoControl() {
        for (int[] surface : new int[][] {{1080, 2340}, {2340, 1080}}) {
            int width = 3 * (96 + 8) * 3;               // three buttons of 96 dp with 4 dp on each side
            Rect row = new Rect((surface[0] - width) / 2, CarOutput.ROW_TOP_DP * 3, (surface[0] + width) / 2,
                    (CarOutput.ROW_TOP_DP + CarOutput.BUTTON_DP) * 3);
            assertTrue(row.left >= 0 && row.right <= surface[0]);
            for (Rect control : PadDefaultsForTest.shown(surface[0], surface[1], 3)) {
                assertTrue(surface[0] + ": " + control + " under " + row, !Rect.intersects(row, control));
            }
        }
    }
}
