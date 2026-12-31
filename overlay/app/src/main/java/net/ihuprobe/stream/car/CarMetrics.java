// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

/**
 * METRICS (docs/PROTOCOL.md) of one stream after the other: start once, run each 10 s, end once. Only numbers and
 * words of fixed lists. A value that nobody knows is left out. No Android calls: testable on a PC.
 */
final class CarMetrics {
    static final long RUN_MS = 10000;

    interface Out {
        /** The setting "Metrics in the log of the car". */
        boolean on();
        /** One line for the journal of the phone. */
        void journal(String line);
        /** To the car; false if no car that is a display is connected. */
        boolean car(String text);
    }

    /** Counters since any fixed time, and the values of this moment; -1 (or less) if unknown. */
    static final class Sample {
        long pictures, bytes, dropped, queuedMs, soundDroppedMs, keys;
        long lost = -1, hostTenths = -1, hostCount = -1;
        long queueMost = -1, rtt = -1, rttVar = -1, delay = -1, temp = -1, battery = -1;
    }

    private final Out out;
    private Sample before;
    private long begun;
    private long ran;
    private long most = -1;
    /** The start that no car has got yet. */
    private String start;

    CarMetrics(Out out) {
        this.out = out;
    }

    synchronized boolean running() {
        return before != null;
    }

    /** direct: the way of the picture; codec "h264", "h265" or "av1"; net and link as of net() and link(). */
    synchronized void begin(long now, Sample first, int width, int height, int fps, boolean direct, String codec,
            int kbps, int channels, String app, String net, String link) {
        before = first;
        begun = ran = now;
        most = -1;
        StringBuilder s = new StringBuilder("event=start");
        if (width > 0 && height > 0) {
            s.append("\nsize=").append(width).append('x').append(height);
        }
        put(s, "fps", fps > 0 ? fps : -1);
        word(s, "path", direct ? "direct" : "encoded");
        word(s, "codec", codec);
        put(s, "kbps", kbps > 0 ? kbps : -1);
        put(s, "channels", channels > 0 ? channels : -1);
        word(s, "app", app);
        word(s, "net", net);
        word(s, "link", link);
        start = s.toString();
        if (out.on()) {
            journal(start);
            sendStart();
        }
    }

    /** Once a second. */
    synchronized void tick(long now, Sample s) {
        if (before == null) {
            return;
        }
        most = Math.max(most, s.queueMost);
        sendStart();
        if (now - ran < RUN_MS) {
            return;
        }
        StringBuilder text = new StringBuilder("event=run");
        long sent = since(s.pictures, before.pictures);
        put(text, "pictures", sent);
        long bytes = since(s.bytes, before.bytes);
        put(text, "kbps", bytes < 0 ? -1 : bytes * 8 / (now - ran));
        put(text, "lost", since(s.lost, before.lost));
        put(text, "dropped", since(s.dropped, before.dropped));
        long queued = since(s.queuedMs, before.queuedMs);
        put(text, "queue", sent <= 0 || queued < 0 ? -1 : queued / sent);
        put(text, "queue_most", most);
        long hosts = since(s.hostCount, before.hostCount);
        long tenths = since(s.hostTenths, before.hostTenths);
        put(text, "host_ms", hosts <= 0 || tenths < 0 ? -1 : tenths / hosts / 10);
        put(text, "rtt", s.rtt);
        put(text, "rtt_var", s.rttVar);
        put(text, "sound_dropped", since(s.soundDroppedMs, before.soundDroppedMs));
        put(text, "keys", since(s.keys, before.keys));
        put(text, "delay", s.delay);
        put(text, "temp", s.temp);
        put(text, "battery", s.battery);
        before = s;
        ran = now;
        most = -1;
        if (out.on()) {
            journal(text.toString());
            out.car(text.toString());
        }
    }

    /** code: the number of the end; by: "person", "computer", "network" or "car". */
    synchronized void end(long now, int code, String by) {
        if (before == null) {
            return;
        }
        before = null;
        StringBuilder text = new StringBuilder("event=end");
        put(text, "seconds", (now - begun) / 1000);
        text.append("\ncode=").append(code);
        word(text, "by", by);
        if (out.on()) {
            sendStart();
            journal(text.toString());
            out.car(text.toString());
        }
        start = null;
    }

    private void sendStart() {
        if (start != null && out.on() && out.car(start)) {
            start = null;
        }
    }

    private void journal(String text) {
        out.journal("metrics " + text.replace('\n', ' '));
    }

    private static long since(long now, long then) {
        return now < 0 || then < 0 ? -1 : now - then;
    }

    private static void put(StringBuilder text, String key, long value) {
        if (value >= 0) {
            text.append('\n').append(key).append('=').append(value);
        }
    }

    /** Only the characters that the car keeps; anything else would be a sign that this is no fixed word. */
    private static void word(StringBuilder text, String key, String value) {
        if (value != null && value.matches("[a-z0-9.\\-]{1,24}")) {
            text.append('\n').append(key).append('=').append(value);
        }
    }

    /**
     * The network that a car comes over: "mobile" (refused), "usb", "hotspot" (the phone's own) or "other". name: of
     * the interface; cellular: a network of mobile data has it (also a VPN over mobile data); client: a network that
     * the phone joined has it, so it is not the phone's own hotspot.
     */
    static String way(String name, boolean cellular, boolean client) {
        if (cellular || name != null && name.matches("(v4-)?(rmnet|ccmni|pdp|ppp|clat|wwan|seth).*")) {
            return "mobile";
        }
        if (name != null && name.matches("(usb|rndis|ncm).*")) {
            return "usb";
        }
        return !client && name != null && name.matches("(wlan|swlan|softap|ap).*") ? "hotspot" : "other";
    }

    /** newCar: "ask", "usb" or "always"; way: as of way(). Never on a network that others share with the phone. */
    static boolean acceptsNew(String newCar, String way) {
        return way.equals("usb") && (newCar.equals("usb") || newCar.equals("always"))
                || way.equals("hotspot") && newCar.equals("always");
    }

    /** The way to the car, from the name of the network interface of the socket. */
    static String link(String name) {
        if (name != null && name.matches("(usb|rndis|ncm).*")) {
            return "usb";
        }
        return name != null && name.matches("(wlan|swlan|ap).*") ? "wifi" : "other";
    }
}
