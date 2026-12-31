// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.preference.SwitchPreference;

import com.limelight.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class CarSettingRulesTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private final SharedPreferences car = context.getSharedPreferences("car", Context.MODE_PRIVATE);

    private void on(boolean on) {
        car.edit().putBoolean("on", on).apply();
    }

    @Test
    public void everythingComesBackWithoutTheCar() {
        on(false);
        assertEquals(0, CarSettingRules.reason(context, "checkbox_enable_hdr"));
        assertEquals(0, CarSettingRules.reason(context, "list_resolution"));
    }

    @Test
    public void whatTheCarCannotDoIsOff() {
        on(true);
        for (String key : new String[] {"checkbox_enable_hdr", "sharp_color", "checkbox_vrr",
                "checkbox_enable_sdr_10bit", "list_frame_generation", "checkbox_frame_warp"}) {
            assertEquals(key, R.string.car_unavailable, CarSettingRules.reason(context, key));
        }
        assertEquals(R.string.car_set_in_car, CarSettingRules.reason(context, "list_fps"));
        assertEquals(R.string.car_set_in_car, CarSettingRules.reason(context, "video_format"));
        assertEquals(R.string.car_set_in_car, CarSettingRules.reason(context, "audio_output_device"));
        assertEquals(0, CarSettingRules.reason(context, "checkbox_mute_audio"));
        assertEquals(0, CarSettingRules.reason(context, "seekbar_bitrate_kbps"));
        car.edit().putInt("kbps", 20000).apply();
        assertEquals(R.string.car_set_in_car, CarSettingRules.reason(context, "seekbar_bitrate_kbps"));
    }

    @Test
    public void settingsOfThePhoneActAgainOnTheOldWay() {
        on(true);
        assertEquals(R.string.car_phone_picture_only, CarSettingRules.reason(context, "frame_pacing"));
        assertEquals(R.string.car_phone_sound_only, CarSettingRules.reason(context, "list_sound_buffer"));
        assertEquals(R.string.car_phone_picture_only, CarSettingRules.reason(context, "list_hevc_low_latency_mode"));
        car.edit().putBoolean("direct", false).putString("sound", "phone").apply();
        assertEquals(0, CarSettingRules.reason(context, "list_hevc_low_latency_mode"));
        assertEquals(R.string.car_set_in_car, CarSettingRules.reason(context, "video_format"));
        assertEquals(R.string.car_unavailable, CarSettingRules.reason(context, "checkbox_enable_hdr"));
        assertEquals(0, CarSettingRules.reason(context, "frame_pacing"));
        assertEquals(0, CarSettingRules.reason(context, "list_sound_buffer"));
    }

    @Test
    public void theMenuOfAStreamSaysWhy() {
        assertEquals(R.string.car_unavailable, CarSettingRules.menuReason(com.limelight.ui.StreamMenu.Item.FRAME_GENERATION));
        assertEquals(R.string.car_set_in_car, CarSettingRules.menuReason(com.limelight.ui.StreamMenu.Item.AUTOMATIC_QUALITY));
        assertEquals(R.string.car_set_in_car, CarSettingRules.menuReason(com.limelight.ui.StreamMenu.Item.RATE_CHANGE));
        assertEquals(0, CarSettingRules.menuReason(com.limelight.ui.StreamMenu.Item.BITRATE));
    }

    @Test
    public void theSettingsOfAComputerSwitchItOff() {
        com.limelight.LeftOut.assumeIn("setting-rules");
        on(true);
        android.content.Intent intent = HostStreamSettings.intentForGame(context, "pc", "Gaming PC", "game", 7, "Racer");
        try (var screen = org.robolectric.Robolectric.buildActivity(HostStreamSettings.class, intent).setup()) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            HostStreamSettings.SettingsFragment page = (HostStreamSettings.SettingsFragment) screen.get()
                    .getFragmentManager().findFragmentById(R.id.host_profile_settings);
            android.preference.Preference hdr = page.findPreference("hdr");
            assertFalse(hdr.isEnabled());
            assertTrue(hdr.getSummary().toString().contains(context.getString(R.string.car_unavailable)));
        }
    }

    @Test
    public void aSwitchShowsOffAndKeepsItsValue() {
        SwitchPreference hdr = new SwitchPreference(context);
        hdr.setPersistent(false);
        hdr.setChecked(true);
        hdr.setSummary("about");
        CarSettingRules.apply(hdr, "no");
        assertFalse(hdr.isEnabled());
        assertFalse(hdr.isChecked());
        assertEquals("no", hdr.getSummary());
        CarSettingRules.apply(hdr, null);
        assertTrue(hdr.isEnabled());
        assertTrue(hdr.isChecked());
        assertEquals("about", hdr.getSummary());
    }

    @Test
    public void theSettingsScreenSwitchesItOff() {
        com.limelight.LeftOut.assumeIn("setting-rules");
        on(true);
        SharedPreferences stored = android.preference.PreferenceManager.getDefaultSharedPreferences(context);
        stored.edit().putBoolean("checkbox_frame_warp", true).commit();
        android.content.Intent intent = new android.content.Intent(context, StreamSettings.class)
                .putExtra(StreamSettings.EXTRA_SECTION, "video");
        try (var screen = org.robolectric.Robolectric.buildActivity(StreamSettings.class, intent).setup().visible()) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            StreamSettingsFragment page = (StreamSettingsFragment) screen.get().getFragmentManager()
                    .findFragmentById(R.id.stream_settings);
            SwitchPreference hdr = (SwitchPreference) page.findPreference("checkbox_frame_warp");
            assertFalse(hdr.isEnabled());
            assertFalse(hdr.isChecked());
            assertEquals(context.getString(R.string.car_unavailable), hdr.getSummary().toString());
            assertFalse(page.findPreference("list_fps").isEnabled());
            assertTrue(stored.getBoolean("checkbox_frame_warp", false));
        }
    }
}
