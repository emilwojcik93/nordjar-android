package com.limelight.nvstream.av.audio;

import com.limelight.nvstream.jni.MoonBridge;

/** Stub for the tests on a PC. */
public interface AudioRenderer {
    int setup(MoonBridge.AudioConfiguration configuration, int sampleRate, int samplesPerFrame);
    void start();
    void stop();
    void playDecodedAudio(short[] data, int length);
    void cleanup();
}
