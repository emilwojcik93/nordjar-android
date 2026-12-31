// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import java.util.Set;

/** The plan without the sizes that this car has said it cannot show. No Android calls: testable on a PC. */
final class CarPlan {
    private CarPlan() {
    }

    /** cannot: names like "896x1024". Null if no size is left. */
    static Plan of(Caps caps, String size, int fps, int channels, Set<String> cannot) {
        Plan p = Plan.of(caps, size, fps, channels);
        for (int i = 0; cannot.contains(p.width + "x" + p.height); i++) {
            Caps.Size next = Plan.after(caps, p.width, p.height);
            if (next == null || i > caps.sizes.size()) {
                return null;
            }
            p = Plan.of(caps, next.name(), fps, channels);
        }
        return p;
    }
}
