// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import com.limelight.nvstream.av.video.VideoDecoderRenderer;
import com.limelight.nvstream.jni.MoonBridge;

import java.util.Arrays;

/**
 * The picture of the computer goes to the car as it came: no decoder, no surface. SPS and PPS become CONFIG, each
 * access unit a FRAME; only the SPS is changed. Calls come on the receive thread.
 */
public final class CarPicture extends VideoDecoderRenderer {
    interface Out {
        void config(byte[] config);
        void frame(byte[] data, boolean key, int captureMs);
    }

    /** A new key picture is asked for at most this often. */
    private static final long ASK_MS = 500;

    private final Out out;
    private final int bitRate;
    private final java.util.function.LongSupplier clock;
    private int fps = 60;
    private byte[] sps = new byte[0];
    private byte[] pps = new byte[0];
    private volatile boolean keyWanted;
    private long asked;

    /** Since the start; read by the service each second. */
    volatile long pictures;
    volatile long bytes;
    /** Time of the computer for one picture, in tenths of a ms, summed; and how many told it. */
    volatile long hostSum;
    volatile long hostCount;
    /** Pictures of the computer that the network did not bring: the gaps in their numbers. */
    volatile long lost;
    private int last;

    CarPicture(Out out, int bitRate, java.util.function.LongSupplier clock) {
        this.out = out;
        this.bitRate = bitRate;
        this.clock = clock;
    }

    /** The car wants a whole picture: the computer is asked with the next picture that comes. */
    void wantKey() {
        keyWanted = true;
    }

    @Override
    public int setup(int format, int width, int height, int redrawRate) {
        if ((format & MoonBridge.VIDEO_FORMAT_H264) == 0) {
            return -1;                      // the car takes H.264 only
        }
        fps = redrawRate > 0 ? redrawRate : fps;
        return 0;
    }

    @Override
    public void start() {
    }

    @Override
    public void stop() {
    }

    @Override
    public void cleanup() {
    }

    /** No reference frame invalidation, so that the computer is asked for one reference frame; one slice. */
    @Override
    public int getCapabilities() {
        return MoonBridge.CAPABILITY_DIRECT_SUBMIT | 1 << 24;
    }

    @Override
    public void setHdrMode(boolean enabled, byte[] hdrMetadata) {
    }

    @Override
    public int submitDecodeUnit(byte[] data, int length, int type, int frameNumber, int frameType,
            char hostLatency, long receiveTimeUs, long enqueueTimeUs, long receiveTimeNs, long presentationTimeUs) {
        if (type == MoonBridge.BUFFER_TYPE_SPS) {
            sps = Sps.rewrite(Arrays.copyOf(data, length), fps, bitRate);
        } else if (type == MoonBridge.BUFFER_TYPE_PPS) {
            pps = Arrays.copyOf(data, length);
        } else if (type == MoonBridge.BUFFER_TYPE_PICDATA) {
            boolean key = frameType == MoonBridge.FRAME_TYPE_IDR;
            pictures++;
            bytes += length;
            if (last > 0 && frameNumber > last + 1) {
                lost += frameNumber - last - 1;
            }
            last = frameNumber;
            if (hostLatency != 0) {
                hostSum += hostLatency;
                hostCount++;
            }
            byte[] unit;
            if (key) {
                keyWanted = false;
                byte[] config = Arrays.copyOf(sps, sps.length + pps.length);
                System.arraycopy(pps, 0, config, sps.length, pps.length);
                out.config(config);
                unit = Arrays.copyOf(config, config.length + length);
                System.arraycopy(data, 0, unit, config.length, length);
            } else {
                unit = Arrays.copyOf(data, length);
            }
            out.frame(unit, key, (int) (presentationTimeUs / 1000));
            long now = clock.getAsLong();
            if (keyWanted && now - asked >= ASK_MS) {
                asked = now;
                return MoonBridge.DR_NEED_IDR;
            }
        }
        return MoonBridge.DR_OK;
    }
}
