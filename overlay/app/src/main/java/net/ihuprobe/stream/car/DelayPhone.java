// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Range;
import android.util.Size;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;

/**
 * The camera, the microphone and the encoder of the phone for {@link DelayRun}. Of each picture of the camera only the
 * mean brightness of the middle is kept, of the sound only the last seconds in memory: nothing is saved or shown.
 */
final class DelayPhone implements DelayRun.Rig {
    private static final int LIGHTS = 8192;
    /** 30 s of sound. */
    private static final int SOUNDS = 30 * Signal.RATE;

    private final DelayEncoder encoder;
    private final HandlerThread thread = new HandlerThread("car-delay-camera");
    private Handler handler;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private CaptureRequest.Builder request;
    private ImageReader reader;
    /** True: the times of the camera count the sleep of the phone too (elapsedRealtimeNanos). */
    private boolean realtime;
    private volatile long exposure;
    private volatile long skew;
    int fps;
    private final long[] lightNs = new long[LIGHTS];
    private final float[] light = new float[LIGHTS];
    private int lights;
    private boolean locked;
    private long firstDraw;

    private AudioRecord record;
    private Thread listener;
    private volatile boolean closed;
    private final short[] sound = new short[SOUNDS];
    private long samples;
    /** The time of sample 0, from the last time stamp of the microphone; 0 while there is none. */
    private long soundStart;
    private AudioTrack track;
    private final Context context;

    /** Opens the camera and the microphone; the permissions must be given. */
    @SuppressLint("MissingPermission")
    DelayPhone(Context context, CarServer server) throws Exception {
        this.context = context.getApplicationContext();
        encoder = new DelayEncoder(server);
        thread.start();
        handler = new Handler(thread.getLooper());
        try {
            openCamera();
            openMicrophone();
        } catch (Exception e) {
            release();
            throw e;
        }
    }

    @SuppressLint("MissingPermission")
    private void openCamera() throws Exception {
        CameraManager manager = context.getSystemService(CameraManager.class);
        String id = null;
        for (String one : manager.getCameraIdList()) {
            Integer facing = manager.getCameraCharacteristics(one).get(CameraCharacteristics.LENS_FACING);
            if (id == null && facing != null && facing == CameraMetadata.LENS_FACING_BACK) {
                id = one;
            }
        }
        if (id == null) {
            throw new IOException("no camera on the back");
        }
        CameraCharacteristics what = manager.getCameraCharacteristics(id);
        Integer source = what.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
        realtime = source != null && source == CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME;
        // The highest rate that is fixed, else the highest.
        Range<Integer> best = null;
        for (Range<Integer> r : what.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)) {
            boolean fixed = r.getLower().equals(r.getUpper());
            if (best == null || r.getUpper() > best.getUpper()
                    || r.getUpper().equals(best.getUpper()) && fixed) {
                best = r;
            }
        }
        fps = best.getUpper();
        android.hardware.camera2.params.StreamConfigurationMap map =
                what.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size size = null;
        for (Size s : map.getOutputSizes(ImageFormat.YUV_420_888)) {
            if (map.getOutputMinFrameDuration(ImageFormat.YUV_420_888, s) <= 1_000_000_000L / fps + 1000_000L
                    && (size == null || (long) s.getWidth() * s.getHeight()
                            < (long) size.getWidth() * size.getHeight())) {
                size = s;
            }
        }
        if (size == null) {
            size = Collections.min(Arrays.asList(map.getOutputSizes(ImageFormat.YUV_420_888)),
                    (a, b) -> a.getWidth() * a.getHeight() - b.getWidth() * b.getHeight());
        }
        Journal.say("delay: camera " + size + " at " + best + " fps, time stamps "
                + (realtime ? "realtime" : "monotonic"));
        reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.YUV_420_888, 4);
        reader.setOnImageAvailableListener(from -> {
            try (Image image = from.acquireNextImage()) {
                if (image != null) {
                    keep(image);
                }
            }
        }, handler);

        Object[] result = new Object[1];
        java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
        Range<Integer> rate = best;
        Range<Integer> compensation = what.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
        manager.openCamera(id, new CameraDevice.StateCallback() {
            @SuppressWarnings("deprecation") // createCaptureSession with a list: from Android 7 on
            @Override
            public void onOpened(CameraDevice opened) {
                camera = opened;
                try {
                    request = opened.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                    request.addTarget(reader.getSurface());
                    request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, rate);
                    if (compensation != null) {
                        // The screen is dark most of the time: without this the white is cut off.
                        request.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, compensation.getLower() / 2);
                    }
                    opened.createCaptureSession(Collections.singletonList(reader.getSurface()),
                            new CameraCaptureSession.StateCallback() {
                                @Override
                                public void onConfigured(CameraCaptureSession s) {
                                    session = s;
                                    repeat();
                                    result[0] = s;
                                    ready.countDown();
                                }

                                @Override
                                public void onConfigureFailed(CameraCaptureSession s) {
                                    ready.countDown();
                                }
                            }, handler);
                } catch (Exception e) {
                    Journal.error("delay: camera", e);
                    ready.countDown();
                }
            }

            @Override
            public void onDisconnected(CameraDevice gone) {
                gone.close();
                ready.countDown();
            }

            @Override
            public void onError(CameraDevice gone, int error) {
                gone.close();
                ready.countDown();
            }
        }, handler);
        if (!ready.await(5, java.util.concurrent.TimeUnit.SECONDS) || result[0] == null) {
            throw new IOException("the camera did not open");
        }
    }

    private void repeat() {
        try {
            session.setRepeatingRequest(request.build(), new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest r, TotalCaptureResult result) {
                    Long e = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                    Long k = result.get(CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW);
                    exposure = e == null ? 0 : e;
                    skew = k == null ? 0 : k;
                }
            }, handler);
        } catch (android.hardware.camera2.CameraAccessException | IllegalStateException e) {
            Journal.error("delay: camera", e);
        }
    }

    /** The mean brightness of the middle of the picture, with the time of its first row. */
    private void keep(Image image) {
        Image.Plane y = image.getPlanes()[0];
        ByteBuffer pixels = y.getBuffer();
        long sum = 0;
        int n = 0;
        for (int row = image.getHeight() / 4; row < image.getHeight() * 3 / 4; row += 2) {
            for (int column = image.getWidth() / 4; column < image.getWidth() * 3 / 4; column += 2) {
                sum += pixels.get(row * y.getRowStride() + column * y.getPixelStride()) & 0xff;
                n++;
            }
        }
        synchronized (lightNs) {
            lightNs[lights % LIGHTS] = image.getTimestamp();
            light[lights % LIGHTS] = (float) sum / n;
            lights++;
        }
    }

    @SuppressLint("MissingPermission")
    private void openMicrophone() throws IOException {
        AudioManager audio = context.getSystemService(AudioManager.class);
        int source = "true".equals(audio.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED))
                ? MediaRecorder.AudioSource.UNPROCESSED : MediaRecorder.AudioSource.VOICE_RECOGNITION;
        record = new AudioRecord(source, Signal.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                Signal.RATE);
        if (record.getState() != AudioRecord.STATE_INITIALIZED) {
            throw new IOException("no microphone");
        }
        // Not the microphone of a Bluetooth car: the one of the phone hears the speakers of the car.
        for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) {
                record.setPreferredDevice(device);
                break;
            }
        }
        record.startRecording();
        listener = new Thread(() -> {
            short[] part = new short[480];
            AudioTimestamp stamp = new AudioTimestamp();
            while (!closed) {
                int n = record.read(part, 0, part.length);
                if (n <= 0) {
                    break;
                }
                boolean told = record.getTimestamp(stamp, realtime ? AudioTimestamp.TIMEBASE_BOOTTIME
                        : AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS;
                synchronized (sound) {
                    for (int i = 0; i < n; i++) {
                        sound[(int) ((samples + i) % SOUNDS)] = part[i];
                    }
                    samples += n;
                    if (told) {
                        soundStart = stamp.nanoTime - stamp.framePosition * 1_000_000_000L / Signal.RATE;
                    }
                }
            }
        }, "car-delay-microphone");
        listener.start();
    }

    @Override
    public long now() {
        return realtime ? SystemClock.elapsedRealtimeNanos() : System.nanoTime();
    }

    @Override
    public void open(DelayCase c) throws IOException {
        encoder.open(c);
    }

    @Override
    public long draw(boolean white) {
        // The exposure and the white balance stay as they are from one second after the first picture on.
        if (!locked && firstDraw != 0 && now() - firstDraw > 1_000_000_000L) {
            locked = true;
            handler.post(() -> {
                request.set(CaptureRequest.CONTROL_AE_LOCK, true);
                request.set(CaptureRequest.CONTROL_AWB_LOCK, true);
                repeat();
            });
        }
        long in = now();
        firstDraw = firstDraw == 0 ? in : firstDraw;
        encoder.draw(white);
        return in;
    }

    @Override
    public int drain() {
        return encoder.drain();
    }

    @Override
    public void keyPicture() {
        encoder.keyPicture();
    }

    @Override
    public void close() {
        encoder.close();
    }

    @Override
    public DelayRun.Light light(long from, long to) {
        DelayRun.Light out = new DelayRun.Light();
        out.exposure = exposure;
        synchronized (lightNs) {
            int first = Math.max(0, lights - LIGHTS);
            long[] ns = new long[lights - first];
            double[] value = new double[lights - first];
            int n = 0;
            for (int i = first; i < lights; i++) {
                // The middle row begins its exposure half of the rolling shutter after the first one.
                long t = lightNs[i % LIGHTS] + skew / 2;
                if (t >= from && t < to) {
                    ns[n] = t;
                    value[n++] = light[i % LIGHTS];
                }
            }
            out.ns = Arrays.copyOf(ns, n);
            out.light = Arrays.copyOf(value, n);
        }
        if (out.ns.length > 1) {
            out.period = (out.ns[out.ns.length - 1] - out.ns[0]) / (out.ns.length - 1);
        }
        return out;
    }

    @Override
    public DelayRun.Sound sound(long from, long to) {
        DelayRun.Sound out = new DelayRun.Sound();
        synchronized (sound) {
            if (soundStart == 0) {
                return out;         // without a time stamp no delay can be told
            }
            long first = Math.max(Math.max(0, samples - SOUNDS), (from - soundStart) * Signal.RATE / 1_000_000_000L);
            long last = Math.min(samples, (to - soundStart) * Signal.RATE / 1_000_000_000L);
            out.pcm = new short[(int) Math.max(0, last - first)];
            for (int i = 0; i < out.pcm.length; i++) {
                out.pcm[i] = sound[(int) ((first + i) % SOUNDS)];
            }
            out.first = soundStart + first * 1_000_000_000L / Signal.RATE;
        }
        return out;
    }

    @Override
    public long play(short[] data) {
        if (track == null) {
            int least = AudioTrack.getMinBufferSize(Signal.RATE, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(Signal.RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(least)
                    .build();
            track.play();
        }
        long at = now();
        track.write(data, 0, data.length);
        return at;
    }

    /** True if the phone has a Bluetooth device for media. */
    static boolean bluetooth(Context context) {
        for (AudioDeviceInfo device : context.getSystemService(AudioManager.class)
                .getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (device.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) {
                return true;
            }
        }
        return false;
    }

    void release() {
        closed = true;
        encoder.close();
        if (camera != null) {
            camera.close();
        }
        if (reader != null) {
            reader.close();
        }
        if (record != null) {
            try {
                record.stop();
            } catch (IllegalStateException ignored) {
            }
            if (listener != null) {
                try {
                    listener.join(1000);
                } catch (InterruptedException ignored) {
                }
            }
            record.release();
        }
        if (track != null) {
            track.release();
        }
        thread.quitSafely();
    }
}
