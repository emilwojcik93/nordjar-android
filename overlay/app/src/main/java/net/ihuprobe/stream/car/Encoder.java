// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.hardware.display.VirtualDisplay;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Surface;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

/** H.264 encoder behind the virtual display. All methods run on the handler thread. */
final class Encoder extends MediaCodec.Callback {
    private final Handler handler;
    private final VirtualDisplay display;
    private final CarServer server;
    private MediaCodec codec;
    private Surface surface;
    private byte[] config;
    private long lastKey;
    private long asked;
    private int fps;
    private int bitRate;
    private boolean logConfig;
    private int tries;
    private int width;
    private int height;
    /** Where the display draws while nothing is encoded. */
    Surface idle;
    // Since the last report.
    private int out;
    private long delaySum;
    private long delayMax;
    /** Since the start; read by the service each second. */
    volatile long pictures;
    volatile long delayTotal;

    // A still screen gives no input frame, so no key frame: attach the surface again, a moment
    // after detaching it, and try again until a key frame comes out. The request itself is made
    // once, in keyFrame(): it waits in the codec for the next input frame.
    private final Runnable redraw = new Runnable() {
        @Override
        public void run() {
            if (codec != null && lastKey < asked && tries++ < 5) {
                display.setSurface(idle);
                handler.postDelayed(attach, 50);
                handler.postDelayed(this, 300);
            }
        }
    };
    private final Runnable attach = new Runnable() {
        @Override
        public void run() {
            if (codec != null) {
                display.setSurface(surface);
            }
        }
    };

    Encoder(Handler handler, VirtualDisplay display, CarServer server) {
        this.handler = handler;
        this.display = display;
        this.server = server;
    }

    boolean running() {
        return codec != null;
    }

    void start(int fps, int bitRate, int width, int height) {
        stop();
        this.width = width;
        this.height = height;
        this.fps = fps;
        this.bitRate = bitRate;
        logConfig = true;
        try {
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            // Not every encoder takes the optional keys (c2.android.avc.encoder refuses
            // prepend-sps-pps), so leave them out one by one. SPS and PPS are added below anyway.
            for (int less = 0; ; less++) {
                codec.setCallback(this, handler);
                try {
                    codec.configure(format(width, height, fps, bitRate, less < 2, less % 2 == 0), null, null,
                            MediaCodec.CONFIGURE_FLAG_ENCODE);
                    Journal.say("encoder " + codec.getName() + ": " + width + "x" + height + ", "
                            + fps + " fps, " + bitRate / 1000 + " kbit/s asked; accepted with low-latency keys "
                            + (less < 2 ? "yes" : "no") + ", prepend-sps-pps " + (less % 2 == 0 ? "yes" : "no"));
                    break;
                } catch (IllegalArgumentException | MediaCodec.CodecException e) {
                    Journal.say("encoder refused key combination " + less + ": " + e);
                    if (less == 3) {
                        throw e;
                    }
                    codec.reset();
                }
            }
            surface = codec.createInputSurface();
            codec.start();
            display.setSurface(surface);
        } catch (IOException | RuntimeException e) {
            fail(e);
        }
    }

    private void fail(Exception e) {
        Journal.error("encoder", e);
        stop();
        server.videoFailed();
    }

    private static MediaFormat format(int width, int height, int fps, int bitRate, boolean lowLatency,
            boolean prepend) {
        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline);
        f.setInteger(MediaFormat.KEY_LEVEL, level(Sizes.level(width, height, fps, bitRate)));
        f.setInteger(MediaFormat.KEY_BIT_RATE, bitRate);
        f.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        f.setFloat("max-fps-to-encoder", fps);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        f.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0);
        if (prepend) {
            f.setInteger(MediaFormat.KEY_PREPEND_HEADER_TO_SYNC_FRAMES, 1);
        }
        f.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 100000L);
        if (lowLatency) {
            f.setInteger(MediaFormat.KEY_LATENCY, 1);
            f.setInteger(MediaFormat.KEY_PRIORITY, 0);
            f.setInteger(MediaFormat.KEY_OPERATING_RATE, fps);
        }
        return f;
    }

    private static int level(int level) {
        return level == 31 ? MediaCodecInfo.CodecProfileLevel.AVCLevel31
                : level == 32 ? MediaCodecInfo.CodecProfileLevel.AVCLevel32
                : level == 40 ? MediaCodecInfo.CodecProfileLevel.AVCLevel4
                : MediaCodecInfo.CodecProfileLevel.AVCLevel42;
    }

    /** A new bit rate for the running encoder; a new encoder if it cannot take it. */
    void setBitRate(int next) {
        if (codec == null || next == bitRate) {
            return;
        }
        if (Sizes.level(width, height, fps, next) == Sizes.level(width, height, fps, bitRate)) {
            try {
                Bundle b = new Bundle();
                b.putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, next);
                codec.setParameters(b);
                bitRate = next;
                Journal.say("bit rate changed in the running encoder: " + next / 1000 + " kbit/s");
                return;
            } catch (RuntimeException e) {
                Journal.error("bit rate change", e);
            }
        }
        Journal.say("new encoder for " + next / 1000 + " kbit/s");
        start(fps, next, width, height);
    }

    void stop() {
        handler.removeCallbacks(redraw);
        handler.removeCallbacks(attach);
        config = null;
        if (codec == null) {
            return;
        }
        display.setSurface(idle);
        codec.release();
        codec = null;
        Journal.say("encoder stopped");
        if (surface != null) {
            surface.release();
            surface = null;
        }
    }

    void keyFrame() {
        if (codec == null) {
            return;
        }
        asked = SystemClock.elapsedRealtime();
        tries = 0;
        sync();
        handler.removeCallbacks(redraw);
        handler.postDelayed(redraw, 150);
    }

    private void sync() {
        Bundle b = new Bundle();
        b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
        codec.setParameters(b);
    }

    @Override
    public void onInputBufferAvailable(MediaCodec mc, int index) {
    }

    @Override
    public void onOutputFormatChanged(MediaCodec mc, MediaFormat format) {
        ByteBuffer sps = format.getByteBuffer("csd-0");
        ByteBuffer pps = format.getByteBuffer("csd-1");
        if (mc == codec && sps != null && pps != null) {
            ByteArrayOutputStream both = new ByteArrayOutputStream();
            for (ByteBuffer b : new ByteBuffer[] {sps.duplicate(), pps.duplicate()}) {
                byte[] part = new byte[b.remaining()];
                b.get(part);
                both.write(part, 0, part.length);
            }
            setConfig(both.toByteArray());
        }
    }

    private void setConfig(byte[] next) {
        if (config == null) {
            config = next;
            if (logConfig) {
                logConfig = false;
                Journal.say("SPS and PPS: " + Journal.hex(next));
            }
            server.config(next);
        }
    }

    @Override
    public void onOutputBufferAvailable(MediaCodec mc, int index, MediaCodec.BufferInfo info) {
        if (mc != codec) {
            return;
        }
        ByteBuffer buffer = mc.getOutputBuffer(index);
        byte[] data = new byte[info.size];
        if (buffer != null && info.size > 0) {
            buffer.position(info.offset);
            buffer.get(data);
        }
        mc.releaseOutputBuffer(index, false);
        if (data.length == 0) {
            return;
        }
        if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
            setConfig(data);
            return;
        }
        long delay = System.nanoTime() / 1000 - info.presentationTimeUs;
        out++;
        pictures++;
        delayTotal += delay;
        delaySum += delay;
        delayMax = Math.max(delayMax, delay);
        boolean key = (info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
        if (key) {
            lastKey = SystemClock.elapsedRealtime();
            if (config != null && !hasSps(data)) {
                byte[] whole = new byte[config.length + data.length];
                System.arraycopy(config, 0, whole, 0, config.length);
                System.arraycopy(data, 0, whole, config.length, data.length);
                data = whole;
            }
        }
        server.frame(data, key, (int) (info.presentationTimeUs / 1000));
    }

    /** A line for the log about the time since the last one, or null if nothing was encoded. */
    String report() {
        String line = out == 0 ? null : "encoder: " + out + " pictures out; from the picture's time to the output: mean "
                + delaySum / out / 1000 + " ms, most " + delayMax / 1000 + " ms";
        out = 0;
        delaySum = delayMax = 0;
        return line;
    }

    private static boolean hasSps(byte[] d) {
        for (int i = 0; i + 3 < d.length && i < 128; i++) {
            if (d[i] == 0 && d[i + 1] == 0 && d[i + 2] == 1 && (d[i + 3] & 0x1f) == 7) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void onError(MediaCodec mc, MediaCodec.CodecException e) {
        if (mc == codec) {
            fail(e);
        }
    }
}
