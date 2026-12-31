// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.input.pad;

import android.graphics.Rect;

import java.util.ArrayList;
import java.util.List;

/** The places of the controls of the on-screen controller as it starts, for a test from another package. */
public final class PadDefaultsForTest {
    public static List<Rect> shown(float width, float height, float density) {
        List<Rect> all = new ArrayList<>();
        float u = PadLayout.unit(width, height, density);
        float[] center = new float[2];
        for (PadLayout.Control c : PadLayout.Control.values()) {
            if (c.hiddenByDefault || c.steam) {
                continue;
            }
            PadLayout.defaultCenter(c, width, height, u, density, center);
            float w = PadLayout.width(c, u, density, 1) / 2;
            float h = PadLayout.height(c, u, density, 1) / 2;
            all.add(new Rect((int) (center[0] - w), (int) (center[1] - h), (int) (center[0] + w),
                    (int) (center[1] + h)));
        }
        return all;
    }
}
