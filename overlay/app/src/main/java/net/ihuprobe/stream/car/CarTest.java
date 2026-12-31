// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Surface;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * The test without a computer: a bar that moves, the number of the picture and the size, in the planned size and
 * rate; a 440 Hz tone on one channel after the other. Both go the same way as a stream.
 */
final class CarTest extends Thread implements CarSource {
    private final CarServer server;
    private final Plan plan;
    private volatile boolean ended;
    private volatile boolean video;
    private volatile boolean restart;
    private volatile boolean keyWanted;
    private MediaCodec codec;
    private Surface surface;
    private byte[] config;

    CarTest(CarServer server, Plan plan) {
        super("car-test");
        this.server = server;
        this.plan = plan;
    }

    /** START of the car: from here a new encoder, so CONFIG and a key picture come first. */
    @Override
    public void video() {
        restart = video = true;
    }

    /** The sound begins at once; the picture waits for START. */
    @Override
    public void run() {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(plan.width / 12f);
        long begin = SystemClock.elapsedRealtime();
        long sound = 0;
        long picture = 0;
        try {
            while (!ended) {
                long ms = SystemClock.elapsedRealtime() - begin;
                long due = ms * CarSound.RATE / 1000;
                while (due - sound >= 480) {
                    server.audio(CarSound.message((int) (sound * 1000 / CarSound.RATE), plan.channels,
                            CarSound.tone(plan.channels, sound, 480), 0, 480), 480);
                    sound += 480;
                }
                if (restart) {
                    restart = false;
                    release();
                    open();
                }
                if (video && codec != null) {
                    draw(paint, picture++);
                    drain();
                }
                SystemClock.sleep(Math.max(1, 1000 / plan.fps - (SystemClock.elapsedRealtime() - begin - ms)));
            }
        } catch (IOException | RuntimeException e) {
            Journal.error("test", e);
        }
        release();
    }

    private void open() throws IOException {
        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, plan.width, plan.height);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, Plan.kbps(plan.width, plan.height, plan.fps, 0) * 1000);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, plan.fps);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
        f.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0);
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        surface = codec.createInputSurface();
        codec.start();
    }

    private void draw(Paint paint, long number) {
        Canvas c = surface.lockHardwareCanvas();
        c.drawColor(Color.BLACK);
        paint.setColor(Color.WHITE);
        float x = (number * 8) % plan.width;
        c.drawRect(x, 0, x + plan.width / 40f, plan.height, paint);
        paint.setColor(Color.YELLOW);
        c.drawText("#" + number, plan.width / 10f, plan.height / 2f, paint);
        c.drawText(plan.width + "x" + plan.height + " @ " + plan.fps, plan.width / 10f, plan.height / 3f, paint);
        surface.unlockCanvasAndPost(c);
        if (keyWanted) {
            keyWanted = false;
            Bundle b = new Bundle();
            b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
            codec.setParameters(b);
        }
    }

    private void drain() {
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
                config = Sps.config(data, plan.fps, Plan.kbps(plan.width, plan.height, plan.fps, 0) * 1000);
                continue;
            }
            boolean key = (info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
            if (key && config != null) {
                server.config(config);
                byte[] whole = java.util.Arrays.copyOf(config, config.length + data.length);
                System.arraycopy(data, 0, whole, config.length, data.length);
                data = whole;
            }
            server.frame(data, key, (int) (info.presentationTimeUs / 1000));
        }
    }

    private void release() {
        if (codec != null) {
            codec.release();
            surface.release();
            codec = null;
            config = null;
        }
    }

    @Override
    public void pause() {
        video = false;
    }

    @Override
    public void key() {
        keyWanted = true;
    }

    @Override
    public void end() {
        ended = true;
    }
}
