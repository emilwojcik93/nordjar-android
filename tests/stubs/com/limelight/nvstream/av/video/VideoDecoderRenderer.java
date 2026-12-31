package com.limelight.nvstream.av.video;

/** Stub for the tests on a PC: the methods that the car link has. */
public abstract class VideoDecoderRenderer {
    public abstract int setup(int format, int width, int height, int redrawRate);
    public abstract void start();
    public abstract void stop();
    public abstract int submitDecodeUnit(byte[] data, int length, int type, int frameNumber, int frameType,
            char hostLatency, long receiveTimeUs, long enqueueTimeUs, long receiveTimeNs, long presentationTimeUs);
    public abstract void cleanup();
    public abstract int getCapabilities();
    public abstract void setHdrMode(boolean enabled, byte[] metadata);
}
