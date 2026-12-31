// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.content.Context;
import android.os.SystemClock;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Key pictures on a link that stalls or is slow. Run by Tests. */
final class LinkTests {
    private static void same(String what, Object want, Object got) {
        Tests.same(what, want, got);
    }

    /** As an encoder or the computer: a key picture when one is asked, else a small one. */
    private static final class Source implements AutoCloseable {
        private final Tests.App app = new Tests.App();
        final CarServer server = new CarServer(new Context(), app);
        final Tests.Car car;
        private int asked;

        Source() throws Exception {
            server.start();
            car = new Tests.Car(1 | 4 | 64, "IHUTEST-00000001", 16384);
            if (car.next() == 20) {
                server.decide(server.question()[0], true);
                car.next();
            }
            car.next();
            car.next();
            server.stream(896, 1024, 60, 3);
            car.next();
            car.send(7, new byte[0]);
            app.await("start 896x1024@60");
        }

        /** How often the server asked for a key picture. */
        int asked() {
            synchronized (app) {
                int n = 0;
                for (int i = app.log.indexOf("key;"); i >= 0; i = app.log.indexOf("key;", i + 1)) {
                    n++;
                }
                return n;
            }
        }

        /** One picture; its time of capture says when it was made. */
        void picture(int keyBytes, int bytes) {
            int now = asked();
            boolean key = now > asked;
            asked = now;
            server.frame(new byte[key ? keyBytes : bytes], key, (int) SystemClock.elapsedRealtime());
        }

        @Override
        public void close() throws IOException {
            car.close();
            server.close();
        }
    }

    /** Reads pictures until the time is over, over a link of this many bytes a second. */
    private static Thread reader(Source s, long from, long until, long perSecond, long[] got) {
        Thread t = new Thread(() -> {
            SystemClock.sleep(Math.max(0, from - SystemClock.elapsedRealtime()));
            s.car.perSecond = perSecond;
            try {
                while (SystemClock.elapsedRealtime() < until) {
                    if (s.car.next() == 18) {
                        got[0]++;
                        int made = ByteBuffer.wrap(s.car.payload).getInt(4);
                        if (got[1] == 0 && made - (int) from >= 0) {
                            got[1] = SystemClock.elapsedRealtime() - from;
                        }
                    }
                }
            } catch (IOException e) {
                got[2] = 1;
            }
        });
        t.start();
        return t;
    }

    /** The car reads nothing for 2 s: few requests, and the picture is back within a second. */
    private static void stall() throws Exception {
        try (Source s = new Source()) {
            long begin = SystemClock.elapsedRealtime();
            long[] got = new long[3];
            Thread reader = reader(s, begin + 2000, begin + 4200, 3750000, got);
            s.server.frame(new byte[200000], true, (int) begin);
            int early = -1;
            while (SystemClock.elapsedRealtime() < begin + 4000) {
                if (early < 0 && SystemClock.elapsedRealtime() >= begin + 3000) {
                    early = s.asked();
                }
                s.picture(200000, 20000);
                SystemClock.sleep(16);
            }
            reader.join();
            // At most one each 500 ms: the 2 s of the stall and the moment in which the old data leaves.
            same("stall: key pictures asked " + s.asked() + " <= 6", true, s.asked() <= 6);
            same("stall: none once the link is well again", early, s.asked());
            same("stall: asked at all", true, s.asked() >= 1);
            same("stall: a new picture within a second, after " + got[1] + " ms", true, got[1] > 0 && got[1] < 1000);
        }
    }

    /**
     * A link of 20 Mbit/s, pictures of 8 Mbit/s and a key picture of 250 kB every second: the pictures behind the
     * key picture wait, and nothing is dropped for that.
     */
    private static void bigKey() throws Exception {
        try (Source s = new Source()) {
            long begin = SystemClock.elapsedRealtime();
            long[] got = new long[3];
            Thread reader = reader(s, begin, begin + 3000, 2500000, got);
            for (int i = 0; SystemClock.elapsedRealtime() < begin + 3000; i++) {
                boolean key = i % 60 == 0;
                s.server.frame(new byte[key ? 250000 : 16000], key, (int) SystemClock.elapsedRealtime());
                SystemClock.sleep(16);
            }
            reader.join();
            same("big key pictures: none asked", 0, s.asked());
            same("big key pictures: none dropped", 0L, s.server.totals()[2]);
        }
    }

    private static CarMetrics.Sample sample(long pictures, long bytes, long lost, long queueMost) {
        CarMetrics.Sample s = new CarMetrics.Sample();
        s.pictures = pictures;
        s.bytes = bytes;
        s.queuedMs = pictures * 4;
        s.lost = lost;
        s.queueMost = queueMost;
        s.rtt = 12;
        s.battery = 80;
        return s;
    }

    private static void metrics() {
        final java.util.List<String> car = new java.util.ArrayList<>();
        final java.util.List<String> journal = new java.util.ArrayList<>();
        final boolean[] on = {true};
        final boolean[] there = {false};
        CarMetrics m = new CarMetrics(new CarMetrics.Out() {
            public boolean on() {
                return on[0];
            }

            public void journal(String line) {
                journal.add(line);
            }

            public boolean car(String text) {
                if (there[0]) {
                    car.add(text);
                }
                return there[0];
            }
        });
        m.tick(0, sample(0, 0, 0, 0));
        same("nothing without a stream", 0, journal.size());
        m.begin(1000, sample(100, 1000, 0, -1), 896, 1024, 60, true, "h264", 20000, 6, "0.8.0", "mobile", "usb");
        same("no car yet", 0, car.size());
        there[0] = true;
        m.tick(2000, sample(160, 100000, 1, 30));
        m.tick(3000, sample(220, 200000, 1, 5));
        same("start once, when a car is there", "[event=start\nsize=896x1024\nfps=60\npath=direct\ncodec=h264"
                + "\nkbps=20000\nchannels=6\napp=0.8.0\nnet=mobile\nlink=usb]", car.toString());
        same("the journal has the same", "metrics " + car.get(0).replace('\n', ' '), journal.get(0));
        car.clear();
        m.tick(11000, sample(700, 1251000, 3, 7));
        same("run over 10 s; what nobody knows is left out", "[event=run\npictures=600\nkbps=1000\nlost=3\ndropped=0"
                + "\nqueue=4\nqueue_most=30\nrtt=12\nsound_dropped=0\nkeys=0\nbattery=80]", car.toString());
        same("the journal has the same line", "metrics " + car.get(0).replace('\n', ' '), journal.get(1));
        car.clear();
        m.end(13500, -102, "network");
        m.end(14000, 0, "person");
        same("end once", "[event=end\nseconds=12\ncode=-102\nby=network]", car.toString());
        on[0] = false;
        car.clear();
        journal.clear();
        m.begin(0, sample(0, 0, 0, 0), 896, 1024, 60, false, "Gaming PC!", 0, 0, null, "wifi", "wifi");
        m.tick(20000, sample(1, 1, 0, 0));
        m.end(21000, 0, "person");
        same("off with the setting", 0, car.size() + journal.size());
        same("the phone's own hotspot", "hotspot", CarMetrics.way("swlan0", false, false));
        same("a network that the phone joined", "other", CarMetrics.way("wlan0", false, true));
        same("USB", "usb", CarMetrics.way("rndis0", false, false));
        same("mobile data by its network", "mobile", CarMetrics.way("tun0", true, true));
        same("mobile data by its name", "mobile", CarMetrics.way("rmnet_data0", false, false));
        same("anything else", "other", CarMetrics.way("lo", false, false));
        same("links", "usb usb usb wifi wifi wifi other other", String.join(" ", CarMetrics.link("usb0"),
                CarMetrics.link("rndis0"), CarMetrics.link("ncm0"), CarMetrics.link("wlan0"),
                CarMetrics.link("swlan0"), CarMetrics.link("ap0"), CarMetrics.link("lo"), CarMetrics.link(null)));
    }

    static void all() throws Exception {
        metrics();
        stall();
        SystemClock.sleep(200);
        bigKey();
        SystemClock.sleep(200);
    }
}
