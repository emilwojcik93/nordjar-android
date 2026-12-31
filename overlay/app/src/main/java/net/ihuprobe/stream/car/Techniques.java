// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What the page "Supported here" shows: each technique, its state, its value now and the recommended one. No Android calls. */
final class Techniques {
    enum State { HERE, NOT_HERE, UNKNOWN }

    static final class Item {
        /** Also the key in the values. */
        final String id;
        final State state;
        final String now;
        final String recommended;
        /** The values that can be chosen; null: there is nothing to set. */
        final String[] choices;

        Item(String id, State state, String now, String recommended, String[] choices) {
            this.id = id;
            this.state = state;
            this.now = now;
            this.recommended = recommended;
            this.choices = choices;
        }

        /** "Set the recommended values" changes it. */
        boolean differs() {
            return choices != null && state != State.NOT_HERE && !now.equals(recommended);
        }
    }

    /** As CarSettings.AUTO, which has Android calls. */
    private static final String AUTO = "auto";
    private static final String[] ON_OFF = {"on", "off"};

    private Techniques() {
    }

    /**
     * now: the present value of each technique that has a setting (size "auto" or "896x1024", fps "0", "30" or "60",
     * kbps, lower, grace in s, roaming, even, scale in %, rtx "host", "on" or "off", channels, fec "host", "auto" or a
     * number). host: CarSettings.host(); empty while no computer was connected.
     */
    static List<Item> items(Map<String, String> now, String host, Caps caps) {
        Map<String, String> pc = Text.read(host);
        List<Item> items = new ArrayList<>();
        List<String> sizes = new ArrayList<>();
        sizes.add(AUTO);
        for (Caps.Size s : caps.sizes) {
            sizes.add(s.name());
        }
        add(items, now, "size", State.HERE, AUTO, sizes.toArray(new String[0]));
        // "Automatic" is 30: a car showed no more in its full place.
        String fps = now.getOrDefault("fps", "0");
        items.add(new Item("fps", State.HERE, "0".equals(fps) ? "30" : fps, "30", new String[] {"30", "60"}));
        add(items, now, "kbps", State.HERE, "0", new String[] {"0", "5000", "8000", "12000", "16000", "20000"});
        add(items, now, "lower", of(pc, "bitrate"), "on", ON_OFF);
        add(items, now, "fec", of(pc, "fec"), "auto", new String[] {"auto", "host"});
        add(items, now, "grace", State.HERE, "30", new String[] {"0", "15", "20", "30", "60"});
        add(items, now, "roaming", of(pc, "roaming"), "on", ON_OFF);
        State even = caps.app.isEmpty() ? State.UNKNOWN : caps.atLeast(Caps.EVEN_APP) ? State.HERE : State.NOT_HERE;
        add(items, now, "even", even, "off", ON_OFF);
        add(items, now, "scale", of(pc, "scale"), "100", new String[] {"100", "125", "150", "200"});
        add(items, now, "rtx", of(pc, "rtx"), "off", new String[] {"off", "on", "host"});
        items.add(new Item("framegen", of(pc, null), "", "", null));
        add(items, now, "channels", State.HERE, "2", new String[] {"2", "6", "8"});
        add(items, now, "sound_delay", State.HERE, "60", new String[] {"40", "60", "100", "200"});
        items.add(new Item("codec", State.HERE, "", "", null));
        items.add(new Item("hdr", State.NOT_HERE, "", "", null));
        return items;
    }

    /**
     * Error correction and patience of a car stream: the choice of the page, else what the person set in Nightjar,
     * else the value for the car.
     */
    static String ofCar(String page, String nightjar, String untouched, String car) {
        return page != null ? page : nightjar.equals(untouched) ? car : nightjar;
    }

    private static void add(List<Item> items, Map<String, String> now, String id, State state, String recommended,
            String[] choices) {
        String value = now.getOrDefault(id, recommended);
        // "Automatic" channels are 2.
        items.add(new Item(id, state, id.equals("channels") && value.equals("0") ? "2" : value, recommended, choices));
    }

    private static State of(Map<String, String> pc, String key) {
        if (pc.isEmpty()) {
            return State.UNKNOWN;
        }
        // Frame generation is set in the game itself: every computer can.
        return key == null || "1".equals(pc.get(key)) ? State.HERE : State.NOT_HERE;
    }

    /** What "Set the recommended values" changes: id and new value. */
    static Map<String, String> changes(List<Item> items) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Item item : items) {
            if (item.differs()) {
                out.put(item.id, item.recommended);
            }
        }
        return out;
    }
}
