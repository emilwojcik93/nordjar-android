// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.limelight.R;
import com.limelight.preferences.AutoBitrateChoice;
import com.limelight.preferences.SubPage;
import com.limelight.ui.NightjarActivity;
import com.limelight.ui.TopAppBar;
import com.limelight.utils.UiHelper;

import java.text.DecimalFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The page "Available here": {@link Techniques} with their settings. Some are settings of the car, the others are
 * Nightjar's own and so count for every stream of this phone.
 */
public final class SupportedActivity extends NightjarActivity {
    private LinearLayout rows;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        UiHelper.setLocale(this);
        super.onCreate(savedInstanceState);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        TopAppBar.addScrollingBody(SubPage.alone(this, R.string.car_supported_title, this::finish), rows);
        UiHelper.notifyNewRootView(this);
        build();
    }

    private CarSettings car() {
        return new CarSettings(this);
    }

    @SuppressWarnings("deprecation") // the same file as Nightjar's settings screen
    private SharedPreferences main() {
        return PreferenceManager.getDefaultSharedPreferences(this);
    }

    private List<Techniques.Item> items() {
        CarSettings car = car();
        SharedPreferences main = main();
        Map<String, String> now = new HashMap<>();
        now.put("size", car.size());
        now.put("fps", String.valueOf(car.fps()));
        now.put("kbps", String.valueOf(car.kbps()));
        now.put("even", car.even() ? "on" : "off");
        now.put("channels", String.valueOf(car.channels()));
        now.put("sound_delay", String.valueOf(car.soundDelay()));
        now.put("lower", "keep".equals(AutoBitrateChoice.forPc(this, car.pcId())) ? "off" : "on");
        now.put("fec", Techniques.ofCar(car.fec(), main.getString("list_fec_choice", "host"), "host", "auto"));
        now.put("grace", Techniques.ofCar(car.grace(), main.getString("list_network_grace", "0"), "0", "30"));
        now.put("roaming", main.getBoolean("checkbox_client_roaming", true) ? "on" : "off");
        now.put("scale", String.valueOf(main.getInt("seekbar_virtual_display_scale", 100)));
        now.put("rtx", main.getString("list_rtx_video", "host"));
        return Techniques.items(now, car.host(), car.caps());
    }

    private void set(String id, String value) {
        SharedPreferences.Editor car = car().preferences().edit();
        SharedPreferences.Editor main = main().edit();
        switch (id) {
            case "size": car.putString("size", value); break;
            case "fps": car.putInt("rate", Integer.parseInt(value)); break;
            case "kbps": car.putInt("kbps", Integer.parseInt(value)); break;
            case "even": car.putBoolean("even", value.equals("on")); break;
            case "channels": car.putInt("channels", Integer.parseInt(value)); break;
            case "sound_delay": car.putInt("soundDelay", Integer.parseInt(value)); break;
            case "lower": lower(value.equals("on")); break;
            case "fec": car.putString("fec", value); break;
            case "grace": car.putString("grace", value); break;
            case "roaming": main.putBoolean("checkbox_client_roaming", value.equals("on")); break;
            case "scale": main.putInt("seekbar_virtual_display_scale", Integer.parseInt(value)); break;
            case "rtx": main.putString("list_rtx_video", value); break;
            default: return;
        }
        car.apply();
        main.apply();
        Journal.say("supported here: " + id + "=" + value);
    }

    /**
     * Where the stream reads it: the choice of the computer of the last stream, if it has one, else Nightjar's global
     * one. "Sooner" comes back as "sooner".
     */
    private void lower(boolean on) {
        String pc = car().pcId();
        String before = AutoBitrateChoice.forPc(this, pc);
        if (!on && !before.equals(AutoBitrateChoice.KEEP)) {
            car().preferences().edit().putString("lowerWas", before).apply();
        }
        String choice = on ? car().preferences().getString("lowerWas", AutoBitrateChoice.PC) : AutoBitrateChoice.KEEP;
        SharedPreferences own = getSharedPreferences(AutoBitrateChoice.PC_STORE, MODE_PRIVATE);
        if (pc != null && own.contains(pc)) {
            // Not setForPc: it drops a choice that equals the global one, and the next one would change the global.
            own.edit().putString(pc, choice).apply();
        } else {
            main().edit().putString(AutoBitrateChoice.SETTINGS_KEY, choice).apply();
        }
    }

    private void build() {
        rows.removeAllViews();
        TextView note = text(14);
        note.setText(R.string.car_supported_delay_note);
        MaterialButton all = new MaterialButton(this);
        all.setId(R.id.car_supported_set);
        all.setText(R.string.car_supported_set);
        all.setMinHeight(Math.round(48 * getResources().getDisplayMetrics().density));
        all.setOnClickListener(v -> setRecommended());
        rows.addView(all, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        all.setEnabled(!Techniques.changes(items()).isEmpty());
        for (Techniques.Item item : items()) {
            row(item);
        }
    }

    private void row(Techniques.Item item) {
        String[] words = words(item.id);
        StringBuilder t = new StringBuilder(words[0]).append('\n').append(words[1]).append('\n')
                .append(getString(item.state == Techniques.State.HERE ? R.string.car_supported_here
                        : item.state == Techniques.State.NOT_HERE ? R.string.car_supported_not
                        : R.string.car_supported_unknown));
        if (item.choices != null) {
            t.append('\n').append(getString(R.string.car_supported_now, word(item.id, item.now),
                    word(item.id, item.recommended)));
        }
        SpannableString shown = new SpannableString(t);
        shown.setSpan(new StyleSpan(Typeface.BOLD), 0, words[0].length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (item.differs()) {       // the last line: seen at once
            int last = t.lastIndexOf("\n") + 1;
            shown.setSpan(new StyleSpan(Typeface.BOLD), last, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            shown.setSpan(new ForegroundColorSpan(MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary,
                    0xFFD01F49)), last, t.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        boolean toggle = item.choices != null && item.choices.length == 2 && item.choices[0].equals("on");
        View row;
        if (toggle) {
            MaterialSwitch s = new MaterialSwitch(this);
            s.setText(shown);
            s.setTextSize(16);
            s.setTypeface(Typeface.DEFAULT);        // only the name is bold, as in the other rows
            s.setChecked(item.now.equals("on"));
            s.setOnCheckedChangeListener((view, on) -> {
                set(item.id, on ? "on" : "off");
                rows.post(this::build);
            });
            row = s;
            rows.addView(s);
        } else {
            TextView v = text(16);
            v.setText(shown);
            if (item.choices != null) {
                v.setOnClickListener(view -> choose(item, words[0]));
            }
            row = v;
        }
        row.setTag(item.id);
        row.setPadding(0, 24, 0, 24);
        if (item.state == Techniques.State.NOT_HERE) {
            row.setEnabled(false);
            row.setAlpha(0.5f);
        }
    }

    private void choose(Techniques.Item item, String title) {
        String[] names = new String[item.choices.length];
        int checked = -1;
        for (int i = 0; i < names.length; i++) {
            names[i] = word(item.id, item.choices[i]);
            if (item.choices[i].equals(item.now)) {
                checked = i;
            }
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setSingleChoiceItems(names, checked, (d, i) -> {
                    set(item.id, item.choices[i]);
                    d.dismiss();
                    build();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** Shows what will change; nothing changes before "OK". */
    private void setRecommended() {
        List<Techniques.Item> items = items();
        Map<String, String> changes = Techniques.changes(items);
        StringBuilder t = new StringBuilder();
        for (Techniques.Item item : items) {
            if (item.differs()) {
                t.append(words(item.id)[0]).append(": ").append(word(item.id, item.now)).append(" → ")
                        .append(word(item.id, item.recommended)).append('\n');
            }
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.car_supported_set)
                .setMessage(t.toString())
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    changes.forEach(this::set);
                    build();
                })
                .show();
    }

    /** {name, one sentence what it does}. */
    private String[] words(String id) {
        String[] ids = {"size", "fps", "kbps", "lower", "fec", "grace", "roaming", "even", "scale", "rtx", "framegen",
                "channels", "codec", "hdr", "sound_delay"};
        return getResources().getStringArray(R.array.car_supported_items)[java.util.Arrays.asList(ids).indexOf(id)]
                .split("\\|", 2);
    }

    private String word(String id, String value) {
        if (value.equals("on") || value.equals("off")) {
            return getString(value.equals("on") ? R.string.car_supported_on : R.string.car_supported_off);
        }
        if (id.equals("size") && value.equals(CarSettings.AUTO)) {
            Plan best = Plan.of(car().caps(), CarSettings.AUTO, 0, 0);
            return getString(R.string.car_measure_auto) + " (" + best.width + "x" + best.height + ")";
        }
        if (value.equals(CarSettings.AUTO) || id.equals("kbps") && value.equals("0")) {
            return getString(R.string.car_measure_auto);
        }
        if (value.equals("host")) {
            return getString(R.string.car_supported_host);
        }
        switch (id) {
            case "size":
                int[] s = Caps.size(value);
                return s == null ? value : CarSettingsActivity.sizeName(this, s[0], s[1]);
            case "kbps": return new DecimalFormat("0.#").format(Integer.parseInt(value) / 1000.0) + " Mb/s";
            case "grace": return value.equals("0") ? "10 s" : value + " s";
            case "sound_delay": return value + " ms";
            case "scale": return value + " %";
            case "channels": return value.equals("2") ? "stereo" : value.equals("6") ? "5.1" : "7.1";
            default: return value;
        }
    }

    private TextView text(int sp) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, 0xFF808080));
        t.setPadding(0, 16, 0, 16);
        rows.addView(t);
        return t;
    }
}
