package com.limelight.nvstream.jni;

/** Stub for the tests on a PC: the values of Nightjar's constants. */
public final class MoonBridge {
    public static final int VIDEO_FORMAT_H264 = 1;
    public static final int BUFFER_TYPE_PICDATA = 0;
    public static final int BUFFER_TYPE_SPS = 1;
    public static final int BUFFER_TYPE_PPS = 2;
    public static final int FRAME_TYPE_IDR = 1;
    public static final int CAPABILITY_DIRECT_SUBMIT = 1;
    public static final int DR_OK = 0;
    public static final int DR_NEED_IDR = -1;

    public static final class AudioConfiguration {
        public final int channelCount;

        public AudioConfiguration(int channelCount, int channelMask) {
            this.channelCount = channelCount;
        }
    }
}
