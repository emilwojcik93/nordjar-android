// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The list of cases. A later group uses what an earlier group found, so the list is made again after each case. No
 * Android calls: testable on a PC.
 */
final class DelayPlan {
    private static final int[] KBPS = {3000, 7500, 15000, 25000};
    private static final int[][] BUFFERS = {{5, 2}, {5, 4}, {10, 2}, {10, 3}, {10, 4}, {10, 6}, {20, 3}};

    private DelayPlan() {
    }

    /** caps: of the car that is connected; net: the way to it; bluetooth: the car is a media device of the phone. */
    static List<DelayCase> cases(Caps caps, String net, boolean bluetooth, Map<String, DelayResult> done) {
        Map<String, DelayCase> all = new LinkedHashMap<>();
        DelayCase base = new DelayCase();
        base.net = net;
        if (caps.find(base.width, base.height) == null) {
            base.width = caps.sizes.get(0).width;
            base.height = caps.sizes.get(0).height;
        }
        if (!caps.probe) {
            base.bufferMs = 0;
        }
        add(all, base.copy());
        // The rate of pictures.
        List<DelayCase> rates = new ArrayList<>();
        for (int fps : new int[] {30, 60}) {
            DelayCase c = base.copy();
            c.fps = fps;
            rates.add(add(all, c));
        }
        int rate = best(rates, done, rates.get(0)).fps;
        // The size, at 30 and at 60.
        List<DelayCase> sizes = new ArrayList<>();
        for (int[] size : Sizes.GAME) {
            if (caps.find(size[0], size[1]) == null) {
                continue;
            }
            for (int fps : new int[] {30, 60}) {
                DelayCase c = base.copy();
                c.width = size[0];
                c.height = size[1];
                c.fps = fps;
                c = add(all, c);
                if (fps == rate) {
                    sizes.add(c);
                }
            }
        }
        DelayCase at = base.copy();
        at.fps = rate;
        DelayCase chosen = best(sizes, done, at);
        at.width = chosen.width;
        at.height = chosen.height;
        for (int kbps : KBPS) {
            DelayCase c = at.copy();
            c.kbps = kbps;
            add(all, c);
        }
        for (String encoder : DelayCase.ENCODERS) {
            DelayCase c = at.copy();
            c.encoder = encoder;
            add(all, c);
        }
        if (caps.probe) {
            DelayCase c = at.copy();
            c.udp = true;
            add(all, c);
            for (int[] buffer : BUFFERS) {
                DelayCase b = at.copy();
                b.bufferMs = buffer[0];
                b.buffers = buffer[1];
                add(all, b);
            }
        }
        DelayCase six = at.copy();
        six.channels = 6;
        add(all, six);
        for (int variant = 1; variant <= caps.variants; variant++) {
            DelayCase c = at.copy();
            c.present = variant;
            add(all, c);
        }
        if (bluetooth) {
            DelayCase c = at.copy();
            c.bluetooth = true;
            add(all, c);
        }
        return new ArrayList<>(all.values());
    }

    /** Of equal cases, the first. */
    private static DelayCase add(Map<String, DelayCase> all, DelayCase c) {
        DelayCase before = all.putIfAbsent(c.id(), c);
        return before == null ? c : before;
    }

    /** The lowest delay of the picture; of cases within 3 ms of it, the largest picture. */
    private static DelayCase best(List<DelayCase> of, Map<String, DelayResult> done, DelayCase otherwise) {
        double least = Double.MAX_VALUE;
        for (DelayCase c : of) {
            DelayResult r = done.get(c.id());
            if (r != null && r.usable()) {
                least = Math.min(least, r.video.median);
            }
        }
        DelayCase best = null;
        for (DelayCase c : of) {
            DelayResult r = done.get(c.id());
            if (r != null && r.usable() && r.video.median <= least + 3
                    && (best == null || (long) c.width * c.height > (long) best.width * best.height)) {
                best = c;
            }
        }
        return best != null ? best : otherwise;
    }
}
