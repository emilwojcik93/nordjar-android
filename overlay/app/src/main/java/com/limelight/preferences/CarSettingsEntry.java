// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.preferences;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.preference.PreferenceScreen;

import com.limelight.R;

import net.ihuprobe.stream.car.CarSettingsActivity;

/** NordJar: the way to the settings of the car from Nightjar's settings: a row on top of the list, and the search. */
final class CarSettingsEntry {
    /** The row on the screen "Car", its title, and more words that find it. */
    private static final int[][] ROWS = {
            {R.id.car_link, R.string.car_link, R.string.car_title},
            {R.id.car_size, R.string.car_resolution, R.string.car_group_picture},
            {R.id.car_fps, R.string.car_fps, R.string.car_group_picture},
            {R.id.car_kbps, R.string.car_bitrate, R.string.car_group_picture},
            {R.id.car_fit, R.string.car_fit, R.string.car_group_picture},
            {R.id.car_direct, R.string.car_path, R.string.car_group_picture},
            {R.id.car_codec, R.string.car_codec, R.string.car_codec_direct},
            {R.id.car_sound, R.string.car_sound_where, R.string.car_group_sound},
            {R.id.car_channels, R.string.car_channels, R.string.car_group_sound},
            {R.id.car_dolby, R.string.car_dolby, R.string.car_group_sound},
            {R.id.car_delay, R.string.car_delay, R.string.car_group_sound},
            {R.id.car_hush, R.string.car_hush, R.string.car_hush_note},
            {R.id.car_numbers, R.string.car_numbers_where, R.string.car_group_numbers},
            {R.id.car_numbers_phone, R.string.car_numbers_phone, R.string.car_group_numbers},
            {R.id.car_numbers_car, R.string.car_numbers_in_car, R.string.car_group_numbers},
            {R.id.car_metrics, R.string.car_metrics, R.string.car_metrics_note},
            {R.id.car_driving, R.string.car_driving, R.string.car_driving_note},
            {R.id.car_touch, R.string.car_touch, R.string.car_group_car},
            {R.id.car_forget, R.string.car_forget, R.string.car_group_car},
            {R.id.car_test, R.string.car_test, R.string.car_group_car},
            {R.id.car_ask_nothing, R.string.car_ask_nothing, R.string.car_ask_group},
            {R.id.car_if_unknown, R.string.car_if_unknown, R.string.car_ask_group},
            {R.id.car_after_crash, R.string.car_after_crash, R.string.car_ask_group},
            {R.id.car_new_car, R.string.car_new_car, R.string.car_ask_group},
            {R.id.car_log, R.string.car_dev_log, R.string.car_dev_group},
            {R.id.car_log_server, R.string.car_dev_server, R.string.car_dev_group},
            {R.id.car_log_token, R.string.car_dev_token, R.string.car_dev_group},
            {R.id.car_log_check, R.string.car_dev_check, R.string.car_dev_group},
    };

    private CarSettingsEntry() {
    }

    private static boolean television(Activity activity) {
        return (activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK)
                == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    /** The first row of the list of settings. */
    static void addTo(PreferenceScreen screen, Activity activity) {
        if (television(activity)) {
            return;
        }
        Preference row = new Preference(activity);
        row.setPersistent(false);
        row.setKey("ihu_car");
        row.setTitle(R.string.car_title);
        row.setSummary(R.string.car_entry_summary);
        row.setIcon(R.drawable.ic_car_notification);
        row.setLayoutResource(StreamSettingsChrome.sectionLayout(activity));
        row.setOrder(-10);
        row.setOnPreferenceClickListener(clicked -> open(activity, 0));
        screen.addPreference(row);
    }

    /** Adds what the search finds on the screen "Car"; says how many. */
    static int search(PreferenceScreen screen, Activity activity, String query) {
        if (query.isEmpty() || television(activity)) {
            return 0;
        }
        String car = activity.getString(R.string.car_title);
        PreferenceCategory results = null;
        int found = 0;
        for (int[] one : ROWS) {
            if (!SettingsSearch.matches(query, activity.getString(one[1]), activity.getString(one[2]), car)) {
                continue;
            }
            if (results == null) {
                results = new PreferenceCategory(activity);
                results.setTitle(car);
                screen.addPreference(results);
            }
            Preference row = new Preference(activity);
            row.setPersistent(false);
            row.setKey("ihu_car_" + one[0]);
            row.setTitle(one[1]);
            row.setOnPreferenceClickListener(clicked -> open(activity, one[0]));
            results.addPreference(row);
            found++;
        }
        return found;
    }

    private static boolean open(Activity activity, int row) {
        activity.startActivity(new Intent(activity, CarSettingsActivity.class).putExtra(CarSettingsActivity.EXTRA_ROW, row));
        return true;
    }
}
