// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.content.Context;

import java.io.File;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A whole delay measurement on a PC: the real server and the real run, the pretend car of tests/car.py, and a camera and
 * a microphone made of the numbers that the pretend car plays back. tests/delay.sh runs it.
 */
public final class DelayRunTest {
    /** The delays that the pretend car is told, in ms. */
    private static final int VIDEO = 85;
    private static final int AUDIO = 140;

    public static void main(String[] args) throws Exception {
        Path folder = Files.createTempDirectory("delay");
        File play = folder.resolve("play.txt").toFile();
        List<String> more = new ArrayList<>(List.of("python3", "-u", args[0], "127.0.0.1", "47800", "600",
                folder.toString(), "--play", play.getPath(), "--video-delay", "" + VIDEO, "--audio-delay", "" + AUDIO,
                "--gap-below", "20", "--variants", "1", "--sizes", "896x1024,672x768"));
        boolean probe = !(args.length > 1 && args[1].equals("--no-probe"));
        if (!probe) {
            more.add("--no-probe");
        }

        CountDownLatch over = new CountDownLatch(1);
        CountDownLatch capable = new CountDownLatch(1);
        DelayRun[] run = new DelayRun[1];
        Caps[] caps = new Caps[1];
        CarServer[] server = new CarServer[1];
        server[0] = new CarServer(new Context(), new CarServer.Host() {
            public void startVideo(int fps, int w, int h) {
                run[0].video();
            }

            public int[] picture(int w, int h, boolean exact) {
                return new int[] {896, 1024};
            }

            public void attached(String hash, boolean display) {
            }

            public void caps(String text) {
                caps[0] = Caps.read(text);
                capable.countDown();
            }

            public void touch(int finger, int phase, int x, int y) {
            }

            public void cannot(int w, int h, String reason) {
                run[0].cannot();
            }

            public void sized(int w, int h, int fps) {
            }

            public void stopVideo() {
                run[0].pause();
            }

            public void keyFrame() {
                run[0].key();
            }

            public void asking(String name) {
            }

            public boolean acceptsNew(InetAddress local) {
                return true;
            }

            public boolean overMobile(InetAddress local) {
                return false;
            }

            public void carGone() {
            }
        });
        server[0].start();
        Process car = new ProcessBuilder(more).redirectOutput(folder.resolve("car.log").toFile())
                .redirectErrorStream(true).start();
        List<DelayResult> results = new ArrayList<>();
        String[] why = new String[1];
        try {
            if (!capable.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("no CAPS from the pretend car");
            }
            run[0] = new DelayRun(server[0], new Rig(server[0], play), caps[0], "usb", false, new LinkedHashMap<>(),
                    new DelayRun.Listener() {
                        public void step(int number, int total, int seconds, DelayCase c) {
                        }

                        public void result(DelayResult r) {
                            results.add(r);
                            System.out.println(r.line());
                        }

                        public void end(String reason) {
                            why[0] = reason;
                            over.countDown();
                        }
                    });
            run[0].flashes = 4;
            run[0].start();
            if (!over.await(500, TimeUnit.SECONDS)) {
                throw new AssertionError("the run does not end");
            }
        } finally {
            car.destroy();
            server[0].close();
        }

        int bad = check("ends", "done".equals(why[0]) && !results.isEmpty(), why[0]);
        boolean udp = false;
        boolean gaps = false;
        for (DelayResult r : results) {
            // The pretend car plays with the clock of this computer: a few ms of its own are added.
            bad += check(r.of.id() + " picture", r.video.n >= 3 && Math.abs(r.video.median - VIDEO) < 17 + 10,
                    r.video.text());
            bad += check(r.of.id() + " sound", r.audio.n >= 3 && Math.abs(r.audio.median - AUDIO) < 12,
                    r.audio.text());
            udp |= r.of.udp;
            gaps |= r.gaps > 0;
        }
        String log = Files.readString(folder.resolve("car.log"));
        bad += check("the switches as the car knows them", probe == udp && probe == gaps, udp + " " + gaps);
        bad += check("datagrams came", probe == log.contains("messages by UDP"), "");
        bad += check("SETTINGS end with the switches off", !probe || log.lastIndexOf("probe_link=tcp")
                > log.lastIndexOf("probe_link=udp"), "");
        System.out.println(results.size() + " cases, " + bad + " failed");
        System.out.println(bad > 0 ? "car log: " + folder : "");
        System.exit(bad > 0 ? 1 : 0);
    }

    private static int check(String what, boolean good, Object got) {
        if (!good) {
            System.out.println("FAIL " + what + ": " + got);
        }
        return good ? 0 : 1;
    }

    /** An encoder that only marks white pictures, and a camera and a microphone that read what the car played. */
    private static final class Rig implements DelayRun.Rig {
        private final CarServer server;
        private final File play;
        private final Random random = new Random(3);
        private boolean key;
        private int pictures;

        Rig(CarServer server, File play) {
            this.server = server;
            this.play = play;
        }

        public long now() {
            return System.nanoTime();   // the monotonic clock, as time.monotonic_ns of the pretend car
        }

        public void open(DelayCase c) {
            key = true;
            pictures = 0;
        }

        public long draw(boolean white) {
            byte[] data = new byte[key || pictures % 60 == 0 ? 40000 : 3000];
            System.arraycopy(new byte[] {'F', 'L', 'S', 'H', (byte) (white ? '1' : '0')}, 0, data, 0, 5);
            long in = now();
            server.config(new byte[] {0, 0, 0, 1, 0x67});
            server.frame(data, key || pictures % 60 == 0, (int) (in / 1_000_000));
            key = false;
            pictures++;
            return in;
        }

        public int drain() {
            return pictures;
        }

        public void keyPicture() {
            key = true;
        }

        public void close() {
        }

        private List<String[]> played() {
            try {
                List<String[]> lines = new ArrayList<>();
                for (String line : Files.readAllLines(play.toPath())) {
                    lines.add(line.split(" "));
                }
                return lines;
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }

        public DelayRun.Light light(long from, long to) {
            List<Long> on = new ArrayList<>();
            for (String[] l : played()) {
                if (l[0].equals("V") && l[2].equals("1")) {
                    on.add(Long.parseLong(l[1]));
                }
            }
            return DelayTests.camera(on, from, to, 60, 4_000_000, 20, 200, 2, random);
        }

        public DelayRun.Sound sound(long from, long to) {
            List<Long> at = new ArrayList<>();
            for (String[] l : played()) {
                long t = l[0].equals("A") ? Long.parseLong(l[1]) : 0;
                if (t >= from && t < to) {
                    at.add(t);
                }
            }
            return DelayTests.microphone(at, from, to, 0.2, 40, random);
        }

        public long play(short[] samples) {
            return now();
        }
    }
}
