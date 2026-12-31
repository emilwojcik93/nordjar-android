// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.jni.MoonBridge;

/**
 * The sound of the computer goes to the car; the phone is silent. The decoded samples are 16 bit, one frame after
 * the other, in the order FL FR FC LFE BL BR SL SR (Nightjar's decoder, the order of Windows and of Android).
 */
public final class CarSound implements AudioRenderer {
    static final int RATE = 48000;
    /** The most frames of one AUDIO message. */
    static final int MOST = 960;

    interface Out {
        /** payload: of an AUDIO message; samples: frames in it. */
        void audio(byte[] payload, int samples);
    }

    private final Out out;
    private int channels = 2;
    private int rate = RATE;
    /** Frames sent; the time of a message. */
    private long sent;
    /** Position in the input, in input frames, when the computer's rate is not 48 kHz. */
    private double next;

    CarSound(Out out) {
        this.out = out;
    }

    @Override
    public int setup(MoonBridge.AudioConfiguration configuration, int sampleRate, int samplesPerFrame) {
        channels = configuration.channelCount;
        rate = sampleRate;
        return channels >= 1 && channels <= 8 && rate > 0 ? 0 : -1;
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

    /** length: samples of all channels together. */
    @Override
    public void playDecodedAudio(short[] data, int length) {
        int frames = length / channels;
        if (rate != RATE) {
            // The car takes 48 kHz only; a lossless stream may come with another rate: the nearest sample.
            double step = (double) rate / RATE;
            short[] made = new short[((int) (frames / step) + 1) * channels];
            int count = 0;
            for (; next < frames; next += step, count++) {
                System.arraycopy(data, (int) next * channels, made, count * channels, channels);
            }
            next -= frames;
            data = made;
            frames = count;
        }
        for (int at = 0; at < frames; at += MOST) {
            int n = Math.min(MOST, frames - at);
            out.audio(message((int) (sent * 1000 / RATE), channels, data, at, n), n);
            sent += n;
        }
    }

    /** The payload of AUDIO: the header big-endian, the samples little-endian. */
    static byte[] message(int timeMs, int channels, short[] data, int from, int frames) {
        byte[] p = new byte[8 + frames * channels * 2];
        p[0] = (byte) (timeMs >>> 24);
        p[1] = (byte) (timeMs >>> 16);
        p[2] = (byte) (timeMs >>> 8);
        p[3] = (byte) timeMs;
        p[4] = (byte) channels;
        p[6] = (byte) (frames >>> 8);
        p[7] = (byte) frames;
        for (int i = 0; i < frames * channels; i++) {
            short s = data[from * channels + i];
            p[8 + 2 * i] = (byte) s;
            p[9 + 2 * i] = (byte) (s >> 8);
        }
        return p;
    }

    /** The test tone: 440 Hz, one channel after the other for a second each: left, right, then the others. */
    static short[] tone(int channels, long fromFrame, int frames) {
        short[] data = new short[frames * channels];
        for (int i = 0; i < frames; i++) {
            long t = fromFrame + i;
            data[i * channels + (int) (t / RATE % channels)] = (short) (8000 * Math.sin(2 * Math.PI * 440 * t / RATE));
        }
        return data;
    }
}
