// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** JVM tests of the numbers in words. Run tests/run-ui.sh. */
public final class UiTests {
    private static int checks;
    private static int failed;

    private static void same(String what, Object want, Object got) {
        checks++;
        if (!want.equals(got)) {
            failed++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    public static void main(String[] args) {
        Map<String, String> report = Text.read("shown=30\ncame=31\nskipped=1\ndecoder=10\nrtt=12\nsound=on\nsound_wait=60\nsound_gaps=0");
        LinkNumbers n = new LinkNumbers(31, 12000, 0, 10, 8, 24, 0, 0, report);
        LinkNumbers empty = new LinkNumbers(29, 4500, 2, 3, -1, -1, -1, -1, new HashMap<>());
        List<String> all = Arrays.asList(CarStatistics.GROUPS);
        List<String> none = Collections.emptyList();
        List<String> start = Arrays.asList("stream", "display");

        same("no groups, no line", 0, CarStatistics.lines(none));
        same("one group", 1, CarStatistics.lines(Arrays.asList("delay")));
        same("two short groups share a line", 1, CarStatistics.lines(Arrays.asList("game", "delay")));
        same("two long groups", 2, CarStatistics.lines(start));
        same("all groups, never more than three", 3, CarStatistics.lines(all));
        same("nothing to show", "", CarStatistics.car(none, n, "896×1024"));
        same("the lines from the start", "net 24 ms · 12 Mb/s · not sent 0 · lost 0 · wait 10 ms\ncar 30 fps · dec. 10 ms · skip 1 · 896×1024",
                CarStatistics.car(start, n, "896×1024"));
        same("without the car and the computer: the same lines", "4.5 Mb/s · not sent 2 · wait 3 ms\ncar 29 fps",
                CarStatistics.car(start, empty, ""));
        same("short groups in one line", "PC 8 ms · delay ~46 ms", CarStatistics.car(Arrays.asList("delay", "game"), n, ""));
        same("sound", "sound on · 60 ms", CarStatistics.car(Arrays.asList("sound"), n, ""));
        same("sound with gaps", "sound on · gaps 3 · 60 ms", CarStatistics.car(Arrays.asList("sound"),
                new LinkNumbers(31, 12000, 0, 10, 8, 24, 0, 0, Text.read("sound=on\nsound_wait=60\nsound_gaps=3")), ""));
        same("all groups", "PC 8 ms · delay ~46 ms · sound on · 60 ms\n"
                + "net 24 ms · 12 Mb/s · not sent 0 · lost 0 · wait 10 ms\n"
                + "car 30 fps · dec. 10 ms · skip 1 · 896×1024", CarStatistics.car(all, n, "896×1024"));
        String[] first = {"PC", "net", "car"};
        for (int i = 1; i < 1000; i = i * 3 + 1) {          // the numbers grow, and no group changes its line
            String[] lines = CarStatistics.car(all, new LinkNumbers(30, i * 100, i, i, i, i, i, i, Text.read("shown=30\ncame=30\nskipped="
                    + i + "\ndecoder=" + i + "\nrtt=" + i + "\nsound=on\nsound_wait=" + i + "\nsound_gaps=" + i)), "748×856").split("\n");
            same("three lines with " + i, 3, lines.length);
            for (int l = 0; l < 3; l++) {
                same("line " + l + " with " + i, true, lines[l].startsWith(first[l]));
            }
            same("sound and delay with " + i, true, lines[0].contains("sound") && lines[0].contains("delay"));
        }
        LinkNumbers big = new LinkNumbers(999999, 999999999, 999999999, 999999, 999999, 999999, 999999, 999999,
                Text.read("shown=999999\nskipped=999999\ndecoder=999999\nrtt=999999\nsound=hushed\nsound_wait=999999\nsound_gaps=999999"));
        for (LinkNumbers numbers : new LinkNumbers[] {n, big}) {
            String car = CarStatistics.car(all, numbers, "1280×720");
            same("at most three lines", true, car.split("\n").length <= 3);
            same("at most 200 bytes", true, car.getBytes(StandardCharsets.UTF_8).length <= CarStatistics.BYTES);
            for (String line : car.split("\n")) {
                same("at most 60 characters: " + line, true, line.length() <= CarStatistics.LINE);
            }
        }
        same("delay", 12L + 8 + 26, CarStatistics.delayMs(n));
        same("no delay without the parts", -1L, CarStatistics.delayMs(empty));

        same("no delay while the computer's time is unknown", -1L,
                CarStatistics.delayMs(new LinkNumbers(30, 1, 0, 3, -1, 24, 0, 0, report)));
        same("no delay while the phone's part is unknown", -1L,
                CarStatistics.delayMs(new LinkNumbers(30, 1, 0, 3, 8, 24, 0, -1, report)));
        same("the phone's part counts", 46L + 20,
                CarStatistics.delayMs(new LinkNumbers(31, 12000, 0, 10, 8, 24, 0, 20, report)));

        CarStatistics.Words w = new CarStatistics.Words();
        w.lost = "X%1$d";
        w.computer = "C %1$s";
        w.link = "L %1$s %2$d %3$s %4$d %5$d%6$s";
        w.car = "A %1$s %2$s %3$s %4$s %5$s %6$s";
        w.sound = "S %1$s %2$s %3$s";
        w.delay = "D %1$d";
        w.soundStates = new String[] {"idle", "asks", "on", "refused", "taken", "muted"};
        same("the long text", "C 8\nL 24 31 12 10 0 · X0\nA 30 31 1 10 12 896×1024\nS on 60 0\nD 46",
                CarStatistics.text(w, all, n, "896×1024"));
        same("unknown values", "L — 29 4.5 3 2\nA — — — — — —\nS — — —", CarStatistics.text(w, all, empty, ""));
        same("only the chosen groups", "C 8\nD 46", CarStatistics.text(w, Arrays.asList("delay", "game"), n, ""));

        System.out.println((checks - failed) + " of " + checks + " checks passed");
        System.exit(failed == 0 ? 0 : 1);
    }
}
