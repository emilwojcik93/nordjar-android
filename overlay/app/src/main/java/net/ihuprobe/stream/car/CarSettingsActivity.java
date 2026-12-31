// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.limelight.R;
import com.limelight.preferences.SubPage;
import com.limelight.ui.NightjarActivity;
import com.limelight.ui.TopAppBar;
import com.limelight.utils.UiHelper;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The screen "Car": the state of the car and all settings of {@link CarSettings}. */
public final class CarSettingsActivity extends NightjarActivity {
    /** In the intent: the id of the row to show, for example {@code R.id.car_log}. */
    public static final String EXTRA_ROW = "ihu.row";

    /** More than 20 Mb/s is over the level of H.264 that the decoder of the car is told. */
    private static final int[] KBPS = {0, 5000, 8000, 12000, 16000, 20000};

    /** The preset of the row "Where": the game and the car's display in the car, the rest on the phone. */
    private static final String SPLIT = "split";
    private static final Set<String> SPLIT_CAR = new LinkedHashSet<>(Arrays.asList(CarStatistics.GAME, CarStatistics.DISPLAY));
    private static final Set<String> SPLIT_PHONE =
            new LinkedHashSet<>(Arrays.asList(CarStatistics.STREAM, CarStatistics.SOUND, CarStatistics.DELAY));

    private CarSettings settings;
    private LinearLayout rows;
    private TextView state;
    private MaterialSwitch link;
    private MaterialButton test;
    private boolean testing;
    private TextView logState;
    /** The answer of "Check the connection", empty before the first try. */
    private String logAnswer = "";
    /** Each puts the present value into its row. */
    private final List<Runnable> values = new ArrayList<>();

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            update();
            rows.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        UiHelper.setLocale(this);
        super.onCreate(savedInstanceState);
        settings = new CarSettings(this);
        rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        build();
        TopAppBar.addScrollingBody(SubPage.alone(this, R.string.car_title, this::finish), rows);
        UiHelper.notifyNewRootView(this);
        if (savedInstanceState == null) {
            show(getIntent().getIntExtra(EXTRA_ROW, 0));
        }
    }

    /** Scrolls to a row, a little below the top, and lights it up for a moment. */
    private void show(int id) {
        View row = id == 0 ? null : rows.findViewById(id);
        if (row != null) {
            rows.postDelayed(() -> {
                row.requestRectangleOnScreen(new android.graphics.Rect(0, -dp(96), row.getWidth(), row.getHeight() + dp(240)), true);
                row.setPressed(true);
                row.postDelayed(() -> row.setPressed(false), 900);
            }, 300);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        rows.removeCallbacks(tick);
        tick.run();
    }

    @Override
    protected void onPause() {
        rows.removeCallbacks(tick);
        if (testing) {
            testing = false;
            CarLink.stopTest();
        }
        super.onPause();
    }

    private void build() {
        state = text(14, false);
        state.setId(R.id.car_state);
        rows.addView(state);
        link = toggle(R.id.car_link, R.string.car_link, null, CarLink.isOn(this), checked -> CarLink.setOn(this, checked));

        group(R.string.car_group_picture);
        row(R.id.car_size, R.string.car_resolution, this::sizeValue, this::chooseSize);
        row(R.id.car_fps, R.string.car_fps, this::fpsValue, () -> choose(R.string.car_fps,
                new String[] {auto(plan().fps + " " + getString(R.string.car_per_second)), "60", "30"},
                new Integer[] {0, 60, 30}, settings.fps(), v -> edit().putInt("rate", v).apply()));
        Integer[] kbps = new Integer[KBPS.length];
        for (int i = 0; i < KBPS.length; i++) {
            kbps[i] = KBPS[i];
        }
        row(R.id.car_kbps, R.string.car_bitrate, () -> rate(settings.kbps()) + "\n" + mobileData(),
                () -> {
                    // Built now: what "auto" says depends on how the car is connected.
                    String[] rates = new String[KBPS.length];
                    for (int i = 0; i < KBPS.length; i++) {
                        rates[i] = rate(KBPS[i]);
                    }
                    choose(R.string.car_bitrate, rates, kbps, settings.kbps(), v -> edit().putInt("kbps", v).apply());
                });
        list(R.id.car_fit, R.string.car_fit, R.array.car_fit_names, new String[] {"whole", "some", "fill", "stretch"},
                settings::fit, v -> edit().putString("fit", v).apply());
        list(R.id.car_direct, R.string.car_path, R.array.car_path_names, new String[] {"direct", "phone"},
                () -> settings.direct() ? "direct" : "phone", v -> edit().putBoolean("direct", v.equals("direct")).apply());
        View codec = row(R.id.car_codec, R.string.car_codec, this::codecValue, this::chooseCodec);
        values.add(() -> {
            codec.setEnabled(!settings.direct());
            codec.setAlpha(settings.direct() ? 0.5f : 1f);
        });

        group(R.string.car_group_sound);
        list(R.id.car_sound, R.string.car_sound_where, R.array.car_sound_names,
                new String[] {CarSettings.CAR, CarSettings.PHONE}, settings::sound,
                v -> edit().putString("sound", v).apply());
        row(R.id.car_channels, R.string.car_channels, this::channelsValue, () -> choose(R.string.car_channels,
                new String[] {auto(channels(2)), "7.1", "5.1", channels(2)},
                new Integer[] {0, 8, 6, 2}, settings.channels(), v -> edit().putInt("channels", v).apply()));
        // The link carries only PCM, so the row is never one to choose; it says why.
        View dolby = row(R.id.car_dolby, R.string.car_dolby,
                () -> getString(settings.caps().ac3 ? R.string.car_dolby_no_link : R.string.car_dolby_no_car), null);
        dolby.setEnabled(false);
        dolby.setAlpha(0.5f);
        list(R.id.car_delay, R.string.car_delay, R.array.car_delay_names, new String[] {"40", "60", "100", "200"},
                () -> String.valueOf(settings.soundDelay()), v -> edit().putInt("soundDelay", Integer.parseInt(v)).apply());
        values.add(() -> {
            // In film mode the car plays by the times of the phone, which adds no sound delay.
            boolean unused = settings.even() && settings.caps().atLeast(Caps.EVEN_APP);
            LinearLayout delay = rows.findViewById(R.id.car_delay);
            delay.setEnabled(!unused);
            delay.setAlpha(unused ? 0.5f : 1f);
            if (unused) {
                ((TextView) delay.getChildAt(1)).setText(R.string.car_delay_even);
            }
        });
        toggle(R.id.car_hush, R.string.car_hush, getString(R.string.car_hush_note), settings.hush(),
                checked -> edit().putBoolean("hush", checked).apply());

        group(R.string.car_group_numbers);
        list(R.id.car_numbers, R.string.car_numbers_where, R.array.car_numbers_names,
                new String[] {CarSettings.AUTO, CarSettings.PHONE, CarSettings.CAR, CarSettings.BOTH, CarSettings.OFF, SPLIT},
                () -> isSplit() ? SPLIT : settings.statistics(), this::where);
        row(R.id.car_numbers_phone, R.string.car_numbers_phone, () -> groupNames(settings.phoneGroups()),
                () -> chooseGroups(R.string.car_numbers_phone, "phoneGroups", settings.phoneGroups()));
        row(R.id.car_numbers_car, R.string.car_numbers_in_car, this::carGroupsValue,
                () -> chooseGroups(R.string.car_numbers_in_car, "carGroups", settings.carGroups()));
        toggle(R.id.car_metrics, R.string.car_metrics, getString(R.string.car_metrics_note), settings.metrics(),
                checked -> edit().putBoolean("metrics", checked).apply());

        group(R.string.car_group_car);
        toggle(R.id.car_driving, R.string.car_driving, getString(R.string.car_driving_note), settings.driving(),
                this::driving);
        list(R.id.car_touch, R.string.car_touch, R.array.car_touch_names, new String[] {"touch", "mouse", CarSettings.OFF},
                settings::touch, v -> edit().putString("touch", v).apply());
        row(R.id.car_supported_open, R.string.car_supported_title, () -> getString(R.string.car_supported_note),
                () -> startActivity(new Intent(this, SupportedActivity.class)));
        row(R.id.car_forget, R.string.car_forget, () -> {
            int n = Cars.prefs(this).getAll().size();
            return n == 0 ? getString(R.string.car_forget_none) : getString(R.string.car_forget_count, n);
        }, this::forget);

        test = new MaterialButton(this);
        test.setId(R.id.car_test);
        test.setText(R.string.car_test);
        test.setMinHeight(dp(48));
        test.setOnClickListener(v -> {
            testing = !testing;
            if (testing) {
                CarLink.startTest(this);
            } else {
                CarLink.stopTest();
            }
            update();
        });
        rows.addView(test, wide());

        group(R.string.car_ask_group);
        row(R.id.car_ask_nothing, R.string.car_ask_nothing, this::askNothingValue, () -> choose(R.string.car_ask_nothing,
                getResources().getStringArray(R.array.car_ask_nothing_names), new Integer[] {6, 0}, settings.notAsked(),
                v -> settings.askNothing(v == 6)));
        View unknown = question(R.id.car_if_unknown, R.string.car_if_unknown, R.array.car_if_unknown_names, "ifUnknown",
                new String[] {CarSettings.ASK, CarSettings.PARKED}, settings::ifUnknown,
                () -> settings.driving() ? getString(R.string.car_if_unknown_driving) : "");
        values.add(() -> {
            unknown.setEnabled(!settings.driving());
            unknown.setAlpha(settings.driving() ? 0.5f : 1f);
        });
        question(R.id.car_after_crash, R.string.car_after_crash, R.array.car_after_crash_names, "afterCrash",
                new String[] {CarSettings.ASK, CarSettings.GO}, settings::afterCrash, () -> "");
        question(R.id.car_new_car, R.string.car_new_car, R.array.car_new_car_names, "newCar",
                new String[] {CarSettings.ASK, CarSettings.USB, CarSettings.ALWAYS}, settings::newCar,
                () -> settings.newCar().equals(CarSettings.ALWAYS) ? getString(R.string.car_new_car_note) : "");
        yesNo(R.id.car_q_other, R.string.car_q_other, R.array.car_q_other_names, CarSettings.OTHER_GAME);
        yesNo(R.id.car_q_elsewhere, R.string.car_q_elsewhere, R.array.car_q_elsewhere_names, CarSettings.ELSEWHERE);
        yesNo(R.id.car_q_disconnect, R.string.car_q_disconnect, R.array.car_q_disconnect_names, CarSettings.DISCONNECT);
        yesNo(R.id.car_q_close, R.string.car_q_close, R.array.car_q_close_names, CarSettings.CLOSE);
        yesNo(R.id.car_q_rumble, R.string.car_q_rumble, R.array.car_q_rumble_names, CarSettings.RUMBLE);
        TextView system = text(14, true);
        system.setText(R.string.car_ask_system);
        rows.addView(system);

        group(R.string.car_dev_group);
        toggle(R.id.car_log, R.string.car_dev_log, getString(R.string.car_dev_log_note), settings.remoteLog(),
                checked -> edit().putBoolean("remoteLog", checked).apply());
        row(R.id.car_log_server, R.string.car_dev_server, () -> settings.remoteLogServer().isEmpty()
                ? getString(R.string.car_dev_server_example) : settings.remoteLogServer(), this::enterServer);
        row(R.id.car_log_token, R.string.car_dev_token, () -> getString(settings.remoteLogToken().isEmpty()
                ? R.string.car_dev_token_none : R.string.car_dev_token_set), this::enterToken);
        row(R.id.car_log_check, R.string.car_dev_check, () -> logAnswer, this::checkLog);
        toggle(R.id.car_log_detail, R.string.car_dev_detail, getString(R.string.car_dev_detail_note),
                settings.detailedLog(), checked -> edit().putBoolean("detailedLog", checked).apply());
        row(R.id.car_log_copy, R.string.car_dev_copy, () -> getString(R.string.car_dev_copy_note), this::copyLog);
        row(R.id.car_measure_open, R.string.car_measure_title, () -> getString(R.string.car_measure_note),
                () -> startActivity(new Intent(this, DelayActivity.class)));
        logState = text(14, true);
        logState.setId(R.id.car_log_state);
        rows.addView(logState);
    }

    private void update() {
        boolean on = CarLink.isOn(this);
        if (link.isChecked() != on) {
            link.setChecked(on);
        }
        LinkNumbers n = CarLink.numbers();
        Caps caps = settings.caps();
        StringBuilder s = new StringBuilder(CarLink.state(this));
        if (!caps.app.isEmpty()) {
            s.append('\n').append(getString(R.string.car_app_version, caps.app));
        }
        if (n != null) {
            s.append('\n').append(getString(R.string.car_plays, n.pictures,
                    soundState(n.report), pictureState(n.report)));
            if (testing) {
                s.append('\n').append(CarStatistics.car(settings.carGroups(), n, planSize()));
            }
        }
        if (!s.toString().contentEquals(state.getText())) {
            state.setText(s);
        }
        boolean connected = n != null;
        test.setEnabled(connected || testing);
        test.setText(testing ? R.string.car_test_stop : R.string.car_test);
        for (Runnable value : values) {
            value.run();
        }
        String log = RemoteLog.state(this);
        logState.setVisibility(log == null ? View.GONE : View.VISIBLE);
        if (log != null && !log.contentEquals(logState.getText())) {
            logState.setText(log);
        }
    }

    private String soundState(Map<String, String> report) {
        return named(report.get("sound"), new String[] {"idle", "asking", "on", "refused", "taken", "hushed"},
                R.array.car_sound_states);
    }

    private String pictureState(Map<String, String> report) {
        return named(report.get("picture"), new String[] {"off", "on", "driving", "covered"}, R.array.car_picture_states);
    }

    private String named(String value, String[] known, int names) {
        for (int i = 0; i < known.length; i++) {
            if (known[i].equals(value)) {
                return getResources().getStringArray(names)[i];
            }
        }
        return "—";
    }

    /** "10 Mb/s is about 4.5 GB an hour", for the bit rate that a stream would have now. */
    private String mobileData() {
        int kbps = plan().kbps(settings.kbps(), CarLink.way(), CarLink.mobileData(this));
        return getString(R.string.car_data, megabits(kbps), megabits(Math.round(kbps * 3600f / 8 / 1000)));
    }

    /** 7500 as "7.5". */
    private String megabits(int kbps) {
        return new DecimalFormat("0.#", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(kbps / 1000.0);
    }

    private static String codecName(String codec) {
        return codec.equals("h265") ? "H.265" : codec.equals("av1") ? "AV1" : "H.264";
    }

    private String codecValue() {
        if (settings.direct()) {
            return "H.264\n" + getString(R.string.car_codec_direct);
        }
        String codec = settings.codec();
        StringBuilder value = new StringBuilder(codec.equals(CarSettings.AUTO)
                ? getString(R.string.car_codec_auto) : codecName(codec));
        value.append('\n').append(getString(R.string.car_codec_note));
        if (!CarSettings.hardwareDecoder(CarSettings.MediaFormats.H265)) {
            value.append('\n').append(getString(R.string.car_codec_no_decoder, "H.265"));
        }
        if (!CarSettings.hardwareDecoder(CarSettings.MediaFormats.AV1)) {
            value.append('\n').append(getString(R.string.car_codec_no_decoder, "AV1"));
        }
        return value.toString();
    }

    private void chooseCodec() {
        List<String> ids = new ArrayList<>();
        ids.add(CarSettings.AUTO);
        if (CarSettings.hardwareDecoder(CarSettings.MediaFormats.H265)) {
            ids.add("h265");
        }
        ids.add("h264");
        if (CarSettings.hardwareDecoder(CarSettings.MediaFormats.AV1)) {
            ids.add("av1");
        }
        String[] names = new String[ids.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = i == 0 ? getString(R.string.car_codec_auto) : codecName(ids.get(i));
        }
        choose(R.string.car_codec, names, ids.toArray(new String[0]), settings.codec(),
                v -> edit().putString("codec", v).apply());
    }

    private boolean isSplit() {
        return settings.statistics().equals(CarSettings.BOTH) && settings.carGroups().equals(SPLIT_CAR)
                && settings.phoneGroups().equals(SPLIT_PHONE);
    }

    private void where(String value) {
        if (value.equals(SPLIT)) {
            edit().putString("statistics", CarSettings.BOTH).putString("carGroups", String.join(",", SPLIT_CAR))
                    .putString("phoneGroups", String.join(",", SPLIT_PHONE)).apply();
        } else {
            edit().putString("statistics", value).apply();
        }
    }

    private String groupNames(Set<String> groups) {
        String[] names = getResources().getStringArray(R.array.car_group_names);
        List<String> chosen = new ArrayList<>();
        for (int i = 0; i < CarStatistics.GROUPS.length; i++) {
            if (groups.contains(CarStatistics.GROUPS[i])) {
                chosen.add(names[i]);
            }
        }
        return chosen.isEmpty() ? getString(R.string.car_numbers_none) : String.join(", ", chosen);
    }

    /** The names of the groups for the car, and under them what the car will show, with numbers that are made up. */
    private String carGroupsValue() {
        String names = groupNames(settings.carGroups());
        String example = CarStatistics.car(settings.carGroups(), new LinkNumbers(30, 12000, 0, 3, 8, 24, 0, 0,
                Text.read("shown=30\nskipped=0\ndecoder=10\nrtt=12\nsound=on\nsound_wait=60\nsound_gaps=0")), planSize());
        return example.isEmpty() ? names : names + "\n" + getString(R.string.car_numbers_example) + "\n" + example;
    }

    /** What a stream would be asked for now: without the sizes that the car has refused. */
    private Plan plan() {
        Plan plan = CarLink.plan(this);
        return plan != null ? plan : settings.plan();
    }

    private String planSize() {
        Plan plan = plan();
        return size(plan.width, plan.height);
    }

    private void chooseGroups(int title, String key, Set<String> now) {
        boolean[] checked = new boolean[CarStatistics.GROUPS.length];
        for (int i = 0; i < checked.length; i++) {
            checked[i] = now.contains(CarStatistics.GROUPS[i]);
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setMultiChoiceItems(R.array.car_group_names, checked, (dialog, which, on) -> checked[which] = on)
                .setNegativeButton(R.string.car_cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    Set<String> groups = new LinkedHashSet<>();
                    for (int i = 0; i < checked.length; i++) {
                        if (checked[i]) {
                            groups.add(CarStatistics.GROUPS[i]);
                        }
                    }
                    edit().putString(key, String.join(",", groups)).apply();
                    update();
                })
                .show();
    }

    private String auto(String now) {
        return getString(R.string.car_auto_now, now);
    }

    private static String size(int width, int height) {
        return width + "×" + height;
    }

    /** A size, and what it means: one point for one point, or how much of 896x1024 it has. */
    static String sizeName(Context context, int width, int height) {
        boolean exact = width == Sizes.EXACT[0] && height == Sizes.EXACT[1];
        int percent = Math.round(100f * width * height / (Sizes.GAME[0][0] * Sizes.GAME[0][1]));
        return size(width, height) + " (" + (exact ? context.getString(R.string.car_size_exact)
                : context.getString(R.string.car_size_percent, percent)) + ")";
    }

    private String sizeName(Caps.Size s) {
        String name = sizeName(this, s.width, s.height);
        return s.shown > 0 ? name + ", " + getString(R.string.car_shows_up_to, s.shown) : name;
    }

    private String sizeValue() {
        Plan plan = plan();
        String now = size(plan.width, plan.height) + ", " + plan.fps + " " + getString(R.string.car_per_second);
        int[] chosen = Caps.size(settings.size());
        Caps.Size s = chosen == null ? null : settings.caps().find(chosen[0], chosen[1]);
        if (s == null) {
            return auto(now);
        }
        return CarLink.refused(this, s.name())
                ? sizeName(s) + "\n" + getString(R.string.car_size_was_refused) : sizeName(s);
    }

    private void chooseSize() {
        Caps caps = settings.caps();
        String[] names = new String[caps.sizes.size() + 1];
        String[] ids = new String[names.length];
        Plan best = Plan.of(caps, CarSettings.AUTO, settings.fps(), settings.channels());       // not the size of now
        names[0] = auto(size(best.width, best.height) + ", " + best.fps + " " + getString(R.string.car_per_second));
        ids[0] = CarSettings.AUTO;
        for (int i = 0; i < caps.sizes.size(); i++) {
            ids[i + 1] = caps.sizes.get(i).name();
            names[i + 1] = sizeName(caps.sizes.get(i))
                    + (CarLink.refused(this, ids[i + 1]) ? "\n" + getString(R.string.car_size_was_refused) : "");
        }
        choose(R.string.car_resolution, names, ids, settings.size(), v -> {
            CarLink.tryAgain(this, v);          // chosen by hand: the car is asked once more
            edit().putString("size", v).apply();
        });
    }

    private String fpsValue() {
        Plan plan = plan();
        String value = settings.fps() == 0 ? auto(plan.fps + " " + getString(R.string.car_per_second))
                : plan.fps + " " + getString(R.string.car_per_second);
        Caps.Size s = settings.caps().find(plan.width, plan.height);
        return s != null && s.shown > 0 && s.shown < plan.fps
                ? value + "\n" + getString(R.string.car_showed_less, s.shown) : value;
    }

    private String rate(int kbps) {
        return kbps == 0 ? auto(megabits(plan().kbps(0, CarLink.way(), CarLink.mobileData(this))) + " Mb/s") : megabits(kbps) + " Mb/s";
    }

    private String channels(int n) {
        return n == 8 ? "7.1" : n == 6 ? "5.1" : "Stereo";
    }

    private String channelsValue() {
        Caps caps = settings.caps();
        String value = settings.channels() == 0 ? auto(channels(2)) : channels(settings.channels());
        return caps.soundChannels == 2 ? value + "\n" + getString(R.string.car_mixes_down) : value;
    }

    /** Off at once; on only after the person has read what it means. */
    private void driving(boolean checked) {
        if (!checked) {
            edit().putBoolean("driving", false).apply();
            return;
        }
        if (settings.driving()) {
            return;
        }
        MaterialSwitch toggle = rows.findViewById(R.id.car_driving);
        toggle.setChecked(false);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.car_driving_ask_title)
                .setMessage(R.string.car_driving_ask)
                .setNegativeButton(R.string.car_cancel, null)
                .setPositiveButton(R.string.car_driving_ask_yes, (dialog, which) -> {
                    edit().putBoolean("driving", true).apply();
                    toggle.setChecked(true);
                })
                .show();
    }

    private void forget() {
        SharedPreferences cars = Cars.prefs(this);
        List<String> keys = new ArrayList<>(cars.getAll().keySet());
        if (keys.isEmpty()) {
            return;
        }
        String[] names = new String[keys.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = String.valueOf(cars.getAll().get(keys.get(i)));
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.car_forget)
                .setItems(names, (dialog, which) -> {
                    cars.edit().remove(keys.get(which)).apply();
                    update();
                })
                .setNegativeButton(R.string.car_cancel, null)
                .show();
    }

    /** A question and its answer; "note" stands under the answer if it is not empty. */
    private View question(int id, int title, int namesArray, String key, String[] ids, Supplier<String> now,
            Supplier<String> note) {
        String[] names = getResources().getStringArray(namesArray);
        return row(id, title, () -> {
            String value = names[Math.max(0, Arrays.asList(ids).indexOf(now.get()))];
            return note.get().isEmpty() ? value : value + "\n" + note.get();
        }, () -> choose(title, names, ids, now.get(), v -> edit().putString(key, v).apply()));
    }

    private void yesNo(int id, int title, int namesArray, String key) {
        question(id, title, namesArray, key, new String[] {CarSettings.ASK, CarSettings.GO},
                () -> settings.goes(key) ? CarSettings.GO : CarSettings.ASK, () -> "");
    }

    private String askNothingValue() {
        int n = settings.notAsked();
        String[] names = getResources().getStringArray(R.array.car_ask_nothing_names);
        return (n == 6 ? names[0] : n == 0 ? names[1] : getString(R.string.car_ask_partly))
                + "\n" + getString(R.string.car_ask_nothing_note);
    }

    private void enterServer() {
        EditText field = field(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        field.setText(settings.remoteLogServer());
        field.setHint(R.string.car_dev_server_example);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.car_dev_server)
                .setView(field)
                .setNegativeButton(R.string.car_cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    String old = settings.remoteLogServer();
                    String server = field.getText().toString().replaceAll("\\s", "")
                            .replaceFirst("(?i)^https?://", "").replaceFirst("/+$", "");
                    // The token is for one server. Another address never gets it.
                    if (!old.isEmpty() && !old.equals(server)) {
                        SecretToken.write(settings.preferences(), "");
                    }
                    edit().putString("remoteLogServer", server).apply();
                    update();
                })
                .show();
    }

    private void copyLog() {
        new Thread(() -> {
            String log = Journal.text();
            runOnUiThread(() -> getSystemService(android.content.ClipboardManager.class)
                    .setPrimaryClip(android.content.ClipData.newPlainText("NordJar log", log)));
        }, "copy-log").start();
    }

    /** The field starts empty, so the stored token is never shown. No screenshot and no autofill while it is open. */
    private void enterToken() {
        EditText field = field(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setSaveEnabled(false);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        field.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.car_dev_token)
                .setView(field)
                .setNegativeButton(R.string.car_cancel, null)
                .setNeutralButton(R.string.car_dev_token_delete, (d, which) -> {
                    SecretToken.write(settings.preferences(), "");
                    update();
                })
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    String token = field.getText().toString().replaceAll("\\s", "");
                    if (!token.isEmpty()) {
                        SecretToken.write(settings.preferences(), token);
                        update();
                    }
                })
                .create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private EditText field(int type) {
        EditText field = new EditText(this);
        field.setId(R.id.car_log_field);
        field.setInputType(type);
        field.setSingleLine();
        field.setMinHeight(dp(48));
        return field;
    }

    private void checkLog() {
        logAnswer = getString(R.string.car_dev_checking);
        update();
        new Thread(() -> {
            String answer = RemoteLog.check(getApplicationContext());
            runOnUiThread(() -> {
                logAnswer = answer;
                update();
            });
        }, "live log check of the screen").start();
    }

    private SharedPreferences.Editor edit() {
        return settings.preferences().edit();
    }

    private <T> void choose(int title, String[] names, T[] ids, T now, Consumer<T> save) {
        int checked = -1;
        for (int i = 0; i < ids.length; i++) {
            if (ids[i].equals(now)) {
                checked = i;
            }
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setSingleChoiceItems(names, checked, (dialog, which) -> {
                    save.accept(ids[which]);
                    dialog.dismiss();
                    update();
                })
                .setNegativeButton(R.string.car_cancel, null)
                .show();
    }

    private void list(int id, int title, int namesArray, String[] ids, Supplier<String> now, Consumer<String> save) {
        String[] names = getResources().getStringArray(namesArray);
        row(id, title, () -> {
            for (int i = 0; i < ids.length; i++) {
                if (ids[i].equals(now.get())) {
                    return names[i];
                }
            }
            return now.get();
        }, () -> choose(title, names, ids, now.get(), save));
    }

    /** A title with its present value under it; the whole row is the target. */
    private View row(int id, int title, Supplier<String> value, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setId(id);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(0, dp(8), 0, dp(8));
        TextView head = text(16, false);
        head.setText(title);
        TextView under = text(14, true);
        row.addView(head);
        row.addView(under);
        row.setScreenReaderFocusable(true);
        if (action != null) {
            TypedValue ripple = new TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
            row.setBackgroundResource(ripple.resourceId);
            row.setFocusable(true);
            row.setOnClickListener(v -> action.run());
        }
        values.add(() -> {
            String now = value.get();
            if (!now.contentEquals(under.getText())) {
                under.setText(now);
            }
        });
        rows.addView(row, wide());
        return row;
    }

    /**
     * A switch over the whole row. Its colours are set here: on is a filled light track with a dark thumb, off is an
     * outlined dark track with a light thumb, so both can be read on a dark ground; the text says it too.
     */
    private MaterialSwitch toggle(int id, int title, String note, boolean checked, Consumer<Boolean> save) {
        MaterialSwitch s = new MaterialSwitch(this);
        s.setId(id);
        s.setMinHeight(dp(56));
        s.setPadding(0, dp(8), 0, dp(8));
        s.setSwitchPadding(dp(16));
        s.setTextSize(16);
        s.setTextColor(color(com.google.android.material.R.attr.colorOnSurface));
        int primary = color(androidx.appcompat.R.attr.colorPrimary);
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(states, new int[] {
                color(com.google.android.material.R.attr.colorOnPrimary), color(com.google.android.material.R.attr.colorOnSurface)}));
        s.setTrackTintList(new ColorStateList(states, new int[] {
                primary, color(com.google.android.material.R.attr.colorSurface)}));
        s.setTrackDecorationTintList(new ColorStateList(states, new int[] {
                primary, color(com.google.android.material.R.attr.colorOnSurfaceVariant)}));
        s.setTypeface(android.graphics.Typeface.DEFAULT);
        // The same look as the other rows: the title, and under it smaller and in the second colour the value.
        Runnable words = () -> {
            android.text.SpannableStringBuilder t = new android.text.SpannableStringBuilder(getString(title)).append('\n');
            int under = t.length();
            t.append(getString(s.isChecked() ? R.string.car_on : R.string.car_off)).append(note == null ? "" : ". " + note);
            t.setSpan(new android.text.style.RelativeSizeSpan(14f / 16), under, t.length(), 0);
            t.setSpan(new android.text.style.ForegroundColorSpan(color(
                    com.google.android.material.R.attr.colorOnSurfaceVariant)), under, t.length(), 0);
            s.setText(t);
        };
        s.setChecked(checked);
        words.run();
        s.setOnCheckedChangeListener((button, now) -> {
            words.run();
            save.accept(now);
        });
        rows.addView(s, wide());
        return s;
    }

    private void group(int title) {
        TextView t = text(14, false);
        t.setText(title);
        t.setTextColor(color(androidx.appcompat.R.attr.colorPrimary));
        t.setPadding(0, dp(24), 0, dp(4));
        t.setAccessibilityHeading(true);
        rows.addView(t);
    }

    private TextView text(int sp, boolean variant) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color(variant ? com.google.android.material.R.attr.colorOnSurfaceVariant
                : com.google.android.material.R.attr.colorOnSurface));
        return t;
    }

    private int color(int attribute) {
        return MaterialColors.getColor(this, attribute, 0xFF808080);
    }

    private static LinearLayout.LayoutParams wide() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }
}
