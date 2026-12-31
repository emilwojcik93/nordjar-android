// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.view.Display;

import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.ui.StreamPresentation;

import net.ihuprobe.stream.car.Caps;
import net.ihuprobe.stream.car.Plan;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDisplayManager;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class CarOutputTest {
    /** What the choice in the menu "Video output" leaves in the stream's intent. */
    private static boolean declined(Display chosen) {
        Game game = Robolectric.buildActivity(Game.class, new Intent()).get();
        CarOutput.chosen(game, chosen);
        return game.getIntent().getBooleanExtra("ihu.carDeclined", false);
    }

    private static Display add(String name) {
        int id = ShadowDisplayManager.addDisplay("w800dp-h900dp", name);
        return RuntimeEnvironment.getApplication().getSystemService(DisplayManager.class).getDisplay(id);
    }

    @Test
    public void onlyTheCarOrNoChoiceLeavesTheCarToBeTaken() {
        assertEquals(true, declined(null));                  // "this device"
        assertEquals(true, declined(add("HDMI Screen")));    // another external display
        assertEquals(false, declined(add("Volvo Sensus")));
    }

    @Test
    public void duringAStreamToTheCarNoMoreThanItTakesIsAsked() {
        assertEquals(20000, CarOutput.mostKbps(true, 150000));
        assertEquals(8000, CarOutput.mostKbps(true, 8000));
        assertEquals(150000, CarOutput.mostKbps(false, 150000));
    }

    /** With the car switch off an output change does nothing that Nightjar does not do. */
    @Test
    public void withoutTheSwitchNoStreamIsStartedAgain() {
        Game game = Robolectric.buildActivity(Game.class, new Intent()).get();
        Intent retry = new Intent();
        CarOutput.next(game, retry, true);
        assertEquals(false, retry.hasExtra("ihu.outputAgain"));
        long begin = System.nanoTime();
        CarOutput.settle(game, true);
        assertEquals(true, System.nanoTime() - begin < 1_000_000_000L);
        assertEquals(false, CarOutput.again(game, MoonBridge.ML_ERROR_GRACEFUL_TERMINATION, false));
    }

    /** The phone's screen is off: a new start would not come, so the running stream stays. */
    @Test
    public void behindADarkScreenTheStreamIsNotStartedAgain() {
        Game game = Robolectric.buildActivity(Game.class, new Intent()).get();
        assertEquals(false, CarOutput.restart(game));
        assertEquals(false, game.outputSwitchPending);
    }

    /** "Leave" finishes the screen, then the computer ends the stream: the person did that. */
    @Test
    public void afterLeaveTheStreamWasEndedByThePerson() {
        Game game = Robolectric.buildActivity(Game.class, new Intent()).get();
        assertEquals("computer", CarOutput.endedBy(game));
        game.finish();
        assertEquals("person", CarOutput.endedBy(game));
    }

    /** A car stream gets its error correction and patience; Nightjar's own settings stay as they are. */
    @Test
    @SuppressWarnings("deprecation")
    public void theCarStreamAloneGetsMorePatience() {
        android.content.Context app = RuntimeEnvironment.getApplication();
        PreferenceConfiguration config = PreferenceConfiguration.readPreferences(app);
        CarOutput.network(app, config);
        assertEquals("auto 30", config.fecChoice.wireValue + " " + config.networkGraceSeconds);
        assertEquals(30, net.ihuprobe.stream.car.CarGrace.or(0));
        assertEquals(false, "30".equals(android.preference.PreferenceManager.getDefaultSharedPreferences(app)
                .getString("list_network_grace", "0")));
        new net.ihuprobe.stream.car.CarSettings(app).preferences().edit().putString("grace", "0")
                .putString("fec", "host").apply();
        config = PreferenceConfiguration.readPreferences(app);
        CarOutput.network(app, config);
        assertEquals("host 0", config.fecChoice.wireValue + " " + config.networkGraceSeconds);
    }

    /** The menu says "Stream starting" while the width or the format is 0. The phone's decoder tells neither of them. */
    @Test
    public void theMenuKnowsThePictureOnTheCar() throws Exception {
        Game game = Robolectric.buildActivity(Game.class, new Intent()).get();
        assertEquals("no car", 0, CarOutput.forMenu(game, 0, 748));
        game.externalPresentation = new StreamPresentation(game, add("Volvo Sensus"));
        assertEquals("no picture yet", 0, CarOutput.forMenu(game, 0, 748));
        try {
            carPictures(1);
            assertEquals(748, CarOutput.forMenu(game, 0, 748));
            assertEquals("the phone knows better", 1080, CarOutput.forMenu(game, 1080, 748));
        } finally {
            carPictures(0);
            game.externalPresentation = null;
        }
    }

    /** The car link as it is after so many pictures; 0: without a stream. */
    private static void carPictures(long count) throws Exception {
        Class<?> type = Class.forName("net.ihuprobe.stream.car.CarPicture");
        java.lang.reflect.Constructor<?> make = type.getDeclaredConstructors()[0];
        make.setAccessible(true);
        Object picture = make.newInstance(null, 6000, (java.util.function.LongSupplier) () -> 0);
        java.lang.reflect.Field pictures = type.getDeclaredField("pictures");
        pictures.setAccessible(true);
        pictures.setLong(picture, count);
        java.lang.reflect.Field now = Class.forName("net.ihuprobe.stream.car.CarService").getDeclaredField("picture");
        now.setAccessible(true);
        now.set(null, count == 0 ? null : picture);
    }

    /** What an older version or the person stored has no effect on a stream to a car that is a display. */
    @Test
    public void onlyWhatTheCarCanShowAndPlayIsAskedFor() {
        PreferenceConfiguration config = PreferenceConfiguration.readPreferences(RuntimeEnvironment.getApplication());
        config.enableHdr = true;
        config.enableSdr10Bit = true;
        config.enableYuv444 = true;
        config.packed444 = true;
        config.videoFormat = PreferenceConfiguration.FormatOption.FORCE_PYROWAVE;
        config.fps = 120;
        config.vrr = true;
        config.frameWarp = true;
        config.motionCover = true;
        config.audioPassthrough = true;
        config.bitrate = 150000;
        config.automaticBitrate = false;
        Plan plan = Plan.of(Caps.read("sizes=896x1024\nshown=896x1024:31\nsound_channels=6"), "auto", 60, 0);

        CarOutput.apply(config, plan, 0, "h264", "usb", false);

        assertEquals("896x1024 at 60", config.width + "x" + config.height + " at " + config.fps);
        assertEquals(false, config.enableHdr || config.enableSdr10Bit || config.enableYuv444 || config.packed444
                || config.vrr || config.frameWarp || config.motionCover || config.audioPassthrough);
        assertEquals(PreferenceConfiguration.FormatOption.FORCE_H264, config.videoFormat);
        assertEquals(MoonBridge.AUDIO_CONFIGURATION_STEREO, config.audioConfiguration);
        assertEquals(16500, config.bitrate);                 // no chosen rate: what fits 896x1024 at 60
        CarOutput.apply(config, plan, 0, "h264", "hotspot", false);
        assertEquals(6000, config.bitrate);                  // no chosen rate over the hotspot
        CarOutput.apply(config, plan, 8000, "h264", "hotspot", false);
        assertEquals(8000, config.bitrate);                  // a chosen rate stays
        CarOutput.apply(config, plan, 0, "h264", "usb", true);
        assertEquals(6000, config.bitrate);                  // mobile data, whatever the way
        config.keepBitrate = false;
        CarOutput.apply(config, plan, 8000, "h264", "hotspot", true);
        assertEquals(8000, config.bitrate);
        assertEquals(false, config.keepBitrate);             // a chosen rate is the most; it may still go down
        assertEquals(com.limelight.nvstream.AdaptiveQualityController.Mode.OFF, config.adaptiveQualityMode);

        CarOutput.apply(config, plan, 8000, "h264", "usb", false);
        assertEquals(8000, config.bitrate);

        CarOutput.apply(config, plan, 8000, "h265", "usb", false);
        assertEquals(PreferenceConfiguration.FormatOption.FORCE_HEVC, config.videoFormat);
        assertEquals(MoonBridge.VIDEO_FORMAT_H264 | MoonBridge.VIDEO_FORMAT_H265, CarOutput.formats(config.videoFormat));
        CarOutput.apply(config, plan, 8000, "av1", "usb", false);
        assertEquals(MoonBridge.VIDEO_FORMAT_H264 | MoonBridge.VIDEO_FORMAT_AV1_MAIN8,
                CarOutput.formats(config.videoFormat));
        assertEquals(false, config.enableHdr || config.enableSdr10Bit || config.enableYuv444);
    }
}
