// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Bundle;
import android.view.Surface;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Random;

/**
 * The picture of the delay measurement: white, or dark in the middle with noise above and below, so that the bit rate of
 * the case is used; H.264 as the case says. One thread.
 */
final class DelayEncoder {
    private final CarServer server;
    private final Bitmap[] noise = new Bitmap[6];
    private DelayCase of;
    private MediaCodec codec;
    private Surface surface;
    private byte[] config;
    private int drawn;
    private int out;

    DelayEncoder(CarServer server) {
        this.server = server;
        Random random = new Random(7);
        for (int n = 0; n < noise.length; n++) {
            int[] points = new int[200 * 60];
            for (int i = 0; i < points.length; i++) {
                points[i] = 0xff000000 | random.nextInt(0x1000000);
            }
            noise[n] = Bitmap.createBitmap(points, 200, 60, Bitmap.Config.ARGB_8888);
        }
    }

    void open(DelayCase c) throws IOException {
        close();
        of = c;
        drawn = out = 0;
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        try {
            try {
                codec.configure(format(c, !c.encoder.equals("nolow")), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            } catch (IllegalArgumentException | MediaCodec.CodecException e) {
                if (!c.encoder.equals("base")) {
                    throw e;        // this variant is what the case is about
                }
                codec.reset();
                codec.configure(format(c, false), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            }
            surface = codec.createInputSurface();
            codec.start();
        } catch (RuntimeException e) {
            close();
            throw e;
        }
    }

    private static MediaFormat format(DelayCase c, boolean lowLatency) {
        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, c.width, c.height);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_PROFILE, c.encoder.equals("high") ? MediaCodecInfo.CodecProfileLevel.AVCProfileHigh
                : MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline);
        int level = Sizes.level(c.width, c.height, c.fps, c.kbps * 1000);
        f.setInteger(MediaFormat.KEY_LEVEL, level == 31 ? MediaCodecInfo.CodecProfileLevel.AVCLevel31
                : level == 32 ? MediaCodecInfo.CodecProfileLevel.AVCLevel32
                : level == 40 ? MediaCodecInfo.CodecProfileLevel.AVCLevel4
                : MediaCodecInfo.CodecProfileLevel.AVCLevel42);
        f.setInteger(MediaFormat.KEY_BIT_RATE, c.kbps * 1000);
        f.setInteger(MediaFormat.KEY_BITRATE_MODE, c.encoder.equals("vbr")
                ? MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
                : MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, c.fps);
        f.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0);
        if (c.encoder.equals("intra")) {
            // No key picture each 2 s: a part of each picture is new, all of it in one second.
            f.setInteger(MediaFormat.KEY_INTRA_REFRESH_PERIOD, c.fps);
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 600);
        } else {
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        }
        if (lowLatency) {
            f.setInteger(MediaFormat.KEY_LATENCY, 1);
            f.setInteger(MediaFormat.KEY_PRIORITY, 0);
            f.setInteger(MediaFormat.KEY_OPERATING_RATE, c.fps);
        }
        return f;
    }

    void draw(boolean white) {
        Canvas canvas = surface.lockHardwareCanvas();
        canvas.drawColor(white ? Color.WHITE : Color.BLACK);
        if (!white) {
            // The middle half stays dark: the camera looks there.
            Bitmap one = noise[drawn % noise.length];
            canvas.drawBitmap(one, null, new Rect(0, 0, of.width, of.height / 4), null);
            canvas.drawBitmap(one, null, new Rect(0, of.height * 3 / 4, of.width, of.height), null);
        }
        drawn++;
        surface.unlockCanvasAndPost(canvas);
    }

    /** Sends what is ready; the pictures since open(). */
    int drain() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        for (int i = codec.dequeueOutputBuffer(info, 0); i != MediaCodec.INFO_TRY_AGAIN_LATER;
                i = codec.dequeueOutputBuffer(info, 0)) {
            if (i < 0) {
                continue;       // a new format or new buffers
            }
            ByteBuffer buffer = codec.getOutputBuffer(i);
            byte[] data = new byte[info.size];
            buffer.position(info.offset);
            buffer.get(data);
            codec.releaseOutputBuffer(i, false);
            if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                config = Sps.config(data, of.fps, of.kbps * 1000);
                continue;
            }
            boolean key = (info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
            if (key && config != null) {
                server.config(config);
                byte[] whole = java.util.Arrays.copyOf(config, config.length + data.length);
                System.arraycopy(data, 0, whole, config.length, data.length);
                data = whole;
            }
            out++;
            server.frame(data, key, (int) (info.presentationTimeUs / 1000));
        }
        return out;
    }

    void keyPicture() {
        if (codec != null) {
            Bundle b = new Bundle();
            b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
            codec.setParameters(b);
        }
    }

    void close() {
        if (codec != null) {
            codec.release();
            codec = null;
        }
        if (surface != null) {
            surface.release();
            surface = null;
        }
        config = null;
    }
}
