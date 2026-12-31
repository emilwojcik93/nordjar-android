// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.preferences;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.preference.Preference;
import android.preference.TwoStatePreference;
import android.text.TextUtils;

import androidx.appcompat.app.AlertDialog;

import com.limelight.R;
import com.limelight.nativeapi.KnownCapabilities;
import com.limelight.nativeapi.NativeCapabilities;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.ui.StreamMenu;

import net.ihuprobe.stream.car.CarLink;
import net.ihuprobe.stream.car.CarSettings;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * NordJar: while the car switch is on, what the car cannot do, or what the screen "Car" sets instead, is off
 * and takes no touch. Nothing is stored: the values are there again when the switch is off.
 */
public final class CarSettingRules {
    /** Technologies that the car does not have (docs/PROTOCOL.md: H.264, 8 bit, 4:2:0, SDR, at most 60). */
    private static final String[] UNSUPPORTED = {
            "checkbox_enable_hdr", "simple_hdr", "hdr_calibration", "checkbox_hdr_max_brightness", "list_hdr_format",
            "list_rtx_hdr", "color_lut", "sharp_color", "checkbox_enable_sdr_10bit", "checkbox_vrr", "list_frame_generation",
            "checkbox_frame_warp", "checkbox_motion_cover", "checkbox_hdr_window_color_mode"};
    /** The screen "Car" has these. */
    private static final String[] REPLACED = {
            "video_format", // "Kodek"
            "list_resolution", "list_fps", "simple_smoothness", "simple_picture", "adaptive_quality_mode",
            "adaptive_quality_min_resolution", "adaptive_quality_min_fps", "audio_output_device", "list_audio_config"};
    /** Act on the decoder or the display of the phone, which the direct picture does not pass. */
    private static final String[] PHONE_PICTURE = {
            "upscaling_mode", "upscaling_sharpness", "frame_pacing", "checkbox_fractional_vsync", "checkbox_phase_lock",
            "checkbox_reduce_refresh_rate", "video_scaling", "video_alignment", "picture_position",
            "checkbox_vulkan_render", "list_direct_to_screen", "list_mtk_low_latency_mode",
            "list_low_latency_release_mode", "list_decoder_cpu_warmup", "gpu_driver",
            "list_hevc_low_latency_mode", "list_av1_low_latency_mode", "custom_decoder_flags"};
    /** Act on the sound output of the phone. */
    private static final String[] PHONE_SOUND = {
            "checkbox_spatial_sound", "checkbox_enable_audiofx", "checkbox_audio_passthrough",
            "list_audio_passthrough_format", "list_sound_buffer"};
    private static final String BITRATE = "seekbar_bitrate_kbps";

    /** How a row was before it was switched off here. */
    private static final class Before {
        CharSequence summary;
        boolean enabled;
        boolean persistent;
        boolean checked;
        String reason;
    }

    private static final Map<Preference, Before> off = new WeakHashMap<>();

    private CarSettingRules() {
    }

    /** Why the row is off (a string resource), or 0. */
    static int reason(Context context, String key) {
        if (!CarLink.isOn(context)) {
            return 0;
        }
        CarSettings car = new CarSettings(context);
        if (has(UNSUPPORTED, key)) {
            return R.string.car_unavailable;
        }
        if (has(REPLACED, key) || BITRATE.equals(key) && car.kbps() != 0) {
            return R.string.car_set_in_car;
        }
        if (has(PHONE_PICTURE, key) && car.direct()) {
            return R.string.car_phone_picture_only;
        }
        if (has(PHONE_SOUND, key) && CarSettings.CAR.equals(car.sound())) {
            return R.string.car_phone_sound_only;
        }
        return 0;
    }

    /** The rows of a computer's or a game's stream settings, and the main setting that each one stands for. */
    private static final String[][] HOST_ROWS = {
            {"resolution", "list_resolution"}, {"refresh", "list_fps"}, {"bitrate", BITRATE},
            {"hdr", "checkbox_enable_hdr"}, {"codec", "video_format"}, {"upscaling", "upscaling_mode"},
            {"sharpness", "upscaling_sharpness"}, {"hdr_format", "list_hdr_format"}, {"vrr", "checkbox_vrr"},
            {"pacing", "frame_pacing"}, {"yuv444", "sharp_color"}, {"frame_generation", "list_frame_generation"},
            {"vulkan_render", "checkbox_vulkan_render"}, {"rtx_hdr", "list_rtx_hdr"}};

    static void applyHost(HostStreamSettings.SettingsFragment fragment) {
        Context context = fragment.getActivity();
        for (String[] row : HOST_ROWS) {
            HostStreamRow host = fragment.setting(row[0]);
            int reason = reason(context, row[1]);
            if (host != null && reason != 0) {
                // Off because of the car, with the reason under the name.
                host.setEnabled(false);
                host.setChoice("—", context.getString(reason));
            }
        }
    }

    /** Why an entry of the menu of a stream does nothing while the picture is on the car (a string resource), or 0. */
    public static int menuReason(StreamMenu.Item item) {
        switch (item) {
            case COLOR_LUT:
            case FRAME_GENERATION:
            case DEVICE_FRAME_GENERATION:
            case GAME_FRAME_RATE:
                return R.string.car_unavailable;
            case AUTOMATIC_QUALITY:
            case RATE_CHANGE: // it also takes a frame rate
                return R.string.car_set_in_car;
            default:
                return 0;
        }
    }

    /** The keys of Nightjar's own questions in CarSettings. */
    public static final String OTHER_GAME = "qOtherGame";
    public static final String ELSEWHERE = "qElsewhere";
    public static final String DISCONNECT = "qDisconnect";
    public static final String CLOSE = "qClose";
    public static final String RUMBLE = "qRumble";

    /** True if a car is connected and the person chose that this question is answered by itself. */
    public static boolean goes(Context context, String key) {
        return CarLink.isOn(context) && CarLink.display(context) != null && new CarSettings(context).goes(key);
    }

    /**
     * The question about another game may answer itself only if no game is taken away from another device by it, or
     * the question about another device answers itself too. elsewhere: that game plays on another device now.
     */
    public static boolean goesOtherGame(Context context, boolean elsewhere) {
        return goes(context, OTHER_GAME) && (!elsewhere || goes(context, ELSEWHERE));
    }

    /** True if a host that knows sessions says that its game is being played now, so not by this idle screen. */
    public static boolean playsElsewhere(ComputerDetails pc) {
        return NativeCapabilities.offersContinueHere(KnownCapabilities.of(pc.uuid)) && pc.hasRunningGame()
                && !pc.sessionIdle;
    }

    public static <T extends Dialog> T answeredOtherGame(Context context, T dialog, boolean elsewhere) {
        return elsewhere && !goes(context, ELSEWHERE) ? dialog : answered(context, OTHER_GAME, dialog);
    }

    /** The dialog presses its own button as soon as it shows, if {@link #goes}. */
    public static <T extends Dialog> T answered(Context context, String key, T dialog, int button) {
        if (goes(context, key)) {
            dialog.setOnShowListener(shown -> ((AlertDialog) dialog).getButton(button).performClick());
        }
        return dialog;
    }

    public static <T extends Dialog> T answered(Context context, String key, T dialog) {
        return answered(context, key, dialog, DialogInterface.BUTTON_POSITIVE);
    }

    private static boolean has(String[] keys, String key) {
        for (String one : keys) {
            if (one.equals(key)) {
                return true;
            }
        }
        return false;
    }

    /** After the rows got their summaries: switches off, or gives back. */
    static void apply(StreamSettingsFragment fragment) {
        Context context = fragment.getActivity();
        for (String[] keys : new String[][] {UNSUPPORTED, REPLACED, PHONE_PICTURE, PHONE_SOUND, {BITRATE}}) {
            for (String key : keys) {
                Preference row = fragment.findPreference(key);
                if (row != null) {
                    apply(row, reason(context, key) == 0 ? null : context.getString(reason(context, key)));
                }
            }
        }
    }

    static void apply(Preference row, String reason) {
        Before before = off.get(row);
        if (reason == null) {
            if (before == null) {
                return;
            }
            off.remove(row);
            if (TextUtils.equals(row.getSummary(), before.reason)) {
                row.setSummary(before.summary);
            }
            row.setEnabled(before.enabled);
            row.setPersistent(before.persistent);
            if (row instanceof TwoStatePreference) {
                ((TwoStatePreference) row).setChecked(before.checked);
            }
            return;
        }
        if (before == null) {
            before = new Before();
            before.summary = row.getSummary();
            before.enabled = row.isEnabled();
            before.persistent = row.isPersistent();
            before.checked = row instanceof TwoStatePreference && ((TwoStatePreference) row).isChecked();
            off.put(row, before);
        }
        before.reason = reason;
        if (row instanceof TwoStatePreference) {
            row.setPersistent(false); // shows "off" and keeps the stored value
            ((TwoStatePreference) row).setChecked(false);
        }
        row.setEnabled(false);
        row.setSummary(reason);
    }
}
