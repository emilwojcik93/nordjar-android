// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.content.Context;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** JVM tests of the sizes, the numbers and the server with a pretend car. Run tests/run.sh. */
public final class Tests {
    private static int checks;
    private static int failed;

    static void same(String what, Object want, Object got) {
        checks++;
        if (!want.equals(got)) {
            failed++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    private static String size(int[] s) {
        return s[0] + "x" + s[1];
    }

    private static void sizes() {
        same("the place of the car without exact", "896x1024", size(Sizes.display(748, 856, false)));
        same("exact", "748x856", size(Sizes.display(748, 856, true)));
        same("exact, odd numbers", "748x856", size(Sizes.display(749, 857, true)));
        same("lower place: no other shape", "896x1024", size(Sizes.display(748, 800, false)));
        same("wide place: no landscape size", "896x1024", size(Sizes.display(748, 420, false)));
        same("wide exact place: no landscape size", "896x1024", size(Sizes.display(748, 420, true)));
        same("no place", "896x1024", size(Sizes.display(0, 0, true)));
        same("too large for exact", "896x1024", size(Sizes.display(2000, 2285, true)));
        same("the shape of the place", true, Sizes.game(748, 856) && Sizes.game(448, 512) && !Sizes.game(896, 960)
                && !Sizes.game(1280, 720));
        for (int[] s : Sizes.GAME) {
            same("a size for games: " + s[0] + "x" + s[1], true, Sizes.game(s[0], s[1]));
        }
        same("fps of a car that asks nothing", 30, Sizes.fps(0));
        same("fps at most", 60, Sizes.fps(120));
        same("chosen 60, car 30", 30, Sizes.streamFps(60, 30));
        same("chosen 30, car 60", 30, Sizes.streamFps(30, 60));
        same("level of 896x1024 at 60", 32, Sizes.level(896, 1024, 60, 8000000));
        same("level of 748x856 at 30", 31, Sizes.level(748, 856, 30, 8000000));
    }

    private static void numbers() {
        Numbers n = new Numbers(new long[] {10, 1000, 1, 100, 10, 200}, new long[] {70, 1001000, 3, 220, 70, 2000},
                new long[] {10, 100000}, new long[] {70, 700000}, 1000);
        same("pictures", 60L, n.pictures);
        same("kbit/s", 8000L, n.kbps);
        same("dropped", 2L, n.dropped);
        same("queue", 2L, n.queueMs);
        same("ack", 30L, n.ackMs);
        same("encoder", 10L, n.encodeMs);
        Numbers none = new Numbers(new long[8], new long[8], new long[2], new long[2], 1000);
        same("nothing measured", "-", Numbers.or(none.encodeMs));
    }

    /** What the server asked the app to do. */
    static final class App implements CarServer.Host {
        final StringBuilder log = new StringBuilder();
        /** The setting "Nowe auto" and the way that the car comes. */
        volatile String newCar = "ask";
        volatile String way = "wifi";

        public boolean acceptsNew(java.net.InetAddress local) {
            return CarMetrics.acceptsNew(newCar, way);
        }

        public boolean overMobile(java.net.InetAddress local) {
            return way.equals("mobile");
        }

        synchronized void note(String what) {
            log.append(what).append(';');
            notifyAll();
        }

        synchronized void await(String what) throws InterruptedException {
            for (int i = 0; i < 30 && log.indexOf(what) < 0; i++) {
                wait(100);
            }
            same(what, true, log.indexOf(what) >= 0);
        }

        public void startVideo(int fps, int width, int height) {
            note("start " + width + "x" + height + "@" + fps);
        }

        public int[] picture(int placeWidth, int placeHeight, boolean exact) {
            return Sizes.display(placeWidth, placeHeight, exact);
        }

        public void attached(String hash, boolean display) {
            note("attached " + display);
        }

        public void caps(String text) {
            note("caps " + text.trim());
        }

        public void touch(int finger, int phase, int x, int y) {
            note("touch " + finger + " " + phase + " " + x + " " + y);
        }

        public void cannot(int width, int height, String reason) {
            note("cannot " + width + "x" + height + " " + reason);
        }

        public void sized(int width, int height, int fps) {
            note("sized " + width + "x" + height + "@" + fps);
        }

        public void stopVideo() {
            note("stop");
        }

        public void keyFrame() {
            note("key");
        }

        public void asking(String name) {
            note("asking " + name);
        }

        public void carGone() {
            note("gone");
        }
    }

    static final class Car implements AutoCloseable {
        final Socket socket = new Socket();
        private final DataInputStream in;
        byte[] payload;

        Car(int wants) throws IOException {
            this(wants, "IHUTEST-00000001");
        }

        Car(int wants, String token) throws IOException {
            this(wants, token, 0);
        }

        /** receive: the size of the receive buffer, so that a car that does not read is felt soon; 0: as it is. */
        Car(int wants, String token, int receive) throws IOException {
            if (receive > 0) {
                socket.setReceiveBufferSize(receive);
            }
            socket.connect(new java.net.InetSocketAddress("127.0.0.1", CarServer.PORT));
            socket.setSoTimeout(3000);
            in = new DataInputStream(slow(socket.getInputStream()));
            byte[] name = "Test IHU".getBytes(StandardCharsets.UTF_8);
            send(1, ByteBuffer.allocate(28 + name.length).put("IHUC".getBytes(StandardCharsets.US_ASCII))
                    .putShort((short) 1).putShort((short) 748).putShort((short) 856).put((byte) 60).put((byte) wants)
                    .put(token.getBytes(StandardCharsets.US_ASCII)).put(name).array());
        }

        /** A link of this many bytes a second from now on; 0: as fast as it goes. */
        volatile long perSecond;
        private long due;

        private java.io.InputStream slow(java.io.InputStream in) {
            return new java.io.FilterInputStream(in) {
                @Override
                public int read(byte[] b, int from, int length) throws IOException {
                    long rate = perSecond;
                    if (rate == 0) {
                        return super.read(b, from, length);
                    }
                    long now = System.nanoTime();
                    if (due > now) {
                        java.util.concurrent.locks.LockSupport.parkNanos(due - now);
                    }
                    int n = super.read(b, from, Math.min(length, 4096));
                    due = Math.max(due, now) + Math.max(0, n) * 1000000000L / rate;
                    return n;
                }
            };
        }

        /** "closed" if the phone ends the connection. */
        String end() {
            try {
                return "message " + next();
            } catch (java.net.SocketTimeoutException e) {
                return "open";
            } catch (IOException e) {
                return "closed";
            }
        }

        void send(int type, byte[] p) throws IOException {
            socket.getOutputStream().write(ByteBuffer.allocate(8 + p.length).put((byte) type).put((byte) 0)
                    .putShort((short) 0).putInt(p.length).put(p).array());
        }

        int next() throws IOException {
            int type = in.readUnsignedByte();
            in.readUnsignedByte();
            in.readUnsignedShort();
            payload = new byte[in.readInt()];
            in.readFully(payload);
            return type;
        }

        String ready() {
            ByteBuffer b = ByteBuffer.wrap(payload);
            return b.get(1) + " " + b.getShort(2) + "x" + b.getShort(4) + " " + b.getShort(8) + "x" + b.getShort(12);
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }

    private static void server() throws Exception {
        App app = new App();
        CarServer server = new CarServer(new Context(), app);
        begin(server);
        try {
            try {
                new CarServer(new Context(), app).start();
                same("a second server", "refused", "started");
            } catch (IOException e) {
                same("a second server", "refused", "refused");
            }
            try (Car car = new Car(1 | 32)) {
                same("unknown car waits", 20, car.next());
                app.await("asking Test IHU");
                server.decide(server.question()[0], true);
                same("ready", 16, car.next());
                same("exact size", "60 748x856 748x856", car.ready());
                app.await("sized 748x856@60");
                car.send(7, new byte[0]);
                app.await("start 748x856@60");
                server.config(new byte[] {0, 0, 0, 1, 7});
                server.frame(new byte[] {0, 0, 0, 1, 5}, true, 1);
                same("config", 17, car.next());
                same("frame", 18, car.next());
                car.send(3, ByteBuffer.allocate(8).putInt(1).putInt(12).array());
                car.send(4, new byte[0]);
                app.await("key");
                car.send(5, new byte[] {9});
                same("pong", 19, car.next());
                same("pictures counted", 1L, server.totals()[0]);
                same("ack age counted", 12L, server.totals()[5]);
                car.send(8, new byte[0]);
                app.await("stop");
            }
            app.await("gone");
            try (Car car = new Car(1)) {
                same("a known car does not wait", 16, car.next());
                same("accepted size", "60 896x1024 896x1024", car.ready());
                try (Car second = new Car(1, "IHUTEST-00000002")) {
                    same("a second car", 22, second.next());
                }
            }
            SystemClockPause.sleep();
            // The controller channel of the car's client asks for no picture: this app has nothing for it.
            try (Car controls = new Car(2 | 8 | 16)) {
                same("a car that wants no picture is refused", 22, controls.next());
                try (Car screen = new Car(1)) {
                    same("and takes no slot", 16, screen.next());
                }
            }
        } finally {
            server.close();
        }
    }

    /** A car that waits closes the connection and comes again; the question and its answer stay. */
    private static void question() throws Exception {
        App app = new App();
        CarServer server = new CarServer(new Context(), app);
        server.askKeptMs = 600;
        begin(server);
        try {
            String hash;
            try (Car car = new Car(1)) {
                same("unknown car waits", 20, car.next());
                app.await("asking Test IHU");
                hash = server.question()[0];
            }
            android.os.SystemClock.sleep(200);
            same("the question stays after the car has gone", "Test IHU", String.valueOf(server.pending()));
            try (Car again = new Car(1)) {
                same("the same car waits again", 20, again.next());
                same("asked only once", "asking Test IHU;", app.log.toString());
                android.os.SystemClock.sleep(900);
                same("the question does not end while its car is there", "Test IHU", String.valueOf(server.pending()));
            }
            android.os.SystemClock.sleep(200);
            server.decide(hash, true);
            same("the question is over", "null", String.valueOf(server.pending()));
            try (Car allowed = new Car(1)) {
                same("the answer counts for the next connection", 16, allowed.next());
            }
        } finally {
            server.close();
        }
    }

    private static void refusal() throws Exception {
        App app = new App();
        CarServer server = new CarServer(new Context(), app);
        server.askKeptMs = 400;
        begin(server);
        try {
            try (Car car = new Car(1)) {
                same("unknown car waits", 20, car.next());
                server.decide("another token", true);
                same("an answer for another token does nothing", "Test IHU", String.valueOf(server.pending()));
            }
            android.os.SystemClock.sleep(700);
            same("the question ends some time after the car has gone", "null", String.valueOf(server.pending()));
            same("and the app is told", true, app.log.toString().endsWith("asking null;"));
            try (Car car = new Car(1)) {
                same("asked anew", 20, car.next());
                server.decide(server.question()[0], false);
                same("refused", 22, car.next());
            }
            android.os.SystemClock.sleep(100);
            try (Car car = new Car(1)) {
                same("the refusal counts for the next connection", 22, car.next());
            }
        } finally {
            server.close();
        }
    }

    /** A car that only waits does not keep an allowed car out. */
    private static void slot() throws Exception {
        App app = new App();
        CarServer server = new CarServer(new Context(), app);
        begin(server);
        try {
            try (Car known = new Car(1)) {
                same("unknown car waits", 20, known.next());
                server.decide(server.question()[0], true);
                same("ready", 16, known.next());
            }
            android.os.SystemClock.sleep(200);
            try (Car stranger = new Car(1, "IHUTEST-00000002")) {
                same("a stranger waits", 20, stranger.next());
                try (Car other = new Car(1, "IHUTEST-00000003")) {
                    same("a second stranger does not take its slot", 22, other.next());
                }
                try (Car known = new Car(1)) {
                    same("an allowed car takes the slot", 16, known.next());
                    same("the stranger is gone", "closed", stranger.end());
                    same("the question about the stranger stays", "Test IHU", String.valueOf(server.pending()));
                    try (Car late = new Car(1, "IHUTEST-00000002")) {
                        same("an allowed car keeps its slot", 22, late.next());
                    }
                }
            }
        } finally {
            server.close();
        }
    }

    /** Starts the server. The port of the server before can take a moment to become free. */
    private static void begin(CarServer server) throws Exception {
        long end = android.os.SystemClock.elapsedRealtime() + 70000;   // a closed connection holds a port for 60 s
        while (true) {
            try {
                server.start();
                return;
            } catch (java.net.BindException e) {
                if (android.os.SystemClock.elapsedRealtime() > end) {
                    throw e;
                }
                android.os.SystemClock.sleep(20);
            }
        }
    }

    /** An unknown car that nobody answers makes room after a while; the question stays. */
    private static void room() throws Exception {
        App app = new App();
        CarServer server = new CarServer(new Context(), app);
        same("an unknown car holds the place this long at most", 20000L, server.holdMs);
        server.holdMs = 500;
        begin(server);
        try {
            try (Car stranger = new Car(1, "IHUTEST-00000002")) {
                same("a stranger waits", 20, stranger.next());
                same("and then loses the place", "closed", stranger.end());
                same("the question stays", "Test IHU", String.valueOf(server.pending()));
                try (Car next = new Car(1, "IHUTEST-00000003")) {
                    same("another car gets the place", 20, next.next());
                }
            }
        } finally {
            server.close();
        }
    }

    /** A question ends at a fixed time, whatever the car that waits sends. */
    private static void deadline() throws Exception {
        App app = new App();
        CarServer server = new CarServer(new Context(), app);
        same("a question lasts at most", 120000L, server.askMaxMs);
        server.askMaxMs = 800;
        begin(server);
        try {
            try (Car car = new Car(1)) {
                same("unknown car waits", 20, car.next());
                long asked = android.os.SystemClock.elapsedRealtime();
                for (int i = 0; i < 4; i++) {
                    android.os.SystemClock.sleep(150);
                    car.send(5, new byte[0]);
                }
                same("refused at the deadline", 22, car.next());
                same("not much later", true, android.os.SystemClock.elapsedRealtime() - asked < 1600);
                same("the question is over", "null", String.valueOf(server.pending()));
                same("and the app is told", true, app.log.toString().endsWith("asking null;"));
            }
            android.os.SystemClock.sleep(200);
            try (Car car = new Car(1)) {
                same("no answer is no refusal: asked anew", 20, car.next());
            }
            // The deadline belongs to the question, not to the connection.
            android.os.SystemClock.sleep(500);
            try (Car again = new Car(1)) {
                same("the same question", 20, again.next());
                long back = android.os.SystemClock.elapsedRealtime();
                same("refused at the first deadline", 22, again.next());
                same("not a new time", true, android.os.SystemClock.elapsedRealtime() - back < 600);
            }
        } finally {
            server.close();
        }
    }

    private static String text(Car car) {
        return new String(car.payload, StandardCharsets.UTF_8);
    }

    /** Even pictures: the car plays by the times, so the picture and the sound need one clock. */
    private static void film() throws Exception {
        App app = new App();
        CarServer server = new CarServer(new Context(), app);
        server.settings("film_buffer=50\n");
        begin(server);
        try (Car car = new Car(1 | 4 | 64)) {
            car.next();
            server.decide(server.question()[0], true);
            while (car.next() != 43) {
                // READY, SETTINGS, STATE
            }
            server.stream(896, 1024, 30, 3);
            car.next();
            car.send(7, new byte[0]);
            app.await("start 896x1024@30");
            server.audio(CarSound.message(0, 2, new short[960], 0, 480), 480);
            server.frame(new byte[10], true, 5000000);      // the computer's clock
            int sound = 0, picture = 0;
            for (int i = 0; i < 2; i++) {
                if (car.next() == 42) {
                    sound = ByteBuffer.wrap(car.payload).getInt(0);
                } else {
                    picture = ByteBuffer.wrap(car.payload).getInt(4);
                }
            }
            same("film mode: one clock, " + (picture - sound) + " ms apart", true, Math.abs(picture - sound) < 100);
            // A gap: 300 ms pass, the sound of them is skipped, the pictures' clock runs on.
            android.os.SystemClock.sleep(300);
            server.audio(CarSound.message(10, 2, new short[960], 0, 480), 480);
            server.frame(new byte[10], false, 5000300);
            for (int i = 0; i < 2; i++) {
                if (car.next() == 42) {
                    sound = ByteBuffer.wrap(car.payload).getInt(0);
                } else {
                    picture = ByteBuffer.wrap(car.payload).getInt(4);
                }
            }
            same("after a gap of sound: " + (picture - sound) + " ms apart", true, Math.abs(picture - sound) < 100);
        } finally {
            server.close();
        }
    }

    /** The UDP echo does not answer a sender that is reached over mobile data. */
    private static void echo() throws Exception {
        App app = new App();
        CarServer server = new CarServer(new Context(), app);
        begin(server);
        try (java.net.DatagramSocket phone = new java.net.DatagramSocket()) {
            phone.setSoTimeout(500);
            byte[] ask = new byte[16];
            System.arraycopy("IHUE".getBytes(StandardCharsets.UTF_8), 0, ask, 0, 4);
            for (String way : new String[] {"mobile", "usb"}) {
                app.way = way;
                phone.send(new java.net.DatagramPacket(ask, ask.length, java.net.InetAddress.getByName("127.0.0.1"),
                        CarServer.PORT));
                boolean answer = true;
                try {
                    phone.receive(new java.net.DatagramPacket(new byte[64], 64));
                } catch (java.net.SocketTimeoutException e) {
                    answer = false;
                }
                same("UDP echo over " + way, way.equals("usb"), answer);
                android.os.SystemClock.sleep(1100);
            }
        } finally {
            server.close();
        }
    }

    /** A car that is a display: the new messages and their order. */
    private static void display() throws Exception {
        App app = new App();
        CarServer server = new CarServer(new Context(), app);
        server.settings("touch=1\n");
        begin(server);
        try {
            try (Car car = new Car(1 | 4 | 64)) {
                same("unknown car waits", 20, car.next());
                server.decide(server.question()[0], true);
                same("READY", 16, car.next());
                same("without a stream the width is 0", "60 0x0 0x0", car.ready());
                same("SETTINGS", 40, car.next());
                same("their text", "touch=1\n", text(car));
                same("STATE", 43, car.next());
                same("no stream", 0, (int) car.payload[0]);
                same("told before the size", true, app.log.indexOf("attached true") < app.log.indexOf("sized"));
                car.send(7, new byte[0]);           // START without a stream does nothing
                car.send(32, "sizes=896x1024\n".getBytes(StandardCharsets.UTF_8));
                app.await("caps sizes=896x1024");
                car.send(33, "shown=31\ncar=parked\n".getBytes(StandardCharsets.UTF_8));
                car.send(34, ByteBuffer.allocate(6).put((byte) 2).put((byte) 1).putShort((short) 65535)
                        .putShort((short) 7).array());
                app.await("touch 2 1 65535 7");
                car.send(36, "one\ntwo é\n".getBytes(StandardCharsets.UTF_8));
                car.send(5, new byte[0]);
                same("after LOG", 19, car.next());
                same("its lines go to the live log", "[[car] one, [car] two é]", RemoteLog.lines.toString());
                same("REPORT kept", "31", server.report().get("shown"));
                same("no start yet", false, app.log.toString().contains("start "));

                server.state(1, "Été");
                same("STATE 1", 43, car.next());
                same("with a text", "\u0001Été", text(car));
                server.stream(748, 856, 60, 3);
                same("READY with the size", 16, car.next());
                same("size", "60 748x856 748x856", car.ready());
                server.audio(CarSound.message(0, 2, new short[960], 0, 480), 480);
                same("sound does not wait for START", 42, car.next());
                same("sound header", 2, (int) car.payload[4]);
                car.send(7, new byte[0]);
                app.await("start 748x856@60");
                server.frame(new byte[] {0, 0, 0, 1, 1}, false, 0);     // before the key picture: not sent
                server.config(new byte[] {0, 0, 0, 1, 7});
                server.config(new byte[] {0, 0, 0, 1, 7});
                server.frame(new byte[] {0, 0, 0, 1, 5}, true, 1);
                server.config(new byte[] {0, 0, 0, 1, 7});
                server.frame(new byte[] {0, 0, 0, 1, 1}, false, 2);
                same("CONFIG once", "17 18 18", car.next() + " " + car.next() + " " + car.next());
                server.overlay("x".repeat(199) + "é");
                same("OVERLAY", 41, car.next());
                same("at most 200 bytes, whole characters", 199, car.payload.length);
                server.settings("touch=1\n");
                server.settings("touch=0\n");
                same("SETTINGS at a change only", 40, car.next());
                same("the new text", "touch=0\n", text(car));

                car.send(35, ByteBuffer.allocate(10).putShort((short) 748).putShort((short) 856)
                        .put("larger".getBytes(StandardCharsets.US_ASCII)).array());
                app.await("cannot 748x856 larger");
                app.await("stop");
                server.frame(new byte[] {0, 0, 0, 1, 5}, true, 3);
                server.stream(896, 1024, 30, 3);
                same("after CANNOT no more pictures; READY with the next size", 16, car.next());
                same("next size", "30 896x1024 896x1024", car.ready());
                server.stream(0, 0, 0, 0);
                same("the stream ends: READY", 16, car.next());
                same("with width 0", "30 0x0 0x0", car.ready());
                server.audio(CarSound.message(0, 2, new short[960], 0, 480), 480);
                server.state(0, "");
                same("no sound after the end", 43, car.next());
                server.stream(896, 1024, 30, 3);
                car.next();
            }
            app.await("gone");
            same("the report is gone with the car", true, server.report().isEmpty());
            android.os.SystemClock.sleep(200);
            try (Car car = new Car(1 | 4 | 64)) {
                same("the car comes back during a stream", 16, car.next());
                same("READY with the size at once", "30 896x1024 896x1024", car.ready());
            }
            android.os.SystemClock.sleep(200);
            try (Car old = new Car(1)) {
                same("an old car", 16, old.next());
                same("gets its size at once, as before", "60 896x1024 896x1024", old.ready());
                server.state(2, "");
                server.overlay("line");
                server.audio(CarSound.message(0, 2, new short[960], 0, 480), 480);
                old.send(5, new byte[0]);
                same("and none of the new messages", 19, old.next());
                old.send(34, new byte[6]);
                old.send(7, new byte[0]);
                app.await("start 896x1024@60");
            }
        } finally {
            server.close();
        }
    }

    /** A car that does not read: the writer waits, the reader and the sender never do. */
    private static void full() throws Exception {
        App app = new App();
        CarServer server = new CarServer(new Context(), app);
        begin(server);
        try (Car car = new Car(1 | 4 | 64)) {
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
            long started = android.os.SystemClock.elapsedRealtime();
            byte[] big = new byte[1 << 20];
            server.frame(big, true, 0);
            for (int i = 0; i < 40; i++) {
                server.frame(big, false, i);
                server.audio(CarSound.message(i, 2, new short[960], 0, 480), 480);
            }
            same("the sender does not wait for a full link", true,
                    android.os.SystemClock.elapsedRealtime() - started < 1000);
            // 1 MiB each: the writer is at the first or second; behind a key picture some more may wait for a moment
            // (13 with it), then all are dropped.
            same("pictures dropped", true, server.totals()[2] >= 27);
            app.await("key");
            car.send(34, ByteBuffer.allocate(6).put((byte) 0).put((byte) 0).putInt(0).array());
            app.await("touch 0 0 0 0");
            int frames = 0;
            int sounds = 0;
            boolean keys = false;
            while (true) {
                int type;
                try {
                    type = car.next();
                } catch (java.net.SocketTimeoutException e) {
                    break;
                }
                frames += type == 18 ? 1 : 0;
                sounds += type == 42 ? 1 : 0;
            }
            same("at most 13 pictures waited", true, frames >= 1 && frames <= 13);
            same("at most 200 ms of sound waited, after what the kernel held", true, sounds >= 1 && sounds <= 40);
            server.frame(new byte[] {1}, false, 0);
            server.frame(new byte[] {2}, true, 0);
            same("after a drop a key picture continues", 18, car.next());
            same("and only it", 2, (int) car.payload[8]);
        } finally {
            server.close();
        }
    }

    /** "Nowe auto": ask, over USB without a question, always without a question. A denied car stays out. */
    private static void newCar() throws Exception {
        App app = new App();
        CarServer server = new CarServer(new Context(), app);
        begin(server);
        try {
            String[][] cases = {{"ask", "usb"}, {"ask", "hotspot"}, {"usb", "hotspot"}, {"usb", "usb"}, {"always", "hotspot"},
                    {"always", "other"}};
            int[] first = {20, 20, 20, 16, 16, 20};
            for (int i = 0; i < cases.length; i++) {
                app.newCar = cases[i][0];
                app.way = cases[i][1];
                String token = "IHUTEST-NEWCAR-" + i;
                try (Car car = new Car(1, token)) {
                    same(cases[i][0] + " over " + cases[i][1], first[i], car.next());
                }
                android.os.SystemClock.sleep(200);
                if (first[i] == 16) {
                    app.newCar = "ask";
                    try (Car car = new Car(1, token)) {
                        same("the token is kept", 16, car.next());
                    }
                    android.os.SystemClock.sleep(200);
                }
            }
            app.newCar = "always";
            app.way = "mobile";
            for (String token : new String[] {"IHUTEST-NEWCAR-3", "IHUTEST-MOBILE-1"}) {
                try (Car car = new Car(1, token)) {
                    same("over mobile data a known and an unknown car are refused at once", "closed", car.end());
                }
            }
            app.way = "other";
            android.os.SystemClock.sleep(200);
            app.newCar = "ask";
            try (Car car = new Car(1, "IHUTEST-DENIED-1")) {
                same("asked", 20, car.next());
                server.decide(server.question()[0], false);
                same("denied", 22, car.next());
            }
            android.os.SystemClock.sleep(200);
            app.newCar = "always";
            try (Car car = new Car(1, "IHUTEST-DENIED-1")) {
                same("a car that was just denied stays denied", 22, car.next());
            }
        } finally {
            server.close();
        }
    }

    /** The same car connects while its old connection hangs: it takes over at once, another car does not. */
    private static void takeover() throws Exception {
        App app = new App();
        app.newCar = "always";
        app.way = "usb";
        CarServer server = new CarServer(new Context(), app);
        begin(server);
        try (Car old = new Car(1 | 4 | 64)) {
            old.next();
            old.next();
            old.next();
            server.stream(896, 1024, 30, 3);
            old.next();
            old.send(7, new byte[0]);
            app.await("start 896x1024@30");
            try (Car other = new Car(1 | 4 | 64, "IHUTEST-OTHER-01")) {
                same("another car", 22, other.next());
            }
            try (Car back = new Car(1 | 4 | 64)) {
                same("the same car: READY, not REFUSED", 16, back.next());
                same("with the running stream", "30 896x1024 896x1024", back.ready());
                same("the old connection is closed", "closed", old.end());
                back.next();
                back.next();
                server.audio(CarSound.message(0, 2, new short[960], 0, 480), 480);
                same("sound goes on", 42, back.next());
                back.send(7, new byte[0]);
                back.send(5, new byte[0]);
                same("answers", 19, back.next());
                server.frame(new byte[] {5}, true, 0);
                same("picture goes on", 18, back.next());
            }
        } finally {
            server.close();
        }
    }

    private static void again() {
        same("early end by the PC", true, Again.again(true, true, 0, 900));
        same("never connected", true, Again.again(true, true, 1, -1));
        same("two tries at most", false, Again.again(true, true, 2, 900));
        same("a late end", false, Again.again(true, true, 0, 5000));
        same("not started by an output change", false, Again.again(true, false, 0, 900));
        same("another ending", false, Again.again(false, true, 0, 900));
    }

    private static final class SystemClockPause {
        static void sleep() {
            android.os.SystemClock.sleep(200);
        }
    }

    /**
     * A pretend phone for tests/car.py: allows the car, streams the file of one access unit 30 times a second with a
     * tone, and takes the next size after CANNOT. args: serve FILE.h264 SECONDS.
     */
    private static void serve(String file, int seconds) throws Exception {
        byte[] stream = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(file));
        App app = new App();
        CarServer server = new CarServer(new Context(), app);
        server.settings("touch=1\nlog=1\n");
        begin(server);
        long end = android.os.SystemClock.elapsedRealtime() + seconds * 1000L;
        long sound = 0;
        boolean begun = false;
        boolean refused = false;
        while (android.os.SystemClock.elapsedRealtime() < end) {
            if (server.question() != null) {
                server.decide(server.question()[0], true);
            }
            if (server.connected() && !begun) {
                begun = true;
                server.state(2, "");
                server.stream(896, 1024, 30, 3);
                server.overlay("line one\nline two");
                server.metrics("event=start\nfps=30");
            }
            if (!refused && app.log.indexOf("cannot") >= 0) {
                refused = true;
                server.stream(1280, 720, 30, 3);
            }
            if (app.log.indexOf("start") >= 0) {
                server.frame(stream, true, 0);
                for (int i = 0; i < 3; i++, sound += 480) {
                    server.audio(CarSound.message(0, 6, CarSound.tone(6, sound, 480), 0, 480), 480);
                }
            }
            android.os.SystemClock.sleep(30);
        }
        System.out.println("phone saw: " + app.log.toString().replaceAll("(key;)+", "key;"));
        server.close();
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 3 && args[0].equals("serve")) {
            serve(args[1], Integer.parseInt(args[2]));
            return;
        }
        sizes();
        numbers();
        server();
        android.os.SystemClock.sleep(200);
        question();
        android.os.SystemClock.sleep(200);
        refusal();
        android.os.SystemClock.sleep(200);
        slot();
        room();
        android.os.SystemClock.sleep(200);
        deadline();
        android.os.SystemClock.sleep(200);
        display();
        android.os.SystemClock.sleep(200);
        echo();
        android.os.SystemClock.sleep(200);
        film();
        android.os.SystemClock.sleep(200);
        full();
        android.os.SystemClock.sleep(200);
        newCar();
        android.os.SystemClock.sleep(200);
        takeover();
        android.os.SystemClock.sleep(200);
        LinkTests.all();
        MediaTests.all();
        DelayTests.all();
        again();
        System.out.println(checks + " checks, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }
}
