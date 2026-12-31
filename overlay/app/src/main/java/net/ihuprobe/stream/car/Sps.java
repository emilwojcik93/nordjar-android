// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * Changes the SPS of H.264 so that a decoder gives each picture at once: bitstream_restriction with no reordering and
 * a decoded picture buffer of as many frames as the stream has reference frames, and the lowest level that holds the
 * stream. An SPS that is not understood goes through unchanged. No Android calls: testable on a PC.
 */
final class Sps {
    private Sps() {
    }

    /** nal: one SPS with its start code. */
    static byte[] rewrite(byte[] nal, int fps, int bitRate) {
        int start = nal.length > 4 && nal[0] == 0 && nal[1] == 0 ? (nal[2] == 1 ? 3 : nal[2] == 0 && nal[3] == 1 ? 4 : 0) : 0;
        if (start == 0 || (nal[start] & 0x1f) != 7) {
            return nal;
        }
        byte[] rbsp = unescape(nal, start + 1);
        if (rbsp == null) {
            return nal;
        }
        try {
            byte[] changed = change(rbsp, fps, bitRate);
            ByteArrayOutputStream out = new ByteArrayOutputStream(changed.length + 16);
            out.write(nal, 0, start + 1);
            escape(changed, out);
            return out.toByteArray();
        } catch (RuntimeException e) { // cut off, or something that this code does not know
            return nal;
        }
    }

    /** CONFIG: SPS and PPS with start codes, as an encoder gives them; the SPS changed. */
    static byte[] config(byte[] both, int fps, int bitRate) {
        for (int i = 4; i + 3 < both.length; i++) {
            if (both[i] == 0 && both[i + 1] == 0 && (both[i + 2] == 1 || both[i + 2] == 0 && both[i + 3] == 1)) {
                byte[] sps = rewrite(Arrays.copyOf(both, i), fps, bitRate);
                byte[] whole = Arrays.copyOf(sps, sps.length + both.length - i);
                System.arraycopy(both, i, whole, sps.length, both.length - i);
                return whole;
            }
        }
        return both;
    }

    private static byte[] change(byte[] rbsp, int fps, int bitRate) {
        Bits in = new Bits(rbsp);
        int profile = in.u(8);
        in.u(8);                            // constraint flags
        in.u(8);                            // level, written again below
        in.ue();                            // id
        if (profile == 100 || profile == 110 || profile == 122 || profile == 244 || profile == 44) {
            int chroma = in.ue();
            if (chroma == 3) {
                in.u(1);
            }
            in.ue();
            in.ue();
            in.u(1);
            if (in.u(1) == 1) {             // scaling matrix
                for (int i = 0; i < (chroma == 3 ? 12 : 8); i++) {
                    if (in.u(1) == 1) {
                        int last = 8;
                        int next = 8;
                        for (int j = 0; j < (i < 6 ? 16 : 64); j++) {
                            if (next != 0) {
                                next = (last + in.se() + 256) % 256;
                            }
                            last = next == 0 ? last : next;
                        }
                    }
                }
            }
        } else if (profile != 66 && profile != 77 && profile != 88) {
            throw new IllegalArgumentException("profile " + profile);
        }
        in.ue();                            // frame numbers
        int order = in.ue();
        if (order == 0) {
            in.ue();
        } else if (order == 1) {
            in.u(1);
            in.se();
            in.se();
            for (int i = in.ue(); i > 0; i--) {
                in.se();
            }
        } else if (order != 2) {
            throw new IllegalArgumentException("order count type " + order);
        }
        int references = in.ue();
        in.u(1);
        int widthBlocks = in.ue() + 1;
        int heightUnits = in.ue() + 1;
        int framesOnly = in.u(1);
        if (framesOnly == 0) {
            in.u(1);
        }
        in.u(1);
        if (in.u(1) == 1) {                 // cropping
            in.ue();
            in.ue();
            in.ue();
            in.ue();
        }
        int vuiAt = in.at;
        boolean vui = in.u(1) == 1;
        int restrictionAt = 0;
        int[] restriction = {1, 2, 1, 16, 16};      // what a decoder assumes without it
        if (vui) {
            if (in.u(1) == 1 && in.u(8) == 255) {   // shape of a point
                in.u(32);
            }
            if (in.u(1) == 1) {                     // overscan
                in.u(1);
            }
            if (in.u(1) == 1) {                     // video signal type
                in.u(4);
                if (in.u(1) == 1) {
                    in.u(24);
                }
            }
            if (in.u(1) == 1) {                     // chroma position
                in.ue();
                in.ue();
            }
            if (in.u(1) == 1) {                     // timing
                in.u(32);
                in.u(32);
                in.u(1);
            }
            boolean nalHrd = in.u(1) == 1;
            if (nalHrd) {
                hrd(in);
            }
            boolean vclHrd = in.u(1) == 1;
            if (vclHrd) {
                hrd(in);
            }
            if (nalHrd || vclHrd) {
                in.u(1);
            }
            in.u(1);                                // picture structure
            restrictionAt = in.at;
            if (in.u(1) == 1) {
                restriction[0] = in.u(1);
                for (int i = 1; i < 5; i++) {
                    restriction[i] = in.ue();
                }
                in.ue();
                in.ue();
            }
        }
        // Only the end of the SPS may follow: a one and zeros.
        if (in.u(1) != 1) {
            throw new IllegalArgumentException("more after the VUI");
        }
        while (in.at < rbsp.length * 8) {
            if (in.u(1) != 0) {
                throw new IllegalArgumentException("more after the VUI");
            }
        }

        int blocks = widthBlocks * heightUnits * (2 - framesOnly);
        int level = Sizes.level(widthBlocks * 16, heightUnits * (2 - framesOnly) * 16, fps, bitRate);
        while (level < 50 && blocks * references > (level == 31 ? 18000 : level == 32 ? 20480 : level == 40 ? 32768 : 34816)) {
            level = level == 31 ? 32 : level == 32 ? 40 : level == 40 ? 42 : 50;
        }

        Writer out = new Writer();
        Bits copy = new Bits(rbsp);
        out.u(8, copy.u(8));
        out.u(8, copy.u(8));
        out.u(8, level);
        copy.u(8);
        while (copy.at < vuiAt) {
            out.u(1, copy.u(1));
        }
        out.u(1, 1);                        // there is a VUI
        if (vui) {
            copy.u(1);
            while (copy.at < restrictionAt) {
                out.u(1, copy.u(1));
            }
        } else {
            out.u(8, 0);                    // none of the eight parts before the restriction
        }
        out.u(1, 1);                        // bitstream_restriction
        out.u(1, restriction[0]);
        for (int i = 1; i < 5; i++) {
            out.ue(restriction[i]);
        }
        out.ue(0);                          // max_num_reorder_frames
        out.ue(references);                 // max_dec_frame_buffering
        return out.end();
    }

    private static void hrd(Bits in) {
        int count = in.ue() + 1;
        if (count > 32) {
            throw new IllegalArgumentException("hrd");
        }
        in.u(8);
        for (int i = 0; i < count; i++) {
            in.ue();
            in.ue();
            in.u(1);
        }
        in.u(20);
    }

    /** The bytes without emulation prevention; null if a start code is inside. */
    static byte[] unescape(byte[] data, int from) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length);
        int zeros = 0;
        for (int i = from; i < data.length; i++) {
            if (zeros >= 2 && data[i] == 1) {
                return null;
            }
            if (zeros >= 2 && data[i] == 3) {
                zeros = 0;
                continue;
            }
            zeros = data[i] == 0 ? zeros + 1 : 0;
            out.write(data[i]);
        }
        byte[] all = out.toByteArray();
        int end = all.length;
        while (end > 0 && all[end - 1] == 0) {
            end--;
        }
        return Arrays.copyOf(all, end);
    }

    static void escape(byte[] rbsp, ByteArrayOutputStream out) {
        int zeros = 0;
        for (byte b : rbsp) {
            if (zeros >= 2 && (b & 0xff) <= 3) {
                out.write(3);
                zeros = 0;
            }
            zeros = b == 0 ? zeros + 1 : 0;
            out.write(b);
        }
    }

    /** Reads bits; throws at the end. */
    static final class Bits {
        private final byte[] data;
        int at;

        Bits(byte[] data) {
            this.data = data;
        }

        int u(int n) {
            int v = 0;
            for (int i = 0; i < n; i++, at++) {
                v = v << 1 | (data[at >> 3] >> (7 - (at & 7)) & 1);
            }
            return v;
        }

        int ue() {
            int zeros = 0;
            while (u(1) == 0) {
                if (++zeros > 30) {
                    throw new IllegalArgumentException("number too long");
                }
            }
            return (1 << zeros) - 1 + u(zeros);
        }

        int se() {
            int v = ue();
            return (v & 1) == 1 ? (v + 1) / 2 : -(v / 2);
        }
    }

    static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private int byteNow;
        private int bits;

        void u(int n, int value) {
            for (int i = n - 1; i >= 0; i--) {
                byteNow = byteNow << 1 | (value >>> i & 1);
                if (++bits == 8) {
                    out.write(byteNow);
                    byteNow = bits = 0;
                }
            }
        }

        void ue(int value) {
            int n = 32 - Integer.numberOfLeadingZeros(value + 1);
            u(n - 1, 0);
            u(n, value + 1);
        }

        void se(int value) {
            ue(value > 0 ? 2 * value - 1 : -2 * value);
        }

        /** The end of an RBSP: a one, then zeros to a full byte. */
        byte[] end() {
            u(1, 1);
            while (bits != 0) {
                u(1, 0);
            }
            return out.toByteArray();
        }
    }
}
