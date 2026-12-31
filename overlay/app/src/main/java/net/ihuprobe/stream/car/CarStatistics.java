// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * The numbers of the link in words, in groups that the person chooses: a long text for the phone and up to three short
 * lines for the car. No Android calls: testable on a PC.
 */
public final class CarStatistics {
    public static final String GAME = "game";
    public static final String STREAM = "stream";
    public static final String DISPLAY = "display";
    public static final String SOUND = "sound";
    public static final String DELAY = "delay";
    /** The groups, in the order in which they are shown on the phone. */
    static final String[] GROUPS = {GAME, STREAM, DISPLAY, SOUND, DELAY};
    /** The order in the car: the delay stands beside the time of the computer, where nothing pushes it out. */
    private static final String[] CAR = {GAME, DELAY, STREAM, DISPLAY, SOUND};
    /** The most characters of each group in the car, in the order of CAR. */
    private static final int[] WIDEST = {15, 18, 60, 49, 38};
    /** The most characters of a line for the car, lines, and bytes of UTF-8 of all lines (OVERLAY). */
    static final int LINE = 60;
    static final int LINES = 3;
    static final int BYTES = 200;
    private static final String PART = " · ";
    private static final String UNKNOWN = "—";

    private CarStatistics() {
    }

    /** The words of the long text, in the language of the phone. */
    public static final class Words {
        /** %1 time of the computer for a picture. */
        public String computer;
        /** %1 round trip to the computer, %2 pictures a second, %3 Mb/s, %4 wait for the socket, %5 not sent, %6 lost. */
        public String link;
        /** Added to link if the network loss is known: %1 pictures. */
        public String lost;
        /** %1 shown, %2 came, %3 skipped, %4 decoder ms, %5 round trip, %6 size. */
        public String car;
        /** %1 state, %2 ms that wait in the car, %3 gaps. */
        public String sound;
        /** %1 ms. */
        public String delay;
        /** The values of "sound" in REPORT, in this order: idle, asking, on, refused, taken, hushed. */
        public String[] soundStates;
    }

    private static final String[] SOUND_STATES = {"idle", "asking", "on", "refused", "taken", "hushed"};
    private static final String[] SOUND_IN_CAR = {"idle", "asks", "on", "refused", "taken", "muted"};

    /**
     * How many lines the groups need in the car, 0 to 3. It depends on the groups only, not on the numbers, so that the
     * strip under the picture keeps its height. SETTINGS `overlay` is this number.
     */
    public static int lines(Collection<String> groups) {
        int most = 0;
        for (int line : places(groups)) {
            most = Math.max(most, line + 1);
        }
        return most;
    }

    /**
     * The line of each group of CAR, -1 for a group that is not chosen. It depends on the groups only, not on the numbers:
     * a group that changes its line with each new number cannot be read. A group that has no line of its own goes to the
     * line with the most room.
     */
    private static int[] places(Collection<String> groups) {
        int[] places = new int[CAR.length];
        int[] used = new int[LINES];
        for (int i = 0; i < CAR.length; i++) {
            places[i] = -1;
            if (!groups.contains(CAR[i])) {
                continue;
            }
            int most = 0;
            for (int line = 0; line < LINES && places[i] < 0; line++) {
                if (used[line] == 0 || used[line] + PART.length() + WIDEST[i] <= LINE) {
                    places[i] = line;
                } else if (used[line] < used[most]) {
                    most = line;
                }
            }
            if (places[i] < 0) {
                places[i] = most;
            }
            used[places[i]] += (used[places[i]] == 0 ? 0 : PART.length()) + WIDEST[i];
        }
        return places;
    }

    /**
     * The lines for the car, parted by \n. A number that nobody knows is left out. Each group has its own line (places).
     * A number that has no room there is left out whole, so no character is ever cut.
     */
    public static String car(Collection<String> groups, LinkNumbers n, String size) {
        int[] places = places(groups);
        String[] lines = new String[LINES];
        int bytes = 0;
        for (int i = 0; i < CAR.length; i++) {
            int line = places[i];
            for (String item : line < 0 ? new ArrayList<String>() : items(CAR[i], n, size)) {
                String next = lines[line] == null ? item : lines[line] + PART + item;
                // A new line costs its \n; the first line has none, which leaves one byte unused.
                int more = utf8(next) - (lines[line] == null ? -1 : utf8(lines[line]));
                if (next.length() <= LINE && bytes + more <= BYTES) {
                    lines[line] = next;
                    bytes += more;
                }
            }
        }
        StringBuilder all = new StringBuilder();
        for (String line : lines) {
            if (line != null) {
                all.append(all.length() == 0 ? "" : "\n").append(line);
            }
        }
        return all.toString();
    }

    private static int utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8).length;
    }

    private static List<String> items(String group, LinkNumbers n, String size) {
        List<String> items = new ArrayList<>();
        switch (group) {
            case GAME:
                // The computer tells no frame rate of the game, only its time for a picture.
                add(items, "PC ", n.hostMs, " ms");
                break;
            case STREAM:
                add(items, "net ", n.hostRttMs, " ms");
                items.add(mbps(n.kbps, '.') + " Mb/s");
                items.add("not sent " + n.dropped);
                add(items, "lost ", n.lost, "");
                add(items, "wait ", n.queueMs, " ms");
                break;
            case DISPLAY:
                long shown = number(n, "shown");
                items.add("car " + (shown < 0 ? n.pictures : shown) + " fps");
                add(items, "dec. ", number(n, "decoder"), " ms");
                add(items, "skip ", number(n, "skipped"), "");
                if (!size.isEmpty()) {
                    items.add(size);
                }
                break;
            case SOUND:
                String state = state(n, SOUND_IN_CAR);
                if (state != null) {
                    items.add("sound " + state);
                    long gaps = number(n, "sound_gaps");
                    if (gaps > 0) {         // before the wait: this is the number that tells of a fault
                        items.add("gaps " + gaps);
                    }
                    add(items, "", number(n, "sound_wait"), " ms");
                }
                break;
            default:
                add(items, "delay ~", delayMs(n), " ms");
        }
        return items;
    }

    private static void add(List<String> items, String before, long value, String after) {
        if (value >= 0) {
            items.add(before + value + after);
        }
    }

    /** The long text for the phone: the chosen groups. */
    public static String text(Words w, Collection<String> groups, LinkNumbers n, String size) {
        List<String> parts = new ArrayList<>();
        if (groups.contains(GAME)) {
            if (n.hostMs >= 0) {        // left out while the computer has never told it
                parts.add(String.format(w.computer, or(n.hostMs)));
            }
        }
        if (groups.contains(STREAM)) {
            parts.add(String.format(w.link, or(n.hostRttMs), n.pictures, mbps(n.kbps, '.'), n.queueMs, n.dropped,
                    n.lost < 0 ? "" : PART + String.format(w.lost, n.lost)));
        }
        if (groups.contains(DISPLAY)) {
            parts.add(String.format(w.car, value(n, "shown"), value(n, "came"), value(n, "skipped"),
                    value(n, "decoder"), value(n, "rtt"), size.isEmpty() ? UNKNOWN : size));
        }
        if (groups.contains(SOUND)) {
            String state = state(n, w.soundStates);
            parts.add(String.format(w.sound, state == null ? UNKNOWN : state, value(n, "sound_wait"), value(n, "sound_gaps")));
        }
        long delay = delayMs(n);
        if (groups.contains(DELAY) && delay >= 0) {
            parts.add(String.format(w.delay, delay));
        }
        return String.join("\n", parts);
    }

    private static String state(LinkNumbers n, String[] names) {
        for (int i = 0; i < SOUND_STATES.length; i++) {
            if (SOUND_STATES[i].equals(n.report.get("sound"))) {
                return names[i];
            }
        }
        return null;
    }

    /**
     * An estimate of the delay of a picture: the computer's time, half the round trip to it, what the phone adds and
     * the car's part. -1 while any of them is unknown, because the sum would look too good.
     */
    static long delayMs(LinkNumbers n) {
        long car = car(n);
        return car < 0 || n.hostRttMs < 0 || n.hostMs < 0 || n.phoneMs < 0
                ? -1 : n.hostRttMs / 2 + n.hostMs + n.phoneMs + car;
    }

    /** From the socket of the phone to the car's screen: the wait, half the round trip and the decoder. */
    private static long car(LinkNumbers n) {
        long rtt = number(n, "rtt");
        long decoder = number(n, "decoder");
        return rtt < 0 || decoder < 0 ? -1 : n.queueMs + rtt / 2 + decoder;
    }

    private static long number(LinkNumbers n, String key) {
        return Text.number(n.report.get(key), -1);
    }

    private static String value(LinkNumbers n, String key) {
        return or(number(n, key));
    }

    private static String or(long value) {
        return value < 0 ? UNKNOWN : Long.toString(value);
    }

    private static String mbps(long kbps, char comma) {
        long tenths = (kbps + 50) / 100;
        return tenths < 100 && tenths % 10 != 0 ? "" + tenths / 10 + comma + tenths % 10 : Long.toString((kbps + 500) / 1000);
    }
}
