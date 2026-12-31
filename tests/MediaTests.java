// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import com.limelight.nvstream.jni.MoonBridge;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/** Tests of the picture, the sound, the queue, the plan and the fingers. Run by Tests. */
final class MediaTests {
    private static void same(String what, Object want, Object got) {
        Tests.same(what, want, got);
    }

    static byte[] hex(String text) {
        byte[] b = new byte[text.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(text.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }

    // From libx264 and from VA-API (ffmpeg), with their start codes.
    static final String X264_HIGH = "0000000167640020acb4070040d80880000003008000003c478c1950";
    private static final String X264_BASE = "000000016742c01fd900bc1b7b970110000003001000000303c0f1832480";
    private static final String X264_REFS = "0000000167640033acd9405005bb0110000003001000000780f1831960";
    private static final String X264_HRD =
            "0000000167640020acd9405005bb011000000300100000078644000f424001e84e0d38078c18cb";
    private static final String VAAPI = "0000000167640820ac2cac0e0081b01688000003000800000303c47840209c";

    /**
     * Profile, level, reference frames, {reorder, buffering} of the restriction, or "none": read with the reader
     * of Sps, which the check with ffmpeg in the report confirms.
     */
    private static String read(byte[] nal) {
        Sps.Bits in = new Sps.Bits(Sps.unescape(nal, 5));
        int profile = in.u(8);
        in.u(8);
        int level = in.u(8);
        in.ue();
        if (profile == 100) {
            in.ue();
            in.ue();
            in.ue();
            in.u(2);
        }
        in.ue();
        int order = in.ue();
        if (order == 0) {
            in.ue();
        }
        int references = in.ue();
        in.u(1);
        int width = (in.ue() + 1) * 16;
        int height = (in.ue() + 1) * 16;
        in.u(2);
        if (in.u(1) == 1) {
            in.ue();
            in.ue();
            in.ue();
            in.ue();
        }
        String head = profile + " L" + level + " " + width + "x" + height + " refs " + references;
        if (in.u(1) == 0) {
            return head + " no VUI";
        }
        if (in.u(1) == 1 && in.u(8) == 255) {
            in.u(32);
        }
        if (in.u(1) == 1) {
            in.u(1);
        }
        if (in.u(1) == 1) {
            in.u(4);
            if (in.u(1) == 1) {
                in.u(24);
            }
        }
        if (in.u(1) == 1) {
            in.ue();
            in.ue();
        }
        if (in.u(1) == 1) {
            in.u(32);
            in.u(32);
            in.u(1);
        }
        boolean hrd = false;
        for (int k = 0; k < 2; k++) {
            if (in.u(1) == 1) {
                hrd = true;
                int n = in.ue() + 1;
                in.u(8);
                for (int i = 0; i < n; i++) {
                    in.ue();
                    in.ue();
                    in.u(1);
                }
                in.u(20);
            }
        }
        if (hrd) {
            in.u(1);
        }
        in.u(1);
        if (in.u(1) == 0) {
            return head + " none";
        }
        in.u(1);
        for (int i = 0; i < 4; i++) {
            in.ue();
        }
        return head + " reorder " + in.ue() + " buffer " + in.ue();
    }

    /** An SPS as a hardware encoder writes it: VUI with colours and timing, or no VUI at all; no restriction. */
    private static byte[] made(int profile, int level, int references, int widthBlocks, int heightBlocks, boolean vui) {
        Sps.Writer w = new Sps.Writer();
        w.u(8, profile);
        w.u(8, profile == 66 ? 0xc0 : 0);
        w.u(8, level);
        w.ue(0);
        if (profile == 100) {
            w.ue(1);
            w.ue(0);
            w.ue(0);
            w.u(2, 0);
        }
        w.ue(4);                // frame numbers
        w.ue(2);                // order count type
        w.ue(references);
        w.u(1, 0);
        w.ue(widthBlocks - 1);
        w.ue(heightBlocks - 1);
        w.u(2, 3);              // frames only, direct 8x8
        w.u(1, 0);              // no cropping
        w.u(1, vui ? 1 : 0);
        if (vui) {
            w.u(2, 0);          // shape, overscan
            w.u(1, 1);          // video signal type
            w.u(4, 10);
            w.u(1, 1);
            w.u(24, 0x060606);
            w.u(1, 0);          // chroma position
            w.u(1, 1);          // timing
            w.u(32, 1);
            w.u(32, 120);
            w.u(1, 1);
            w.u(4, 0);          // hrd, hrd, picture structure, restriction
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(hex("0000000167"), 0, 5);
        Sps.escape(w.end(), out);
        return out.toByteArray();
    }

    private static String rewritten(String sps) {
        return read(Sps.rewrite(hex(sps), 60, 8000000));
    }

    static void sps() {
        same("x264 High, zerolatency", "100 L32 896x1024 refs 1 reorder 0 buffer 1", rewritten(X264_HIGH));
        same("x264 High before", "100 L32 896x1024 refs 1 reorder 0 buffer 1", read(hex(X264_HIGH)));
        same("x264 Baseline", "66 L32 752x864 refs 3 reorder 0 buffer 3", rewritten(X264_BASE));
        same("x264 with reordering, level 5.1", "100 L32 1280x720 refs 4 reorder 0 buffer 4", rewritten(X264_REFS));
        same("x264 with HRD", "100 L32 1280x720 refs 4 reorder 0 buffer 4", rewritten(X264_HRD));
        same("VA-API", "100 L32", rewritten(VAAPI).substring(0, 7));
        same("VA-API restriction", true, rewritten(VAAPI).contains("reorder 0"));
        same("NVENC style before", "100 L42 1280x720 refs 1 none", read(made(100, 42, 1, 80, 45, true)));
        same("NVENC style", "100 L32 1280x720 refs 1 reorder 0 buffer 1",
                read(Sps.rewrite(made(100, 42, 1, 80, 45, true), 60, 8000000)));
        same("MediaCodec style before", "66 L31 896x1024 refs 1 no VUI", read(made(66, 31, 1, 56, 64, false)));
        same("MediaCodec style", "66 L32 896x1024 refs 1 reorder 0 buffer 1",
                read(Sps.rewrite(made(66, 31, 1, 56, 64, false), 60, 8000000)));
        same("level for many reference frames", "100 L50 1280x720 refs 16 reorder 0 buffer 16",
                read(Sps.rewrite(made(100, 51, 16, 80, 45, true), 60, 8000000)));
        byte[] once = Sps.rewrite(hex(X264_BASE), 60, 8000000);
        same("a second time changes nothing", true, Arrays.equals(once, Sps.rewrite(once, 60, 8000000)));
        boolean startCodeInside = false;
        for (int i = 4; i + 2 < once.length; i++) {
            startCodeInside |= once[i] == 0 && once[i + 1] == 0 && once[i + 2] < 3;
        }
        same("emulation prevention", false, startCodeInside);
        // Not understood: unchanged.
        for (String unknown : new String[] {"0000000168ce3c80", "000000016764", "00000001670c001f", "1234",
                X264_HIGH + "ff"}) {
            byte[] in = hex(unknown);
            same("unchanged " + unknown, true, Arrays.equals(in, Sps.rewrite(in, 60, 8000000)));
        }
        byte[] pps = hex("0000000168ce3c80");
        byte[] both = Arrays.copyOf(hex(X264_BASE), hex(X264_BASE).length + pps.length);
        System.arraycopy(pps, 0, both, both.length - pps.length, pps.length);
        byte[] config = Sps.config(both, 60, 8000000);
        same("CONFIG keeps the PPS", true,
                Arrays.equals(pps, Arrays.copyOfRange(config, config.length - pps.length, config.length)));
        same("CONFIG has the new SPS", true, Arrays.equals(once, Arrays.copyOf(config, config.length - pps.length)));
    }

    static void picture() {
        final List<String> log = new ArrayList<>();
        final long[] now = {10000};
        CarPicture p = new CarPicture(new CarPicture.Out() {
            public void config(byte[] config) {
                log.add("config " + config.length);
            }

            public void frame(byte[] data, boolean key, int ms) {
                log.add("frame " + data.length + " " + key + " " + ms);
            }
        }, 8000000, () -> now[0]);
        same("H.264 only", -1, p.setup(0x0100, 896, 1024, 60));
        same("setup", 0, p.setup(1, 896, 1024, 60));
        same("one slice, no invalidation", 1 | 1 << 24, p.getCapabilities());
        byte[] sps = hex(X264_HIGH);
        byte[] pps = hex("0000000168ce3c80");
        int config = Sps.rewrite(sps, 60, 8000000).length + pps.length;
        send(p, sps, MoonBridge.BUFFER_TYPE_SPS, true, 0);
        send(p, pps, MoonBridge.BUFFER_TYPE_PPS, true, 0);
        same("key picture", MoonBridge.DR_OK, send(p, new byte[100], 0, true, 5000));
        same("CONFIG then the whole access unit", Arrays.asList("config " + config,
                "frame " + (config + 100) + " true 5"), log);
        log.clear();
        send(p, new byte[50], 0, false, 6000);
        same("a picture as it came", Collections.singletonList("frame 50 false 6"), log);
        p.wantKey();
        same("a key picture is asked for", MoonBridge.DR_NEED_IDR, send(p, new byte[50], 0, false, 0));
        same("not at once again", MoonBridge.DR_OK, send(p, new byte[50], 0, false, 0));
        now[0] += 600;
        same("again after a while", MoonBridge.DR_NEED_IDR, send(p, new byte[50], 0, false, 0));
        now[0] += 600;
        send(p, new byte[100], 0, true, 0);
        same("not after it came", MoonBridge.DR_OK, send(p, new byte[50], 0, false, 0));
        same("pictures counted", 7L, p.pictures);
        same("host time counted", 7L, p.hostCount);
        p.submitDecodeUnit(new byte[5], 5, 0, 8, 0, (char) 0, 0, 0, 0, 0);
        p.submitDecodeUnit(new byte[5], 5, 0, 11, 0, (char) 0, 0, 0, 0, 0);
        same("a gap in the numbers is lost", 2L, p.lost);
    }

    private static int send(CarPicture p, byte[] data, int type, boolean key, long pts) {
        return p.submitDecodeUnit(data, data.length, type, 0, key ? 1 : 0, (char) 40, 0, 0, 0, pts);
    }

    static void sound() {
        final List<byte[]> sent = new ArrayList<>();
        CarSound s = new CarSound((payload, samples) -> sent.add(payload));
        same("7.1", 0, s.setup(new MoonBridge.AudioConfiguration(8, 0x63f), 48000, 240));
        short[] data = new short[8 * 240];
        data[0] = 0x1234;
        data[9] = -2;
        s.playDecodedAudio(data, data.length);
        s.playDecodedAudio(data, data.length);
        byte[] first = sent.get(0);
        same("size", 8 + 8 * 240 * 2, first.length);
        same("header of the second", "[0, 0, 0, 5, 8, 0, 0, -16]", Arrays.toString(Arrays.copyOf(sent.get(1), 8)));
        same("little-endian", "[52, 18]", Arrays.toString(Arrays.copyOfRange(first, 8, 10)));
        same("the order stays", "[-2, -1]", Arrays.toString(Arrays.copyOfRange(first, 8 + 18, 8 + 20)));
        sent.clear();
        s.setup(new MoonBridge.AudioConfiguration(2, 3), 48000, 2000);
        s.playDecodedAudio(new short[4000], 4000);
        same("at most 960 frames in a message", 3, sent.size());
        sent.clear();
        s.setup(new MoonBridge.AudioConfiguration(2, 3), 96000, 480);
        s.playDecodedAudio(new short[960], 960);
        same("96 kHz becomes 48 kHz", 8 + 240 * 4, sent.get(0).length);
        short[] tone = CarSound.tone(6, 0, 480);
        same("the tone starts left", true, loud(tone, 6, 0) && !loud(tone, 6, 1));
        tone = CarSound.tone(6, 48000, 480);
        same("then right", true, loud(tone, 6, 1) && !loud(tone, 6, 0));
        same("then each other channel", true, loud(CarSound.tone(6, 5 * 48000, 480), 6, 5));
        same("and left again", true, loud(CarSound.tone(2, 2 * 48000, 480), 2, 0));
    }

    private static boolean loud(short[] data, int channels, int channel) {
        for (int i = channel; i < data.length; i += channels) {
            if (Math.abs(data[i]) > 1000) {
                return true;
            }
        }
        return false;
    }

    static void queue() {
        SendQueue q = new SendQueue();
        q.add(out(1, false, 0, 0));
        q.add(out(2, true, 0, 0));
        q.addAudio(out(3, false, 480, 0));
        q.add(out(4, false, 0, 0));
        same("pictures that wait", 1, q.waiting);
        same("a message first", 1, q.next(100).data[0] + 0);
        same("sound that waits 100 ms goes before a picture", 3, q.next(100).data[0] + 0);
        SendQueue.Out frame = q.next(100);
        same("then the picture", 2, frame.data[0] + 0);
        same("it waits until it is written", 1, q.waiting);
        q.written(frame);
        same("written", 0, q.waiting);
        q.add(out(7, true, 0, 100));
        same("the age of the oldest picture", 150L, q.pictureAge(250));
        q.clearPictures();
        same("no picture, no age", 0L, q.pictureAge(250));
        same("then the rest", 4, q.next(100).data[0] + 0);
        same("nothing", true, q.next(100) == null && q.isEmpty());
        q.add(out(2, true, 0, 0));
        q.addAudio(out(3, false, 480, 100));
        same("a picture before sound that waits 20 ms or less", 2, q.next(120).data[0] + 0);
        q.next(120);
        for (int i = 0; i < 30; i++) {
            q.addAudio(out(i, false, 480, 0));
        }
        same("at most 200 ms of sound, the oldest goes", 10, q.next(0).data[0] + 0);
        q.add(out(1, false, 0, 0));
        q.add(out(2, true, 0, 0));
        int before = q.waiting;
        q.clearMedia();
        same("the end of a stream drops pictures and sound", before - 1, q.waiting);
        same("but keeps messages", 1, q.next(0).data[0] + 0);
        same("and nothing else", true, q.next(0) == null);
    }

    private static SendQueue.Out out(int id, boolean frame, int samples, long at) {
        return new SendQueue.Out(new byte[] {(byte) id}, frame, false, samples, at);
    }

    static void plan() {
        Caps caps = Caps.read("sizes=896x1024,896x960,1280x720,672x768\nplace=748x856\nexact=good\n"
                + "shown=748x856:50,896x1024:31\nsound_channels=6");
        same("automatic: the place itself, 30, stereo, also for a car that takes more channels", "748x856@30/2", plan(caps, "auto"));
        same("60 when it is chosen", "748x856@60/2", planOf(CarPlan.of(caps, "auto", 60, 0, new HashSet<String>())));
        same("automatic with a car that showed it slowly once", "748x856@30/2", plan(Caps.read(
                "sizes=896x1024\nplace=748x856\nexact=good\nshown=748x856:22"), "auto"));
        for (String other : new String[] {"exact=bad\nshown=748x856:50", "exact=unknown"}) {
            same("automatic with " + other, "896x1024@30/2",
                    plan(Caps.read("sizes=896x1024,896x960,1280x720\nplace=748x856\n" + other), "auto"));
        }
        same("no landscape and no other shape, also if an older car names it", 2,
                Caps.read("sizes=896x1024,896x960,1280x720,960x540,672x768\nplace=748x856").sizes.size());
        same("a chosen exact size", "748x856@30/2", plan(caps, "748x856"));
        same("chosen channels and rate", "748x856@30/6", planOf(CarPlan.of(caps, "auto", 30, 6, new HashSet<String>())));
        same("CANNOT of the exact size", "896x1024@30/2", plan(caps, "auto", "748x856"));
        same("after two", "672x768@30/2", plan(caps, "auto", "748x856", "896x1024"));
        same("a chosen size that cannot be shown", "672x768@30/2", plan(caps, "896x1024", "896x1024"));
        same("no size left", "none", plan(caps, "auto", "748x856", "896x1024", "672x768"));
    }

    static void rate() {
        Plan plan = Plan.of(Caps.read(""), "896x1024", 30, 0);
        same("mobile data, whatever the way", 6000, plan.kbps(0, "usb", true));
        same("no mobile data, cable", 11000, plan.kbps(0, "usb", false));
        same("a stream on USB, then the car starts on the hotspot: again", true,
                plan.otherRate(plan.kbps(0, "usb", false), 0, "hotspot", false));
        same("the new rate", 6000, plan.kbps(0, "hotspot", false));
        same("the same way again", false, plan.otherRate(6000, 0, "hotspot", false));
        same("a chosen rate stays", false, plan.otherRate(8000, 8000, "hotspot", true));
        same("748x856 at 30", 7500, kbps("748x856", 30, 0));
        same("896x1024 at 30", 11000, kbps("896x1024", 30, 0));
        same("784x896 at 30", 8500, kbps("784x896", 30, 0));
        same("1.5 times at 60", 16500, kbps("896x1024", 60, 0));
        same("at least 3000", 3000, Plan.kbps(320, 240, 30, 0));
        same("at most 20000", 20000, Plan.kbps(1920, 1080, 60, 0));
        same("a chosen rate", 4000, kbps("896x1024", 60, 4000));
        Plan tall = Plan.of(Caps.read("sizes=896x1024\nplace=896x1024"), "896x1024", 30, 2);
        same("auto over the hotspot", 6000, tall.kbps(0, "hotspot", false));
        same("auto over USB", 11000, tall.kbps(0, "usb", false));
        same("auto without a car", 11000, tall.kbps(0, null, false));
        same("a chosen rate over the hotspot", 9000, tall.kbps(9000, "hotspot", false));
    }

    private static int kbps(String size, int fps, int chosen) {
        return Plan.of(Caps.read("sizes=" + size + "\nplace=" + size), size, fps, 2).kbps(chosen);
    }

    private static String plan(Caps caps, String size, String... cannot) {
        return planOf(CarPlan.of(caps, size, 0, 0, new HashSet<>(Arrays.asList(cannot))));
    }

    private static String planOf(Plan p) {
        return p == null ? "none" : p.width + "x" + p.height + "@" + p.fps + "/" + p.channels;
    }

    static void fingers() {
        final StringBuilder log = new StringBuilder();
        Fingers f = new Fingers(new Fingers.Input() {
            public void touch(int phase, int finger, float x, float y) {
                log.append("t" + phase + "," + finger + "," + x + "," + y + ";");
            }

            public void mouse(int x, int y, int width, int height) {
                log.append("m" + x + "," + y + "/" + width + "x" + height + ";");
            }

            public void button(boolean down) {
                log.append(down ? "down;" : "up;");
            }
        });
        f.finger("touch", 0, 0, 65535, 0, 896, 1024);
        f.finger("touch", 1, 0, 0, 65535, 896, 1024);
        f.finger("touch", 2, 1, 0, 0, 896, 1024);
        f.release();
        f.release();
        same("touch, then all up", "t0,0,1.0,0.0;t0,1,0.0,1.0;t3,0,1.0,0.0;t3,1,0.0,1.0;", log.toString());
        log.setLength(0);
        f.finger("off", 0, 0, 1, 1, 896, 1024);
        same("off", "", log.toString());
        f.finger("mouse", 0, 0, 65535, 65535, 896, 1024);
        f.finger("mouse", 1, 0, 0, 0, 896, 1024);
        f.finger("mouse", 0, 1, 0, 0, 896, 1024);
        f.finger("mouse", 0, 2, 0, 0, 896, 1024);
        same("mouse with the left button, one finger",
                "m895,1023/896x1024;down;m0,0/896x1024;m0,0/896x1024;up;", log.toString());
        log.setLength(0);
        f.finger("mouse", 3, 0, 0, 0, 896, 1024);
        f.release();
        same("the button is let go", "m0,0/896x1024;down;up;", log.toString());
    }

    static void codec() {
        same("direct", "h264", CarCodec.pick("av1", true, true, true));
        same("automatic with H.265", "h265", CarCodec.pick("auto", false, true, true));
        same("automatic without", "h264", CarCodec.pick("auto", false, false, true));
        same("AV1 as chosen", "av1", CarCodec.pick("av1", false, true, true));
        same("AV1 without a decoder", "h265", CarCodec.pick("av1", false, true, false));
        same("H.265 without a decoder", "h264", CarCodec.pick("h265", false, false, false));
        same("H.264 as chosen", "h264", CarCodec.pick("h264", false, true, true));
    }

    /** CAPS without a size that can be read must not leave the list empty. */
    static void badCaps() {
        for (String text : new String[] {"sizes=", "sizes=1x1,abc", "sizes=9999x9999\nexact=good", "exact=good"}) {
            Caps caps = Caps.read(text);
            same(text + ": not told", false, caps.told);
            same(text + ": a plan all the same", true, Plan.of(caps, "auto", 0, 0).width > 0);
        }
        same("one good size is enough", true, Caps.read("sizes=junk,896x1024").told);
    }

    static void all() {
        badCaps();
        codec();
        sps();
        picture();
        sound();
        queue();
        plan();
        rate();
        fingers();
    }
}
