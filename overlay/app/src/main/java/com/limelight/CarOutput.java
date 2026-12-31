// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight;

import android.content.Context;
import android.graphics.Point;
import android.view.Display;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.limelight.nvstream.StreamConfiguration;
import com.limelight.nvstream.http.FecChoice;
import com.limelight.nvstream.http.HostCapabilities;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.CarSettingRules;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.preferences.StreamScreen;
import com.limelight.utils.NetworkGrace;
import com.limelight.utils.WiredLink;

import net.ihuprobe.stream.car.Again;
import net.ihuprobe.stream.car.CarCodec;
import net.ihuprobe.stream.car.CarGrace;
import net.ihuprobe.stream.car.CarLink;
import net.ihuprobe.stream.car.CarSettings;
import net.ihuprobe.stream.car.Fingers;
import net.ihuprobe.stream.car.Plan;


/** NordJar: what the stream screen does for the car. The changes of Nightjar's files call only this. */
final class CarOutput {
    /** The person chose an output other than the car in the menu "Video output": the car is not taken by itself. */
    private static final String EXTRA_DECLINED = "ihu.carDeclined";

    private static boolean allowed(Game game) {
        return !(game instanceof GameSplitSide) && !DualScreen.isSecond(game.getIntent())
                && !SplitScreen.isSide(game.getIntent()) && !game.getIntent().getBooleanExtra(EXTRA_DECLINED, false);
    }

    /** How long the PC needs to end a session, after the app has closed it. */
    private static final long SETTLE_MS = 3000;

    /**
     * On the thread that starts the next stream after a change of the video output: waits until the PC has ended the
     * old session. Without this the PC ended the new stream 0.4 s after its start (measured).
     */
    static void settle(Game game, boolean outputChange) {
        if (outputChange && CarLink.isOn(game)) {
            android.os.SystemClock.sleep(SETTLE_MS);
        }
    }

    /** In a stream's intent: it was started by an output change; the number says how often it was started again. */
    private static final String EXTRA_AGAIN = "ihu.outputAgain";
    /** In an intent that is being made: keep the number. */
    private static final String EXTRA_AGAIN_NOW = "ihu.outputAgainNow";
    /** When the stream of this screen connected; 0 before. */
    private static long connectedAt;

    static void connected() {
        connectedAt = android.os.SystemClock.elapsedRealtime();
        if (screen != null && screenGame != null) {
            CarSettings settings = new CarSettings(screenGame);
            boolean sound = CarSettings.CAR.equals(settings.sound()) && !screenGame.prefConfig.muteAudio;
            int format = !settings.direct() && screenGame.decoderRenderer != null
                    ? screenGame.decoderRenderer.getActiveVideoFormat() : MoonBridge.VIDEO_FORMAT_H264;
            String codec = (format & MoonBridge.VIDEO_FORMAT_MASK_H265) != 0 ? "h265"
                    : (format & MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0 ? "av1" : "h264";
            CarLink.streamConnected(screen, codec, screenGame.prefConfig.bitrate, sound ? plan.channels : 0);
            host(screenGame, settings);
        }
    }

    /**
     * Keeps what the computer can do, for the page "Supported here", and says in the log why the computer was not told
     * of a wireless way: Nightjar sends that only if both are true. No address and no name.
     */
    private static void host(Game game, CarSettings settings) {
        HostCapabilities caps = game.conn == null || game.conn.getHostDetails() == null ? null
                : game.conn.getHostDetails().caps;
        if (caps == null || !caps.isKnown()) {
            return;
        }
        String version = caps.hostVersion() == null ? "" : caps.hostVersion();
        settings.keepHost("fec=" + bit(caps.has(HostCapabilities.Feature.CLIENT_FEC))
                + "\nbitrate=" + bit(caps.isRubylight() || caps.has(HostCapabilities.Feature.RUNTIME_BITRATE))
                + "\nroaming=" + bit(caps.isRubylight() && !version.matches("[012]\\..*"))
                + "\nscale=" + bit(caps.has(HostCapabilities.Feature.VIRTUAL_DISPLAY))
                + "\nrtx=" + bit(caps.offersEnhancement(HostCapabilities.RTX_VIDEO)) + "\n");
        boolean hint = caps.supportsClientWirelessHint();
        String address = game.getIntent().getStringExtra(Game.EXTRA_HOST);
        android.content.Context context = game.getApplicationContext();
        if (address != null) {
            new Thread(() -> {      // the address is looked up
                boolean wireless = WiredLink.hintsToward(context, address).wireless;
                LimeLog.info("clientWireless: " + (hint && wireless ? "sent" : "not sent:"
                        + (hint ? "" : " the computer does not offer the hint;")
                        + (wireless ? "" : " the route to the computer shows no Wi-Fi or mobile data (a VPN may hide it)")));
            }, "car-route").start();
        }
    }

    private static int bit(boolean yes) {
        return yes ? 1 : 0;
    }

    /**
     * What a car stream needs on a bad network: automatic error correction and 30 s of patience in a gap, unless the
     * person chose something else. Only for this stream: Nightjar's own settings stay.
     */
    static void network(Context context, PreferenceConfiguration config) {
        CarSettings car = new CarSettings(context);
        if (car.fec() != null) {
            config.fecChoice = FecChoice.fromPreference(car.fec());
        } else if (FecChoice.HOST.equals(config.fecChoice)) {
            config.fecChoice = FecChoice.AUTO;
        }
        if (car.grace() != null) {
            config.networkGraceSeconds = NetworkGrace.parseSeconds(car.grace());
        } else if (config.networkGraceSeconds == 0) {
            config.networkGraceSeconds = 30;
        }
        CarGrace.set(config.networkGraceSeconds);
    }

    /** A new start that waits for the app to come to the front. */
    private static Runnable later;

    /**
     * Starts the stream again. False if the app is not in front (a dark screen): Nightjar would end the old connection
     * and start no new one.
     */
    static boolean restart(Game game) {
        if (!game.foreground || game.isFinishing() || game.isDestroyed()) {
            return false;
        }
        CarLink.ending("car", 0);
        game.outputSwitchPending = true;    // the next start waits until the PC has ended this one
        game.streamRecovery.reconnectStream();
        return true;
    }

    // ---- a car that is a display ----

    /** The most the car's decoder takes (H.264 level 4). */
    private static final int MOST_KBPS = 20000;

    /** The stream that goes to the car, and its game. */
    private static CarLink.Screen screen;
    private static Game screenGame;
    private static Plan plan;
    private static boolean direct;
    /** The rate that the stream was asked for, and the one that the person chose (0: none). */
    private static int asked;
    private static int chosen;
    /** The stream screen is not in front and the stream goes on. */
    private static boolean away;

    /**
     * True for a direct stream to a car that is a display: the picture is not on the phone, so a call, another app or
     * a dark screen must not end it.
     */
    static boolean keeps(Game game) {
        return displayStream(game) && direct && CarLink.isDisplayCar() && !game.isFinishing() && !game.isDestroyed();
    }

    /** At the stop of the stream screen: true if nothing is to be stopped. */
    static boolean stopped(Game game) {
        away = keeps(game);
        if (away) {
            LimeLog.info("The app is not in front: the direct stream to the car goes on");
        }
        return away;
    }

    static void resumed() {
        away = false;
        if (later != null) {
            // After the rest of the resume.
            new android.os.Handler(android.os.Looper.getMainLooper()).post(later);
            later = null;
        }
    }

    private static boolean displayStream(Game game) {
        return screenGame == game && screen != null;
    }

    /** The stream of this game has ended. */
    static void ended(Game game) {
        if (displayStream(game)) {
            CarLink.streamEnded(screen);
            later = null;
            screen = null;
            screenGame = null;
        }
    }

    /** The stream of this game has failed; the car shows it. */
    static void failed(Game game, int errorCode) {
        // Not an error if the person or the app itself ends the attempt.
        boolean own = game.exiting || game.isFinishing() || game.hostExitRequested || game.connectionStopThread != null;
        if (displayStream(game) && !own) {
            CarLink.ending("network", errorCode);
            CarLink.streamFailed(game.getApplicationContext(), screen, errorCode);
        }
    }

    /**
     * Who ended a stream that did not fail. After "Leave" the screen is already finishing when the computer's answer
     * comes, so that is the person too.
     */
    static String endedBy(Game game) {
        return game.hostExitRequested || game.exiting || game.isFinishing() ? "person" : "computer";
    }

    /** The stream has started and its end is not an error. */
    static void terminated(Game game, int errorCode) {
        if (errorCode != MoonBridge.ML_ERROR_GRACEFUL_TERMINATION && !game.hostExitRequested) {
            failed(game, errorCode);
        } else if (displayStream(game)) {
            CarLink.ending(endedBy(game), errorCode);
        }
        ended(game);
    }

    /**
     * The settings of the stream for a car that is a display: only what the car can show and play, whatever is
     * stored. HDR, 10 bit, 4:4:4, PyroWave, more than 60 pictures a second and a variable rate are off. codec: as of
     * CarCodec; H.265 and AV1 only where the phone decodes and encodes again. way: as of CarLink.way().
     */
    static void apply(PreferenceConfiguration config, Plan plan, int kbps, String codec, String way,
            boolean mobile) {
        config.width = plan.width;
        config.height = plan.height;
        config.fps = plan.fps;
        config.launchRefreshRateX100 = 0;
        config.vrr = false;
        config.enableHdr = false;
        config.enableSdr10Bit = false;
        config.enableYuv444 = false;
        config.packed444 = false;
        config.videoFormat = codec.equals("h265") ? PreferenceConfiguration.FormatOption.FORCE_HEVC
                : codec.equals("av1") ? PreferenceConfiguration.FormatOption.FORCE_AV1
                : PreferenceConfiguration.FormatOption.FORCE_H264;
        config.frameWarp = false;
        config.motionCover = false;
        config.audioPassthrough = false;
        config.audioConfiguration = channels(plan.channels);
        if (kbps > 0) {
            config.automaticBitrate = false;    // a chosen rate is the most
        }
        // "Lower bitrate" of Nightjar stays as the person has it: on a bad network the rate goes down from this one.
        config.bitrate = Math.min(plan.kbps(kbps, way, mobile), MOST_KBPS);
        // That would change the size of the picture, and the car's decoder has one size.
        config.adaptiveQualityMode = com.limelight.nvstream.AdaptiveQualityController.Mode.OFF;
    }

    static MoonBridge.AudioConfiguration channels(int channels) {
        return channels >= 8 ? MoonBridge.AUDIO_CONFIGURATION_71_SURROUND
                : channels >= 6 ? MoonBridge.AUDIO_CONFIGURATION_51_SURROUND : MoonBridge.AUDIO_CONFIGURATION_STEREO;
    }

    /** The formats that the computer may choose from: always 8 bit 4:2:0, and H.264 if it has no other. */
    static int formats(PreferenceConfiguration.FormatOption chosen) {
        return MoonBridge.VIDEO_FORMAT_H264
                | (chosen == PreferenceConfiguration.FormatOption.FORCE_HEVC ? MoonBridge.VIDEO_FORMAT_H265 : 0)
                | (chosen == PreferenceConfiguration.FormatOption.FORCE_AV1 ? MoonBridge.VIDEO_FORMAT_AV1_MAIN8 : 0);
    }

    /**
     * The width, height or format of the picture for the menu of a stream. Only the decoder of the phone tells them to
     * Nightjar, and it does not run while the picture goes straight to the car. While one of them is 0, the menu says
     * "Stream starting".
     */
    static int forMenu(Game game, int phone, int asked) {
        return phone == 0 && onCar(game) && videoStarted() ? asked : phone;
    }

    /** True while the stream of this screen is on the car. */
    static boolean onCar(Game game) {
        return game.externalPresentation != null && CarLink.isCar(game.externalPresentation.getDisplay());
    }

    /** The highest bit rate in kbit/s that may be asked: the car's decoder takes no more. */
    static int mostKbps(boolean car, int most) {
        return car ? Math.min(most, MOST_KBPS) : most;
    }

    /** True if the dialog for the bit rate and the frame rate must stay shut: the car has one rate and one size. */
    static boolean rateIsTheCars(Game game) {
        if (!onCar(game)) {
            return false;
        }
        Toast.makeText(game, R.string.car_set_in_car, Toast.LENGTH_LONG).show();
        return true;
    }

    /** In the car, a question that the person answered before answers itself. */
    static androidx.appcompat.app.AlertDialog answered(Game game, String key, androidx.appcompat.app.AlertDialog dialog) {
        return onCar(game) ? CarSettingRules.answered(game, key, dialog) : dialog;
    }

    /** True if an entry of the menu of a stream does nothing with the car. It says why. */
    static boolean refused(Game game, com.limelight.ui.StreamMenu.Item item) {
        int reason = onCar(game) ? CarSettingRules.menuReason(item) : 0;
        if (reason != 0) {
            Toast.makeText(game, reason, Toast.LENGTH_LONG).show();
        }
        return reason != 0;
    }

    /** The list "Video output", with a line that says which entry is the car. */
    static void videoOutput(Game game) {
        if (CarLink.display(game) != null) {
            game.messages.alert(R.string.car_video_output, Toast.LENGTH_LONG);
        }
        game.videoOutput.showVideoOutputDialog();
    }

    /** The overlay of Nightjar does not show on the car: says where the numbers are. */
    static void overlayElsewhere(Game game, boolean shown) {
        if (shown && onCar(game)) {
            game.messages.alert(R.string.car_overlay_elsewhere, Toast.LENGTH_LONG);
        }
    }

    /** True while an on-screen controller or a keyboard (of the phone, of a PC, or its overlay) is up. */
    static boolean controlsUp(Game game) {
        return game.onscreenControlsShown() || game.keyboardInput != null
                && (game.keyboardInput.isPcKeyboardVisible() || game.keyboardInput.isKeyboardOverlayVisible()
                || game.keyboardInput.isSystemKeyboardVisible());
    }

    /** The request to the computer, after Nightjar has made it from its own settings. */
    static StreamConfiguration.Builder request(Game game, StreamConfiguration.Builder builder) {
        if (!displayStream(game) || game.app.isSmallStreamInputOnly()) {
            return builder;
        }
        // No measured start: it could take more than the rate above.
        return builder.setMeasuredStart(false).setResolution(plan.width, plan.height)
                .setRefreshRate(plan.fps).setLaunchRefreshRate(plan.fps).setLaunchRefreshRateX100(0)
                .setClientRefreshRateX100(plan.fps * 100).setScreenRateX100(0)
                .setSupportedVideoFormats(formats(game.prefConfig.videoFormat)).setSdr10Bit(false).setPacked444(false)
                .setSharpColor(false, false).setVrr(false).setColorRange(MoonBridge.COLOR_RANGE_LIMITED)
                .setAudioConfiguration(channels(plan.channels)).setSpatialSound(false, "auto", false)
                .setMovedPicture(false, false).setImageEnhancements(false, false).setHdrStaticOnly(false)
                .setHdrCalibration(null).setDisplayLuminance(null).setOtherScreen(null);
    }

    /** The outputs of the stream: for a car that is a display its own picture (if direct) and sound. */
    static GameConnection.Renderers renderers(Game game, GameConnection.Renderers own) {
        if (!displayStream(game) || game.app.isSmallStreamInputOnly()) {
            return own;
        }
        CarSettings settings = new CarSettings(game);
        boolean sound = CarSettings.CAR.equals(settings.sound()) && !game.prefConfig.muteAudio;
        return new GameConnection.Renderers(sound ? CarLink.sound() : own.audio,
                settings.direct() ? CarLink.picture(game.prefConfig.bitrate) : own.video);
    }

    /** True once a picture of the computer went to the car: Nightjar's decoder has seen none. */
    static boolean videoStarted() {
        return CarLink.pictureCame();
    }

    private static CarLink.Screen screen(Game game) {
        return new CarLink.Screen() {
            @Override
            public void touch(int phase, int finger, float x, float y) {
                if (game.conn == null) {
                    return;
                }
                byte type = phase == Fingers.DOWN ? MoonBridge.LI_TOUCH_EVENT_DOWN
                        : phase == Fingers.MOVED ? MoonBridge.LI_TOUCH_EVENT_MOVE
                        : phase == Fingers.UP ? MoonBridge.LI_TOUCH_EVENT_UP : MoonBridge.LI_TOUCH_EVENT_CANCEL;
                float pressure = phase == Fingers.DOWN || phase == Fingers.MOVED ? 1 : 0;
                game.conn.sendTouchEvent(type, finger, x, y, pressure, 0, 0, MoonBridge.LI_ROT_UNKNOWN);
            }

            @Override
            public void mouse(int x, int y, int width, int height) {
                if (game.conn != null) {
                    game.conn.sendMousePosition((short) x, (short) y, (short) width, (short) height);
                }
            }

            @Override
            public void button(boolean down) {
                if (game.conn == null) {
                    return;
                }
                if (down) {
                    game.conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
                } else {
                    game.conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
                }
            }

            /** The picture of a direct stream has one rate from its start: another way needs a new start. */
            @Override
            public void newStart() {
                // Behind a dark screen the running stream and its rate stay.
                if (direct && connectedAt != 0 && plan.otherRate(asked, chosen, CarLink.way(), CarLink.mobileData(game))
                        && restart(game)) {
                    LimeLog.info("The way to the car needs another bit rate: the stream starts again");
                }
            }

            @Override
            public boolean phoneTaken() {
                return controlsUp(game);
            }

            @Override
            public boolean silent() {
                return game.lifecycle.callSilencesSound();
            }

            /** As at a stop of the screen that was not held back. */
            @Override
            public void orphaned() {
                if (away && !game.isFinishing() && !game.isDestroyed()) {
                    away = false;
                    game.streamConnection.playerLeft();
                    com.limelight.ui.UiSoundscape.resumeAfterStream(game);
                    com.limelight.preferences.LinkGate.release(game, game);
                    game.lifecycle.onStopAfterLinkGate();
                }
            }

            @Override
            public long[] counts() {
                return game.decoderRenderer == null ? null : game.decoderRenderer.carCounts();
            }

            @Override
            public void cannot(String size, String next) {
                Runnable again = () -> {
                    if (restart(game)) {
                        Toast.makeText(game, game.getString(R.string.car_size_refused, size, next), Toast.LENGTH_LONG)
                                .show();
                    }
                };
                if (game.foreground) {
                    again.run();
                } else {
                    later = again;      // the car has no picture: as soon as the app is in front
                }
            }

            @Override
            public boolean gone() {
                return game.isDestroyed();
            }
        };
    }

    /** The intent of the next stream is made: remember whether an output change starts it. */
    static void next(Game game, android.content.Intent retry, boolean outputChange) {
        if (!outputChange || !CarLink.isOn(game)) {
            retry.removeExtra(EXTRA_AGAIN);
        } else if (!retry.getBooleanExtra(EXTRA_AGAIN_NOW, false)) {
            retry.putExtra(EXTRA_AGAIN, 0);
        }
        retry.removeExtra(EXTRA_AGAIN_NOW);
    }

    /** A stream that was started again never replaces another app on the PC. */
    static boolean startedAgain(Game game) {
        return game.getIntent().getIntExtra(EXTRA_AGAIN, 0) > 0;
    }

    /**
     * The stream has ended. True if it starts again by itself: then the caller shows nothing. The old session is
     * only left; the PC is never told to quit its app.
     */
    static boolean again(Game game, int errorCode, boolean exitRequested) {
        int done = game.getIntent().getIntExtra(EXTRA_AGAIN, -1);
        long since = connectedAt == 0 ? -1 : android.os.SystemClock.elapsedRealtime() - connectedAt;
        boolean byPc = errorCode == MoonBridge.ML_ERROR_GRACEFUL_TERMINATION && !exitRequested;
        if (!CarLink.isOn(game) || !Again.again(byPc, done >= 0, done, since) || !game.foreground) {
            return false;
        }
        LimeLog.info("The PC ended the stream " + since + " ms after its start: starting it again, try " + (done + 1));
        game.getIntent().putExtra(EXTRA_AGAIN, done + 1).putExtra(EXTRA_AGAIN_NOW, true);
        game.outputSwitchPending = true; // the next start waits, and says nothing about a changed session
        game.streamRecovery.startAgain(game.getString(R.string.car_connecting_again));
        return true;
    }

    /** Before the settings of a stream are read: with a car there, its display is the video output. */
    static void choose(Game game) {
        connectedAt = 0;
        if (CarLink.isDisplayCar()) {
            if (CarLink.plan(game) == null) {
                return;                             // the car shows no size at all
            }
            CarLink.fit(game);
        }
        Display car = CarLink.display(game);
        if (car == null || !allowed(game)) {
            return;
        }
        game.getIntent().putExtra(GameVideoOutput.EXTRA_OUTPUT_DISPLAY, car.getDisplayId());
        StreamScreen.putForOutputDisplay(game, car, game.getIntent());
    }

    /** A display appeared during a stream: true if it is the car, which then is the chosen output. */
    static void appeared(Game game, int displayId) {
        Display car = CarLink.display(game);
        if (car != null && car.getDisplayId() == displayId && allowed(game)) {
            game.getIntent().putExtra(GameVideoOutput.EXTRA_OUTPUT_DISPLAY, displayId);
        }
    }

    /** The person chose an output in the menu. Any choice but the car keeps the car from being taken. */
    static void chosen(Game game, Display display) {
        game.getIntent().putExtra(EXTRA_DECLINED, !CarLink.isCar(display));
    }

    /** The same, for the id of the chosen display. */
    static void chosen(Game game, int displayId) {
        chosen(game, game.getSystemService(android.hardware.display.DisplayManager.class).getDisplay(displayId));
    }

    /**
     * The size of a display, as Display.getRealSize gives it. For the car it is taken from the display's mode:
     * the stream screen asks for landscape, and on a phone held upright Android then turns what getRealSize
     * says, also for the car's display (the PC was asked for 856x748 instead of 748x856).
     */
    static void realSize(Display display, Point size) {
        Plan planned = screen != null && CarLink.isCar(display) ? plan : null;
        if (planned != null) {
            size.set(planned.width, planned.height);    // the display may still have the size of before
        } else if (CarLink.isCar(display)) {
            Display.Mode mode = display.getMode();
            size.set(mode.getPhysicalWidth(), mode.getPhysicalHeight());
        } else {
            display.getRealSize(size);
        }
    }

    /**
     * The car is not a "native resolution" for Nightjar: PreferenceResolution.nativeResolution always gives the
     * larger side first, and would turn 748x856 again. Its size comes from realSize.
     */
    static boolean is(Display display) {
        return CarLink.isCar(display);
    }

    /** After the settings are read: the preset "car screen" sets the size and the rate for this stream only. */
    static void size(Game game) {
        Display display = game.videoOutput.getVideoDisplay();
        screen = null;
        screenGame = null;
        away = false;
        later = null;
        CarGrace.set(-1);
        if (CarLink.isCar(display) && CarLink.isDisplayCar() && !game.app.isSmallStreamInputOnly()) {
            plan = CarLink.plan(game);
            if (plan != null) {
                CarSettings settings = new CarSettings(game);
                String codec = CarCodec.pick(settings.codec(), settings.direct(),
                        CarSettings.hardwareDecoder(CarSettings.MediaFormats.H265),
                        CarSettings.hardwareDecoder(CarSettings.MediaFormats.AV1));
                // A rate set with the slider of a stream stays over a new start.
                chosen = game.sessionManualBitrate > 0 ? game.sessionManualBitrate : settings.kbps();
                apply(game.prefConfig, plan, chosen, codec, CarLink.way(), CarLink.mobileData(game));
                asked = game.prefConfig.bitrate;
                network(game, game.prefConfig);
                settings.keepPcId(game.getIntent().getStringExtra(Game.EXTRA_PC_UUID));
                screen = screen(game);
                screenGame = game;
                direct = settings.direct();
                CarLink.streamBegins(game.getApplicationContext(), screen, plan.width, plan.height, plan.fps,
                        settings.direct());
                LimeLog.info("Car display: " + plan.width + "x" + plan.height + " at " + plan.fps + " fps, "
                        + plan.channels + " channels, direct " + settings.direct() + ", codec " + codec);
            }
            return;
        }
        if (!CarLink.isCar(display)) {
            return;
        }
        Point size = new Point();
        realSize(display, size);
        game.prefConfig.width = size.x;
        game.prefConfig.height = size.y;
        game.prefConfig.fps = CarLink.streamFps(game);
        game.prefConfig.vrr = false;
        game.prefConfig.launchRefreshRateX100 = 0;
        LimeLog.info("Car screen preset: " + size.x + "x" + size.y + " at " + game.prefConfig.fps + " fps");
    }

    /** The person switched the on-screen controller on in this stream. */
    private static final String EXTRA_PAD = "ihu.padWanted";

    /**
     * Nightjar hides the on-screen controller while a real one is connected, and always on the PC's desktop. That is
     * right for a setting from before. But who switches it on during a stream in the car wants to see it now.
     */
    static void wantsPad(Game game, boolean on) {
        game.getIntent().putExtra(EXTRA_PAD, on);
        if (game.controllerHandler != null) {
            game.controllerHandler.carPad.taken(on);
        }
    }

    static boolean padWanted(Game game) {
        android.app.Presentation out = game.externalPresentation;     // the vibration asks from another thread
        return game.prefConfig.onscreenController && out != null && CarLink.isCar(out.getDisplay())
                && game.getIntent().getBooleanExtra(EXTRA_PAD, false);
    }

    /**
     * On the phone, while the picture is on the car: the on-screen controller, the keyboard and the menu in one
     * touch. The buttons take no focus, so a real keyboard or controller never presses them.
     */
    static void buttons(Game game, Display display, TextView hint) {
        if (!CarLink.isCar(display)) {
            return;
        }
        hint.setText(R.string.car_touchpad);
        float dp = game.getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(game);
        row.addView(button(game, dp, R.string.car_button_pad,
                () -> pad(game, !game.onscreenControlsShown())));
        row.addView(button(game, dp, R.string.car_button_keyboard,
                () -> game.keyboardInput.toggleKeyboard(game.keyboardInput.isSystemKeyboardVisible())));
        row.addView(button(game, dp, R.string.car_button_menu, game::showStreamMenu));
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        place.topMargin = Math.round(ROW_TOP_DP * dp);
        ((ViewGroup) hint.getParent()).addView(row, place);
        row.getViewTreeObserver().addOnGlobalLayoutListener(() -> arrange(game, row, dp));
        row.setElevation(24 * dp);
    }

    /**
     * The row of buttons: below LB and RB of the on-screen controller (they end 166 dp from the top), and above the
     * sticks, the D-pad and the numbers, upright and sideways.
     */
    static final int ROW_TOP_DP = 174;
    /** Sideways, a keyboard takes the middle: then the row is at the top. */
    static final int ROW_TOP_KEYBOARD_DP = 8;
    static final int BUTTON_DP = 48;
    /** While the on-screen controller or a keyboard is up. */
    static final int BUTTON_SMALL_DP = 40;

    private static void arrange(Game game, LinearLayout row, float dp) {
        boolean keyboard = game.keyboardInput != null && (game.keyboardInput.isPcKeyboardVisible()
                || game.keyboardInput.isKeyboardOverlayVisible() || game.keyboardInput.isSystemKeyboardVisible());
        boolean sideways = game.getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        int top = Math.round((keyboard && sideways ? ROW_TOP_KEYBOARD_DP : ROW_TOP_DP) * dp);
        int height = Math.round((controlsUp(game) ? BUTTON_SMALL_DP : BUTTON_DP) * dp);
        FrameLayout.LayoutParams place = (FrameLayout.LayoutParams) row.getLayoutParams();
        if (place.topMargin != top) {
            place.topMargin = top;
            row.setLayoutParams(place);
        }
        for (int i = 0; i < row.getChildCount(); i++) {
            TextView b = (TextView) row.getChildAt(i);
            if (b.getMinHeight() != height) {
                b.setMinHeight(height);
                b.setMinimumHeight(height);
            }
        }
    }

    /** Nightjar's own switch does nothing until the PC takes input, some seconds after the start. A touch before that counts too. */
    private static void pad(Game game, boolean on) {
        if (game.conn != null && game.conn.canSendInput()) {
            game.touchInput.setOnscreenControlsEnabled(on);
            return;
        }
        game.prefConfig.onscreenController = on;
        wantsPad(game, on);
        if (on) {
            game.showOnscreenController();
        } else {
            game.hideOnscreenControllers();
        }
    }

    private static TextView button(Game game, float dp, int text, Runnable action) {
        TextView b = new TextView(game);
        b.setText(text);
        b.setTextColor(0xFFE8E8EC);
        b.setTextSize(15);
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(Math.round(96 * dp));
        b.setMinHeight(Math.round(BUTTON_DP * dp));
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(0xCC24242A);
        shape.setCornerRadius(12 * dp);
        b.setBackground(shape);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        place.setMargins(Math.round(4 * dp), 0, Math.round(4 * dp), 0);
        b.setLayoutParams(place);
        b.setFocusable(false);
        b.setOnClickListener(v -> action.run());
        return b;
    }
}
