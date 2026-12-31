// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

/** The numbers of the car link over one period. No Android calls: testable on a PC. */
final class Numbers {
    final long pictures;
    final long kbps;
    final long dropped;
    final long encodeMs;
    final long queueMs;
    final long ackMs;

    /**
     * From two readings of the totals of the server {pictures, bytes, dropped, queued ms, ACKs, ACK ms} and of the
     * encoder {pictures, microseconds of delay}, ms apart.
     */
    Numbers(long[] before, long[] now, long[] encoderBefore, long[] encoderNow, long ms) {
        long sent = now[0] - before[0];
        pictures = (sent * 1000 + ms / 2) / Math.max(1, ms);
        kbps = (now[1] - before[1]) * 8 / Math.max(1, ms);
        dropped = now[2] - before[2];
        queueMs = sent <= 0 ? 0 : (now[3] - before[3]) / sent;
        long acks = now[4] - before[4];
        ackMs = acks <= 0 ? -1 : (now[5] - before[5]) / acks;
        long encoded = encoderNow[0] - encoderBefore[0];
        encodeMs = encoded <= 0 ? -1 : (encoderNow[1] - encoderBefore[1]) / encoded / 1000;
    }

    static String or(long value) {
        return value < 0 ? "-" : Long.toString(value);
    }
}
