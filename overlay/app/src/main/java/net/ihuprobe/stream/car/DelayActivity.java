// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.TypedValue;
import android.view.WindowManager;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.core.content.FileProvider;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.limelight.R;
import com.limelight.preferences.SubPage;
import com.limelight.ui.NightjarActivity;
import com.limelight.ui.TopAppBar;
import com.limelight.utils.UiHelper;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The screen "Delay measurement": runs {@link DelayRun} and shows what it found. */
public final class DelayActivity extends NightjarActivity {
    /** The time to hold the phone against the screen of the car. */
    private static final int HOLD = 8;
    private static final String[] RECOMMENDED = {"lowest", "compromise", "films"};

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, DelayResult> results = new LinkedHashMap<>();
    private TextView state;
    private ProgressBar progress;
    private TextView recommendation;
    private TextView table;
    private MaterialButton start;
    private MaterialButton again;
    private MaterialButton apply;
    private MaterialButton share;
    private DelayRun run;
    private DelayPhone phone;
    private int countdown;
    private boolean starting;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        UiHelper.setLocale(this);
        super.onCreate(savedInstanceState);
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        TextView how = text(rows, 16);
        how.setText(R.string.car_measure_how);
        start = button(rows, R.id.car_measure_start, R.string.car_measure_start, this::startOrStop);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        rows.addView(progress);
        state = text(rows, 14);
        state.setId(R.id.car_measure_state);
        state.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
        recommendation = text(rows, 14);
        recommendation.setId(R.id.car_measure_recommendation);
        apply = button(rows, R.id.car_measure_apply, R.string.car_measure_apply, this::chooseApply);
        share = button(rows, R.id.car_measure_share, R.string.car_measure_share, this::share);
        again = button(rows, R.id.car_measure_again, R.string.car_measure_again, this::askAgain);
        HorizontalScrollView wide = new HorizontalScrollView(this);
        table = new TextView(this);
        table.setId(R.id.car_measure_table);
        table.setTypeface(Typeface.MONOSPACE);
        table.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        table.setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, 0xFF808080));
        wide.addView(table);
        rows.addView(wide);
        TopAppBar.addScrollingBody(SubPage.alone(this, R.string.car_measure_title, this::finish), rows);
        UiHelper.notifyNewRootView(this);
        load();
        show();
    }

    @Override
    protected void onStop() {
        // The camera and the microphone are for this screen only while it is seen.
        stop();
        super.onStop();
    }

    private TextView text(LinearLayout rows, int sp) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, 0xFF808080));
        t.setPadding(0, 16, 0, 16);
        rows.addView(t);
        return t;
    }

    private MaterialButton button(LinearLayout rows, int id, int words, Runnable action) {
        MaterialButton b = new MaterialButton(this);
        b.setId(id);
        b.setText(words);
        b.setMinHeight(Math.round(48 * getResources().getDisplayMetrics().density));
        b.setOnClickListener(v -> action.run());
        rows.addView(b, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private boolean running() {
        return run != null || starting;
    }

    // ---- the run ----

    private void startOrStop() {
        if (running()) {
            stop();
            return;
        }
        List<String> missing = new ArrayList<>();
        for (String one : new String[] {Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}) {
            if (checkSelfPermission(one) != PackageManager.PERMISSION_GRANTED) {
                missing.add(one);
            }
        }
        if (!missing.isEmpty()) {
            new MaterialAlertDialogBuilder(this)
                    .setMessage(R.string.car_measure_why)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok,
                            (d, w) -> requestPermissions(missing.toArray(new String[0]), 1))
                    .show();
            return;
        }
        if (CarService.server == null || !CarService.displayCar) {
            state.setText(R.string.car_measure_no_car);
            return;
        }
        if (CarLink.screen() != null || CarService.test != null) {
            state.setText(R.string.car_measure_busy);
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        countdown = HOLD;
        starting = true;
        start.setText(R.string.car_measure_stop);
        hold.run();
    }

    private final Runnable hold = new Runnable() {
        @Override
        public void run() {
            if (countdown > 0) {
                state.setText(getString(R.string.car_measure_hold, countdown));
                countdown--;
                main.postDelayed(this, 1000);
                if (countdown == 0) {
                    buzz(200);
                }
            } else {
                begin();
            }
        }
    };

    private void begin() {
        CarServer server = CarService.server;
        CarSettings settings = new CarSettings(this);
        if (server == null) {
            ended("car");
            return;
        }
        try {
            phone = new DelayPhone(this, server);
        } catch (Exception e) {
            Journal.error("delay measurement: camera or microphone", e);
            ended("phone");
            return;
        }
        String net = CarService.link(server);
        // A case without any delay is measured again.
        Map<String, DelayResult> done = new LinkedHashMap<>(results);
        done.values().removeIf(r -> !r.video.measured() && !r.audio.measured());
        DelayRun next = new DelayRun(server, phone, settings.caps(), net == null ? "other" : net,
                DelayPhone.bluetooth(this), done, new DelayRun.Listener() {
                    @Override
                    public void step(int number, int total, int seconds, DelayCase c) {
                        main.post(() -> {
                            progress.setMax(total);
                            progress.setProgress(Math.max(0, number - 1));
                            state.setText(c == null ? getString(R.string.car_measure_checking)
                                    : getString(R.string.car_measure_step, number, total, c.words(),
                                            (seconds + 59) / 60)
                                    + (new CarSettings(DelayActivity.this).caps().probe ? ""
                                            : "\n" + getString(R.string.car_measure_no_switches)));
                        });
                    }

                    @Override
                    public void result(DelayResult r) {
                        main.post(() -> {
                            results.put(r.of.id(), r);
                            save();
                            show();
                        });
                    }

                    @Override
                    public void end(String why) {
                        main.post(() -> ended(why));
                    }
                });
        if (!CarLink.startDelay(this, next)) {
            ended("car");
            return;
        }
        run = next;
        show();
    }

    private void stop() {
        if (run == null && starting) {
            ended("stopped");
        } else if (run != null) {
            run.end();
        }
    }

    private void ended(String why) {
        countdown = 0;
        starting = false;
        main.removeCallbacks(hold);
        if (run != null && CarService.test == run) {
            CarLink.stopTest();
        }
        run = null;
        if (phone != null) {
            phone.release();
            phone = null;
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        start.setText(results.isEmpty() ? R.string.car_measure_start : R.string.car_measure_go_on);
        int[] words = {R.string.car_measure_done, R.string.car_measure_stopped, R.string.car_measure_no_flash,
                R.string.car_measure_no_click, R.string.car_measure_neither, R.string.car_measure_no_car,
                R.string.car_measure_phone, R.string.car_measure_link, R.string.car_measure_encoder};
        String[] reasons = {"done", "stopped", "flash", "click", "both", "car", "phone", "link", "encoder"};
        for (int i = 0; i < reasons.length; i++) {
            if (reasons[i].equals(why)) {
                state.setText(words[i]);
            }
        }
        if (why.equals("done")) {
            progress.setProgress(progress.getMax());
            Map<String, DelayResult> best = DelayResult.recommend(results.values());
            best.forEach((name, r) -> Journal.say("delay recommendation " + name + " " + r.of.id()));
            startActivity(new Intent(this, SupportedActivity.class));
        }
        buzz(why.equals("done") ? 800 : 400);
        show();
    }

    private void buzz(int ms) {
        Vibrator v = getSystemService(Vibrator.class);
        if (v != null) {
            v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        }
    }

    // ---- what was found ----

    private File file() {
        return new File(getFilesDir(), "delay-results.txt");
    }

    private void load() {
        try {
            if (file().exists()) {
                for (String line : Files.readAllLines(file().toPath())) {
                    DelayResult r = DelayResult.read(line);
                    if (r != null) {
                        results.put(r.of.id(), r);
                    }
                }
            }
        } catch (IOException e) {
            Journal.error("delay results", e);
        }
        start.setText(results.isEmpty() ? R.string.car_measure_start : R.string.car_measure_go_on);
    }

    private void save() {
        StringBuilder all = new StringBuilder();
        for (DelayResult r : results.values()) {
            all.append(r.line()).append('\n');
        }
        try {
            Files.write(file().toPath(), all.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Journal.error("delay results", e);
        }
    }

    private static String ms(DelayResult.Stat s) {
        return s.measured() ? Math.round(s.median) + "±" + Math.round(s.unc) : "—";
    }

    private String tableText() {
        if (results.isEmpty()) {
            return "";
        }
        StringBuilder t = new StringBuilder(getString(R.string.car_measure_columns)).append('\n');
        for (DelayResult r : DelayResult.table(results.values())) {
            t.append(String.format(getResources().getConfiguration().getLocales().get(0), "%s%-8s %-8s %-4s %-4s %s\n",
                    r.marked() ? "! " : "  ", ms(r.video), ms(r.audio),
                    r.lost < 0 ? "—" : Math.round(r.lost) + "%", r.gaps < 0 ? "—" : String.valueOf(r.gaps),
                    r.of.words()));
        }
        return t.toString();
    }

    private String name(String which) {
        return getString(which.equals("lowest") ? R.string.car_measure_lowest
                : which.equals("compromise") ? R.string.car_measure_compromise : R.string.car_measure_films);
    }

    private String recommendationText() {
        if (results.isEmpty()) {
            return "";
        }
        Map<String, DelayResult> best = DelayResult.recommend(results.values());
        StringBuilder t = new StringBuilder();
        if (best.isEmpty()) {
            t.append(getString(R.string.car_measure_none)).append('\n');
        }
        best.forEach((which, r) -> t.append(name(which)).append(": ").append(r.of.words()).append(" (")
                .append(ms(r.video)).append(" ms)\n"));
        DelayResult sound = DelayResult.sound(results.values());
        if (sound != null) {
            t.append(getString(R.string.car_measure_best_sound, ms(sound.audio), sound.of.buffer())).append('\n');
        }
        return t.append(getString(R.string.car_measure_honest)).toString();
    }

    private void show() {
        table.setText(tableText());
        recommendation.setText(recommendationText());
        apply.setEnabled(!running() && !DelayResult.recommend(results.values()).isEmpty());
        share.setEnabled(!results.isEmpty());
        again.setEnabled(!running() && !results.isEmpty());
    }

    private void askAgain() {
        new MaterialAlertDialogBuilder(this)
                .setMessage(R.string.car_measure_again_ask)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    results.clear();
                    save();
                    progress.setProgress(0);
                    state.setText("");
                    start.setText(R.string.car_measure_start);
                    show();
                })
                .show();
    }

    // ---- apply and share ----

    private void chooseApply() {
        Map<String, DelayResult> best = DelayResult.recommend(results.values());
        List<String> which = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (String one : RECOMMENDED) {
            if (best.containsKey(one)) {
                which.add(one);
                names.add(name(one) + ": " + best.get(one).of.words());
            }
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.car_measure_apply)
                .setItems(names.toArray(new String[0]), (d, i) -> preview(best.get(which.get(i))))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /** The old and the new values; nothing changes before "OK". */
    private void preview(DelayResult r) {
        CarSettings settings = new CarSettings(this);
        Map<String, Object> old = new LinkedHashMap<>();
        old.put("size", settings.size());
        old.put("rate", settings.fps());
        old.put("channels", settings.channels());
        old.put("soundDelay", settings.soundDelay());
        Map<String, Object> values = r.settings(settings.soundDelay());
        StringBuilder t = new StringBuilder();
        values.forEach((key, value) -> t.append(label(key)).append(": ").append(word(key, old.get(key)))
                .append(" → ").append(word(key, value)).append('\n'));
        t.append('\n').append(getString(R.string.car_measure_rate_kept, word("kbps", settings.kbps())));
        if (r.of.fps == 45) {
            t.append('\n').append(getString(R.string.car_measure_limits));
        }
        if (r.of.bufferMs > 0 && !(r.of.bufferMs == 10 && r.of.buffers == 4) || r.of.present > 0 || r.of.udp
                || !r.of.encoder.equals("base")) {
            t.append('\n').append(getString(R.string.car_measure_not_applied, r.of.words()));
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.car_measure_apply)
                .setMessage(t.toString())
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    android.content.SharedPreferences.Editor edit = settings.preferences().edit();
                    values.forEach((key, value) -> {
                        if (value instanceof Integer) {
                            edit.putInt(key, (Integer) value);
                        } else {
                            edit.putString(key, (String) value);
                        }
                    });
                    edit.apply();
                    Journal.say("delay: applied " + values);
                    state.setText(R.string.car_measure_applied);
                })
                .show();
    }

    private String label(String key) {
        return getString(key.equals("size") ? R.string.car_resolution : key.equals("rate") ? R.string.car_fps
                : key.equals("kbps") ? R.string.car_bitrate : key.equals("channels") ? R.string.car_channels
                : R.string.car_delay);
    }

    private String word(String key, Object value) {
        if (value.equals(0) || value.equals(CarSettings.AUTO)) {
            return getString(R.string.car_measure_auto);
        }
        return key.equals("kbps") ? (int) value / 1000.0 + " Mb/s" : key.equals("soundDelay") ? value + " ms"
                : String.valueOf(value);
    }

    /** The result file: what the numbers are, the recommendation, the table, one line for each case. */
    private String report() {
        CarSettings settings = new CarSettings(this);
        Caps caps = settings.caps();
        StringBuilder t = new StringBuilder("NordJar: ").append(getString(R.string.car_measure_title)).append('\n')
                .append(android.os.Build.MODEL).append(", car app ").append(caps.app).append("\n\n")
                .append(getString(R.string.car_measure_honest)).append("\n\n").append(recommendationText())
                .append("\n\n").append(tableText()).append('\n')
                .append("codec HEVC, AV1, VP9: no decoder in the unit: not measured\n")
                .append("codec MPEG-2, MPEG-4, VC-1: not measured with the phone (NordProbe alone does)\n")
                .append("encoder slices: not measured, Android has no key for it\n")
                .append("sound over Android Auto: not measured\n");
        boolean bluetooth = false;
        for (DelayResult r : results.values()) {
            bluetooth |= r.of.bluetooth;
        }
        if (!bluetooth) {
            t.append("sound over Bluetooth: not measured\n");
        }
        for (int[] size : Sizes.GAME) {
            if (caps.find(size[0], size[1]) == null) {
                t.append("size ").append(size[0]).append('x').append(size[1])
                        .append(": not measured, the car does not accept it\n");
            }
        }
        if (!caps.probe) {
            t.append("sound buffers, drawing variants, UDP: not measured, the car app has no switch\n");
        }
        t.append('\n');
        for (DelayResult r : results.values()) {
            t.append(r.line()).append('\n');
        }
        return t.toString();
    }

    private void share() {
        try {
            File folder = new File(getCacheDir(), "reports");     // the folder of the app's FileProvider
            Files.createDirectories(folder.toPath());
            File out = new File(folder, "nordjar-delay.txt");
            Files.write(out.toPath(), report().getBytes(StandardCharsets.UTF_8));
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".reports", out);
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, getString(R.string.car_measure_share)));
        } catch (IOException | RuntimeException e) {
            Journal.error("share of the delay results", e);
        }
    }
}
