// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.content.Context;
import android.os.SystemClock;

import com.limelight.R;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The host side of the protocol (docs/PROTOCOL.md): TCP server and UDP echo. The controller,
 * the keyboard and the text stay in the streaming app itself. A car with the bit "display" also gets the sound, the
 * settings and the state, and sends what it can do, how it does and touches. The thread that reads never waits for
 * the thread that writes.
 */
final class CarServer {
    static final int PORT = 47800;
    private static final int WANTS_PICTURE = 1;
    private static final int WANTS_EXACT = 32;
    private static final int WANTS_DISPLAY = 64;
    /** Picture, sound and display. */
    private static final int DISPLAY_CAR = WANTS_PICTURE | 4 | WANTS_DISPLAY;
    private static final int MAX_PAYLOAD = 2097152;
    private static final int MAX_BLAST = 33554432;
    /** A key picture is asked at most this often (docs/PROTOCOL.md). */
    static final long KEY_MS = 500;
    /**
     * A key picture of 100 to 250 kB needs up to 100 ms on the link. The pictures behind it wait for this time and
     * are no sign of a full link: so many more may wait then. The same holds for a hole of the link that is shorter than
     * HOLE_MS (holes of 170 ms were measured in a car): a drop costs a key picture and is seen.
     */
    private static final long KEY_DRAIN_MS = 300;
    private static final long HOLE_MS = 200;
    private static final int MORE = 10;

    interface Host {
        void startVideo(int fps, int width, int height);
        /** The size of the picture for this place; exact: the car takes a picture as large as the place. */
        int[] picture(int placeWidth, int placeHeight, boolean exact);
        /** An accepted car; display: it has the bit "display". Before sized() and before the first READY is sent. */
        void attached(String hash, boolean display);
        /** The messages of a car that is a display. They come on the thread that reads: do not block. */
        void caps(String text);
        void touch(int finger, int phase, int x, int y);
        void cannot(int width, int height, String reason);
        /** The accepted car gets a picture of this size. */
        void sized(int width, int height, int fps);
        void stopVideo();
        void keyFrame();
        void asking(String name);
        /** The setting "New car": true if a car with an unknown token on this address is accepted unasked. */
        boolean acceptsNew(java.net.InetAddress local);
        /** True if this address of the phone belongs to mobile data: no connection is taken there. */
        boolean overMobile(java.net.InetAddress local);
        /** The accepted car is gone. */
        void carGone();
    }

    private final Context context;
    private final Host host;
    private ServerSocket tcp;
    private DatagramSocket udp;
    private Connection current;
    /** {width, height, first column, columns, first row, rows} of the picture. */
    private int[] shape = {896, 1024, 0, 896, 0, 1024};
    /** For a car that is a display: the size of the running stream, 0 while there is none. */
    private int streamWidth;
    private int streamHeight;
    private int streamFps = 60;
    /** Pictures that may wait for the socket: 3 of the computer's own, 2 of the encoder. */
    private int framesMost = 2;
    private byte[] settings = new byte[0];
    private String plain = "";
    /** The switches of the delay measurement: lines of SETTINGS after the usual ones. */
    private String probe = "";
    /** While the car is to take FRAME and AUDIO over UDP: the number that it must say, else -1. */
    private long udpKey = -1;
    /** Where those datagrams go; null until the car has said the number. */
    private java.net.SocketAddress udpTo;
    private int udpNumber;
    /** The car is in film mode and plays by the times: then both are put on the clock of the phone. */
    private boolean film;
    /** What is added to the time of a picture and of a sound; null: not yet set. */
    private Long pictureShift;
    private Long soundShift;
    private byte[] state = {0};
    private byte[] overlay = new byte[0];
    private Map<String, String> report = Collections.emptyMap();
    private final AtomicInteger open = new AtomicInteger();
    private volatile boolean closed;
    // Totals since the start; read by the service each second. Guarded by the lock.
    long pictures;
    long pictureBytes;
    long dropped;
    long queuedSum;
    long queuedMax;
    long acks;
    long ackSum;
    long ackMax;
    long keysAsked;
    long keysWanted;
    /** A key picture is needed and not yet asked for; it waits for its time, it is not forgotten. */
    private boolean keyNeeded;
    private long keyAskedAt = -KEY_MS;
    /** Sound of connections that are gone. */
    private long soundDropped;

    CarServer(Context context, Host host) {
        this.context = context;
        this.host = host;
    }

    void start() throws IOException {
        tcp = new ServerSocket();
        tcp.setReuseAddress(true);
        try {
            tcp.bind(new InetSocketAddress(PORT));
            udp = new DatagramSocket(PORT);
        } catch (IOException e) {
            tcp.close();
            throw e;
        }
        new Thread(this::acceptLoop, "accept").start();
        new Thread(this::echoLoop, "echo").start();
        Journal.say("server listens on port " + PORT);
    }

    synchronized void close() {
        closed = true;
        Journal.say("server ends");
        try {
            tcp.close();
        } catch (IOException ignored) {
        }
        udp.close();
        if (current != null) {
            current.close();
        }
    }

    private void acceptLoop() {
        while (!closed) {
            try {
                Socket socket = tcp.accept();
                if (open.get() >= 4 || host.overMobile(socket.getLocalAddress())) {
                    socket.close();
                    continue;
                }
                open.incrementAndGet();
                new Thread(new Connection(socket)::read, "car-read").start();
            } catch (IOException e) {
                SystemClock.sleep(200);
            }
        }
    }

    private void echoLoop() {
        byte[] buffer = new byte[2048];
        java.net.InetAddress from = null;
        boolean overMobile = false;
        long second = 0;
        int count = 0;
        while (!closed) {
            try {
                DatagramPacket p = new DatagramPacket(buffer, buffer.length);
                udp.receive(p);
                if (p.getLength() == 8 && buffer[0] == 'I' && buffer[1] == 'H' && buffer[2] == 'U'
                        && buffer[3] == 'P') {
                    udpHello(p);
                    continue;
                }
                if (p.getLength() < 16 || p.getLength() > 1200 || buffer[0] != 'I' || buffer[1] != 'H'
                        || buffer[2] != 'U' || buffer[3] != 'E') {
                    continue;
                }
                long now = SystemClock.elapsedRealtime();
                if (now - second >= 1000) {
                    second = now;
                    count = 0;
                    from = null;        // the routes may have changed
                }
                if (!p.getAddress().equals(from)) {
                    // The socket listens everywhere and does not say where a datagram came in: ask for the way back.
                    try (DatagramSocket back = new DatagramSocket()) {
                        back.connect(p.getSocketAddress());
                        overMobile = host.overMobile(back.getLocalAddress());
                        from = p.getAddress();      // only a route that was looked up counts for the next one
                    }
                }
                if (!overMobile && count < 500) {
                    count++;
                    udp.send(p);
                }
            } catch (IOException e) {
                SystemClock.sleep(50);
            }
        }
    }

    /**
     * The one place that asks for a key picture, at most each KEY_MS. Called where a request is made and, for one that
     * waits, with each picture and by the thread that writes. A picture that is still dropping asks again.
     */
    private void askKeyFrame() {
        Connection c = current;
        if (c == null || !c.streaming) {
            keyNeeded = false;
            return;
        }
        keyNeeded |= c.dropping;
        long now = SystemClock.elapsedRealtime();
        if (keyNeeded && now - keyAskedAt >= KEY_MS) {
            keyNeeded = false;
            keyAskedAt = now;
            keysAsked++;
            host.keyFrame();
        }
    }

    /** Ms of sound that was not sent to the car since the start, at 48 kHz. */
    synchronized long soundDroppedMs() {
        return (soundDropped + (current == null ? 0 : current.queue.audioDropped)) / 48;
    }

    /** METRICS to a car that is a display; false if there is none. */
    synchronized boolean metrics(String text) {
        Connection c = display();
        if (c == null) {
            return false;
        }
        c.send(44, text.getBytes(StandardCharsets.UTF_8));
        return true;
    }

    /** The phone's end of the connection to the car, or null. */
    synchronized java.net.InetAddress localAddress() {
        return current != null && current.accepted ? current.socket.getLocalAddress() : null;
    }

    synchronized boolean connected() {
        return current != null && current.accepted;
    }

    /** {pictures, bytes, dropped, queued ms sum, ACKs, ACK ms sum, key pictures asked, by the car}. */
    synchronized long[] totals() {
        return new long[] {pictures, pictureBytes, dropped, queuedSum, acks, ackSum, keysAsked, keysWanted};
    }

    /** {longest wait in the send queue, oldest ACK} in ms since the last call. */
    synchronized long[] takeMaxima() {
        long[] m = {queuedMax, ackMax};
        queuedMax = ackMax = 0;
        return m;
    }

    /**
     * The question "Allow the car?" belongs to a token, not to a connection: a car that waits closes the connection
     * and comes again about once a minute. The question stays this long after the car has gone.
     */
    long askKeptMs = 60000;
    /** The longest time of one question, whether its car is there or not. */
    long askMaxMs = 120000;
    /** The longest time that a car which nobody has answered holds the single place. It comes again by itself. */
    long holdMs = 20000;
    private long askEnd;
    private String askHash;
    private String askName;
    /** When the question ends before askEnd; 0 while its car is connected. */
    private long askUntil;
    /** The token that the person did not allow, and until when this counts. */
    private String deniedHash;
    private long deniedUntil;

    /** {token hash, name} of the car that the person is asked about, or null. */
    synchronized String[] question() {
        long now = SystemClock.elapsedRealtime();
        if (askHash != null && (now >= askEnd || (askUntil != 0 && now >= askUntil))) {
            Journal.say("no answer: the question ends");
            endQuestion();
        }
        return askHash == null ? null : new String[] {askHash, askName};
    }

    /** The name of the car that the person is asked about, or null. */
    synchronized String pending() {
        String[] q = question();
        return q == null ? null : q[1];
    }

    private void endQuestion() {
        askHash = askName = null;
        askUntil = 0;
        host.asking(null);
    }

    /** The answer about the token of the question; it counts also if the car is not connected at this moment. */
    synchronized void decide(String hash, boolean allow) {
        String[] q = question();
        if (q == null || !q[0].equals(hash)) {
            return;
        }
        String name = q[1];
        endQuestion();
        Journal.say("the person " + (allow ? "allowed" : "denied") + " the car");
        Connection c = current;
        boolean waits = c != null && !c.accepted && c.hash.equals(hash);
        if (allow) {
            Cars.prefs(context).edit().putString(hash, name).apply();
            if (waits) {
                c.accept();
            }
        } else {
            deniedHash = hash;
            deniedUntil = SystemClock.elapsedRealtime() + askKeptMs;
            if (waits) {
                c.refuse("the person did not allow this car");
            }
        }
    }

    synchronized void forget(String hash) {
        Cars.prefs(context).edit().remove(hash).apply();
        if (current != null && current.hash.equals(hash)) {
            current.close();
        }
    }

    synchronized void videoFailed() {
        if (current != null && current.streaming) {
            current.refuse("the phone cannot encode video");
        }
    }

    /** The accepted car that is a display, or null. */
    private Connection display() {
        Connection c = current;
        return c != null && c.accepted && c.display() ? c : null;
    }

    /**
     * The stream of the computer begins with this size, or ends (width 0). A car that is a display gets READY now,
     * or when it connects.
     */
    synchronized void stream(int width, int height, int fps, int most) {
        if (width == streamWidth && height == streamHeight && (width == 0 || fps == streamFps)) {
            return;
        }
        streamWidth = width;
        streamHeight = height;
        pictureShift = soundShift = null;
        streamFps = width == 0 ? streamFps : fps;
        framesMost = width == 0 ? 2 : most;
        Connection c = display();
        if (c != null) {
            c.stopMedia();
            c.queue.clearMedia();
            c.takeShape();
            c.send(16, c.ready());
        }
    }

    /** The message SETTINGS; sent after accept and at each change. */
    synchronized void settings(String text) {
        plain = text;
        boolean on = Text.number(Text.read(text).get("film_buffer"), 0) > 0;
        if (on != film) {
            film = on;
            pictureShift = soundShift = null;
        }
        byte[] next = (plain + probe).getBytes(StandardCharsets.UTF_8);
        if (!Arrays.equals(settings, next)) {
            settings = next;
            sendToDisplay(40, next);
        }
    }

    /** The switches for the car (docs/PROTOCOL.md, "Delay measurement"); null or empty: none. */
    synchronized void probe(String lines) {
        probe = lines == null ? "" : lines;
        Map<String, String> v = Text.read(probe);
        long key = -1;
        if ("udp".equals(v.get("probe_link"))) {
            try {
                key = Long.parseLong(v.getOrDefault("probe_udp_key", ""));
            } catch (NumberFormatException ignored) {
            }
        }
        if (key != udpKey) {
            udpKey = key;
            udpTo = null;
            udpNumber = 0;
        }
        settings(plain);
    }

    /** The car has opened the UDP way. */
    synchronized boolean udpReady() {
        return udpTo != null;
    }

    /** "IHUP" and the number, from the address of the car: from now on the pictures and the sound go there. */
    private synchronized void udpHello(DatagramPacket p) {
        byte[] d = p.getData();
        if (udpKey >= 0 && current != null && current.accepted && p.getAddress().equals(current.socket.getInetAddress())
                && (ByteBuffer.wrap(d).getInt(4) & 0xffffffffL) == udpKey) {
            if (udpTo == null) {
                Journal.say("the car opened the UDP way");
            }
            udpTo = p.getSocketAddress();
        }
    }

    /** The message in parts of at most 1200 bytes: u32 key, u32 message number, u16 part, u16 parts. */
    private void udpSend(byte[] message, java.net.SocketAddress to, long key, int number) {
        int body = 1188;
        int parts = (message.length + body - 1) / body;
        byte[] d = new byte[1200];
        try {
            for (int part = 0; part < parts; part++) {
                int n = Math.min(body, message.length - part * body);
                ByteBuffer.wrap(d).putInt((int) key).putInt(number).putShort((short) part).putShort((short) parts);
                System.arraycopy(message, part * body, d, 12, n);
                udp.send(new DatagramPacket(d, 12 + n, to));
            }
        } catch (IOException e) {
            Journal.error("UDP send", e);      // a lost picture is asked again
        }
    }

    synchronized void state(int code, String text) {
        byte[] t = cut(text);
        byte[] next = new byte[1 + t.length];
        next[0] = (byte) code;
        System.arraycopy(t, 0, next, 1, t.length);
        if (!Arrays.equals(state, next)) {
            state = next;
            sendToDisplay(43, next);
        }
    }

    synchronized void overlay(String line) {
        byte[] next = cut(line);
        if (!Arrays.equals(overlay, next)) {
            overlay = next;
            sendToDisplay(41, next);
        }
    }

    /** At most 200 bytes of UTF-8, cut at a character. */
    private static byte[] cut(String text) {
        byte[] all = text.getBytes(StandardCharsets.UTF_8);
        int n = Math.min(200, all.length);
        while (n > 0 && n < all.length && (all[n] & 0xc0) == 0x80) {
            n--;
        }
        return Arrays.copyOf(all, n);
    }

    private void sendToDisplay(int type, byte[] payload) {
        Connection c = display();
        if (c != null) {
            c.send(type, payload);
        }
    }

    /** The payload of an AUDIO message with this many frames. */
    synchronized void audio(byte[] payload, int samples) {
        Connection c = display();
        if (c != null && streamWidth > 0) {
            if (film) {
                ByteBuffer b = ByteBuffer.wrap(payload);
                soundShift = shift(soundShift, b.getInt(0));
                b.putInt(0, (int) (b.getInt(0) + soundShift));
            }
            c.queue.addAudio(new SendQueue.Out(message(42, 0, payload.length).put(payload).array(), false, false,
                    samples, SystemClock.elapsedRealtime()));
            notifyAll();
        }
    }

    /** The last REPORT of the car that is connected; empty if there is none. */
    synchronized Map<String, String> report() {
        return report;
    }

    /** SPS and PPS; sent once after each START, and again if they change. */
    synchronized void config(byte[] config) {
        if (current != null && current.streaming && !Arrays.equals(current.config, config)) {
            current.config = config;
            current.send(17, config);
        }
    }

    /**
     * The drop rule: at most 2 or 3 pictures wait, and up to MORE more behind a key picture or while
     * the oldest is younger than HOLE_MS; after a drop only a key picture continues. A key picture is never
     * dropped for a full queue: it takes the place of the pictures that wait, which the car does not need any more.
     */
    synchronized void frame(byte[] data, boolean key, int captureMs) {
        Connection c = current;
        if (c == null || !c.streaming || (c.needKey && !key)) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        int number = ++c.number;
        boolean tooLarge = data.length > MAX_PAYLOAD - 8;
        boolean hole = now - c.keyAt < KEY_DRAIN_MS || c.queue.pictureAge(now) < HOLE_MS;
        boolean full = c.queue.waiting >= (hole ? framesMost + MORE : framesMost);
        if (tooLarge || (!key && (full || c.dropping))) {
            dropped++;
            if (!c.dropping) {
                c.dropping = true;
                Journal.say("the send queue is full: dropping until the next key picture");
            }
            askKeyFrame();
            return;
        }
        if (key) {
            if (full) {
                dropped += c.queue.clearPictures();
            }
            c.keyAt = now;
            keyNeeded = false;
        }
        c.dropping = c.needKey = false;
        if (film) {
            pictureShift = shift(pictureShift, captureMs);
            captureMs += pictureShift;
        }
        ByteBuffer b = message(18, key ? 1 : 0, 8 + data.length);
        b.putInt(number).putInt(captureMs).put(data);
        c.queue.add(new SendQueue.Out(b.array(), true, false, 0, now));
        askKeyFrame();          // a request of the car that waits
        notifyAll();
    }

    /**
     * The shift from the clock of a source to the phone's, set at its first message and kept, so that its own even steps
     * stay. Set again if the source starts its clock anew.
     */
    private static long shift(Long now, int time) {
        long fresh = SystemClock.elapsedRealtime() - time;
        return now == null || Math.abs(fresh - now) > 100 ? fresh : now;
    }

    private static ByteBuffer message(int type, int flags, int length) {
        ByteBuffer b = ByteBuffer.allocate(8 + length);
        b.put((byte) type).put((byte) flags).putShort((short) 0).putInt(length);
        return b;
    }

    /** One TCP connection. Mutable fields are guarded by the CarServer lock. */
    private final class Connection {
        private final Socket socket;
        final SendQueue queue = new SendQueue();
        int wants;
        private boolean dead;
        private String why;
        boolean accepted;
        /** While the car waits for the answer: when the phone gives up; 0 if it does not wait. */
        private long waitEnd;
        /** While it waits: when it makes room for another car. */
        private long holdEnd;
        boolean streaming;
        boolean dropping;
        /** No key picture since START: nothing else is sent before it. */
        boolean needKey;
        int number;
        int blast;
        /** From the HELLO. */
        int asked;
        int placeWidth;
        int placeHeight;
        /** When the last key picture went into the queue. */
        long keyAt = -KEY_DRAIN_MS;
        byte[] config;
        String name;
        String hash = "";

        Connection(Socket socket) {
            this.socket = socket;
        }

        /** Keeps the first reason for the log. */
        private void end(String reason) {
            synchronized (CarServer.this) {
                if (!dead && why == null) {
                    why = reason;
                }
            }
        }

        int fps() {
            return display() ? streamFps : Sizes.fps(asked);
        }

        boolean display() {
            return (wants & DISPLAY_CAR) == DISPLAY_CAR;
        }

        /** The picture for this car. */
        void takeShape() {
            if (display() && streamWidth > 0) {
                shape = new int[] {streamWidth, streamHeight, 0, streamWidth, 0, streamHeight};
                return;
            }
            int[] size = host.picture(placeWidth, placeHeight, (wants & WANTS_EXACT) != 0);
            shape = new int[] {size[0], size[1], 0, size[0], 0, size[1]};
            Journal.say("picture " + size[0] + "x" + size[1]);
            if (display()) {
                shape = new int[6];         // no stream runs: READY with width 0
            }
            host.sized(size[0], size[1], fps());
        }

        void stopMedia() {
            if (streaming) {
                streaming = false;
                Journal.say("picture stops");
                queue.clearMedia();
                host.stopVideo();
            }
        }

        void read() {
            try {
                Journal.say("connection from " + socket.getInetAddress().getHostAddress());
                socket.setTcpNoDelay(true);
                SendRoom.set(socket);
                DataInputStream in = new DataInputStream(socket.getInputStream());
                if (hello(in)) {
                    readMessages(in);
                    end("the car sent a wrong message");
                } else {
                    end("no correct HELLO, or refused");
                }
            } catch (IOException e) {
                end(e instanceof java.io.EOFException ? "the car closed the connection" : e.toString());
            } finally {
                close();
                open.decrementAndGet();
            }
        }

        private void readFully(InputStream in, byte[] b, long deadline) throws IOException {
            int done = 0;
            while (done < b.length) {
                long left = deadline - SystemClock.elapsedRealtime();
                if (left <= 0) {
                    throw new IOException("HELLO timeout");
                }
                socket.setSoTimeout((int) left);
                int n = in.read(b, done, b.length - done);
                if (n < 0) {
                    throw new IOException("closed");
                }
                done += n;
            }
        }

        private boolean hello(DataInputStream in) throws IOException {
            long deadline = SystemClock.elapsedRealtime() + 5000;
            byte[] header = new byte[8];
            readFully(in, header, deadline);
            int length = ByteBuffer.wrap(header).getInt(4);
            if (header[0] != 1 || length < 28 || length > 92) {
                return false;
            }
            byte[] p = new byte[length];
            readFully(in, p, deadline);
            if (p[0] != 'I' || p[1] != 'H' || p[2] != 'U' || p[3] != 'C') {
                return false;
            }
            if (ByteBuffer.wrap(p).getShort(4) != 1) {
                refuseNow("unknown protocol version");
                return false;
            }
            int max = p[10] & 0xff;
            asked = max;
            placeWidth = ByteBuffer.wrap(p).getShort(6) & 0xffff;
            placeHeight = ByteBuffer.wrap(p).getShort(8) & 0xffff;
            wants = p[11] & 0xff;
            hash = Cars.hash(Arrays.copyOfRange(p, 12, 28));
            name = new String(p, 28, length - 28, StandardCharsets.UTF_8).trim();
            ByteBuffer hello = ByteBuffer.wrap(p);
            Journal.say("HELLO: version " + hello.getShort(4) + ", place " + (hello.getShort(6) & 0xffff) + "x"
                    + (hello.getShort(8) & 0xffff) + ", at most " + max + " fps, wants " + (p[11] & 0xff) + ", name "
                    + name.replaceAll("\\p{Cntrl}", " "));
            if (name.isEmpty()) {
                name = context.getString(R.string.car_name);
            }
            // The controller channel of the car's client: this app has no controller, key or text for it.
            if (wants != 0 && (wants & WANTS_PICTURE) == 0) {
                refuseNow("this app sends only the picture");
                return false;
            }
            synchronized (CarServer.this) {
                // The same car again: its old connection hangs (cable pulled, app started again). The new one takes over
                // at once. A car that only waits for the answer does not keep an allowed one out.
                if (current != null && current.hash.equals(hash)) {
                    current.end("the same car connects again");
                    current.close();
                } else if (current != null && !current.accepted && Cars.prefs(context).contains(hash)) {
                    current.end("an allowed car takes the place");
                    current.close();
                }
                if (!closed && current == null) {
                    current = this;
                    new Thread(this::write, "car-write").start();
                    if (Cars.prefs(context).contains(hash)) {
                        accept();
                    } else if (hash.equals(deniedHash) && SystemClock.elapsedRealtime() < deniedUntil) {
                        refuse("the person did not allow this car");
                    } else if (host.acceptsNew(socket.getLocalAddress())) {
                        Journal.say("unknown car: accepted without a question, as the setting says");
                        if (hash.equals(askHash)) {
                            endQuestion();
                        }
                        Cars.prefs(context).edit().putString(hash, name).apply();    // as after "allow"
                        accept();
                    } else {
                        socket.setSoTimeout(120000);
                        Journal.say("unknown car: WAIT");
                        send(20, "Allow the car on the phone".getBytes(StandardCharsets.UTF_8));
                        boolean asked = hash.equals(question() == null ? null : askHash);
                        if (!asked) {
                            askEnd = SystemClock.elapsedRealtime() + askMaxMs;
                        }
                        waitEnd = askEnd;
                        holdEnd = SystemClock.elapsedRealtime() + holdMs;
                        askHash = hash;
                        askName = name;
                        askUntil = 0;
                        if (!asked) {
                            host.asking(name);
                        }
                    }
                    return true;
                }
            }
            refuseNow("another car is connected");
            return false;
        }

        private void refuseNow(String text) throws IOException {
            byte[] t = text.getBytes(StandardCharsets.UTF_8);
            Journal.say("REFUSED: " + text);
            socket.getOutputStream().write(message(22, 0, t.length).put(t).array());
        }

        private void readMessages(DataInputStream in) throws IOException {
            while (true) {
                int type = in.readUnsignedByte();
                in.readUnsignedByte();
                in.readUnsignedShort();
                int length = in.readInt();
                if (length < 0 || length > MAX_PAYLOAD || (type == 5 && length > 1024)) {
                    return;
                }
                byte[] p = new byte[length];
                in.readFully(p);
                if ((type == 3 && length != 8) || (type == 6 && length != 4)
                        || ((type == 4 || type == 7 || type == 8) && length != 0)
                        || ((type == 32 || type == 33) && length > 1000) || (type == 34 && length != 6)
                        || (type == 35 && (length < 4 || length > 1000)) || (type == 36 && length > 8000)) {
                    return;
                }
                synchronized (CarServer.this) {
                    if (accepted && !handle(type, p)) {
                        return;
                    }
                }
            }
        }

        private boolean handle(int type, byte[] p) {
            if (type == 3) {
                long ackAge = ByteBuffer.wrap(p).getInt(4) & 0xffffffffL;
                acks++;
                ackSum += ackAge;
                ackMax = Math.max(ackMax, ackAge);
            } else if (type == 4) {
                if (streaming) {
                    keysWanted++;
                    keyNeeded = true;
                    askKeyFrame();
                }
            } else if (type == 5) {
                if (queue.size() > 64) {
                    return false;
                }
                send(19, p);
            } else if (type == 6) {
                int n = ByteBuffer.wrap(p).getInt();
                if (n < 0 || n > MAX_BLAST || blast > MAX_BLAST - n) {
                    return false;
                }
                blast += n;
                CarServer.this.notifyAll();
            } else if (type == 7) {
                Journal.say("START from the car");
                // A display without a stream has nothing to send.
                if (!streaming && shape[0] > 0) {
                    streaming = true;
                    dropping = false;
                    needKey = true;
                    config = null;
                    keyNeeded = false;
                    host.startVideo(fps(), shape[0], shape[1]);
                }
            } else if (type == 8) {
                Journal.say("STOP from the car");
                stopMedia();
            } else if (display() && type == 32) {
                host.caps(new String(p, StandardCharsets.UTF_8));
            } else if (display() && type == 33) {
                report = Text.read(new String(p, StandardCharsets.UTF_8));
            } else if (display() && type == 34) {
                ByteBuffer b = ByteBuffer.wrap(p);
                host.touch(b.get() & 0xff, b.get() & 0xff, b.getShort() & 0xffff, b.getShort() & 0xffff);
            } else if (display() && type == 35) {
                ByteBuffer b = ByteBuffer.wrap(p);
                int width = b.getShort() & 0xffff;
                int height = b.getShort() & 0xffff;
                Journal.say("CANNOT " + width + "x" + height);
                stopMedia();
                host.cannot(width, height, new String(p, 4, p.length - 4, StandardCharsets.UTF_8));
            } else if (display() && type == 36) {
                // The log of the car goes to the live log only, never into the file of the phone.
                for (String line : new String(p, StandardCharsets.UTF_8).split("\n")) {
                    if (!line.isEmpty()) {
                        RemoteLog.line("[car] " + line);
                    }
                }
            }
            return true;
        }

        void accept() {
            accepted = true;
            waitEnd = 0;
            report = Collections.emptyMap();
            host.attached(hash, display());
            takeShape();
            Journal.say("car accepted; READY");
            try {
                socket.setSoTimeout(30000);
            } catch (IOException ignored) {
            }
            send(16, ready());
            if (display()) {
                send(40, settings);
                send(43, state);
                if (overlay.length > 0) {
                    send(41, overlay);
                }
            }
        }

        byte[] ready() {
            ByteBuffer b = ByteBuffer.allocate(14).put((byte) 1).put((byte) fps());
            for (int value : shape) {
                b.putShort((short) value);
            }
            return b.array();
        }

        void send(int type, byte[] payload) {
            queue.add(new SendQueue.Out(message(type, 0, payload.length).put(payload).array(), false, false, 0,
                    SystemClock.elapsedRealtime()));
            CarServer.this.notifyAll();
        }

        void refuse(String text) {
            waitEnd = 0;
            Journal.say("REFUSED: " + text);
            byte[] t = text.getBytes(StandardCharsets.UTF_8);
            queue.add(new SendQueue.Out(message(22, 0, t.length).put(t).array(), false, true, 0,
                    SystemClock.elapsedRealtime()));
            CarServer.this.notifyAll();
        }

        private void write() {
            try {
                OutputStream out = socket.getOutputStream();
                while (true) {
                    SendQueue.Out next;
                    java.net.SocketAddress to = null;
                    long key = 0;
                    int number = 0;
                    synchronized (CarServer.this) {
                        while (!dead && queue.isEmpty() && blast == 0) {
                            long left = waitEnd == 0 ? 0 : waitEnd - SystemClock.elapsedRealtime();
                            if (waitEnd != 0 && left <= 0) {
                                question();     // ends the question, which is as old as this wait
                                refuse("no answer on the phone");
                                continue;
                            }
                            if (waitEnd != 0) {
                                long held = holdEnd - SystemClock.elapsedRealtime();
                                if (held <= 0) {
                                    end("no answer yet: it makes room");
                                    close();
                                    continue;
                                }
                                left = Math.min(left, held);
                            }
                            askKeyFrame();
                            if (keyNeeded) {    // no picture may come that brings the request with it
                                long due = Math.max(1, keyAskedAt + KEY_MS - SystemClock.elapsedRealtime());
                                left = left == 0 ? due : Math.min(left, due);
                            }
                            CarServer.this.wait(left);
                        }
                        if (dead) {
                            return;
                        }
                        next = queue.next(SystemClock.elapsedRealtime());
                        if (next == null) {
                            int n = Math.min(blast, 65536);
                            blast -= n;
                            next = new SendQueue.Out(message(21, 0, n).array(), false, false, 0, 0);
                        }
                        if (udpTo != null && (next.data[0] == 18 || next.data[0] == 42)) {
                            to = udpTo;
                            key = udpKey;
                            number = ++udpNumber;
                        }
                    }
                    if (to != null) {
                        udpSend(next.data, to, key, number);
                    } else {
                        out.write(next.data);
                    }
                    if (next.last) {
                        break;
                    }
                    if (next.frame) {
                        synchronized (CarServer.this) {
                            queue.written(next);
                            pictures++;
                            pictureBytes += next.data.length;
                            long queuedMs = SystemClock.elapsedRealtime() - next.queued;
                            queuedSum += queuedMs;
                            queuedMax = Math.max(queuedMax, queuedMs);
                            askKeyFrame();
                        }
                    }
                }
            } catch (IOException | InterruptedException e) {
                end("send: " + e);
            }
            close();
        }

        void close() {
            synchronized (CarServer.this) {
                if (dead) {
                    return;
                }
                dead = true;
                soundDropped += queue.audioDropped;
                queue.audioDropped = 0;
                Journal.say("connection ends: " + (why != null ? why : "closed by the phone"));
                if (current == this) {
                    if (!accepted && hash.equals(askHash)) {
                        askUntil = SystemClock.elapsedRealtime() + askKeptMs;
                    }
                    stopMedia();
                    report = Collections.emptyMap();
                    if (accepted) {
                        host.carGone();
                    }
                    current = null;
                }
                CarServer.this.notifyAll();
            }
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }
}
