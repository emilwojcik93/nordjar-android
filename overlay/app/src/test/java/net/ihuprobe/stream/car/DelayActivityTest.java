// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Looper;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.limelight.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.nio.file.Files;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class DelayActivityTest {
    private Application app;

    @Before
    public void results() throws Exception {
        app = RuntimeEnvironment.getApplication();
        new CarSettings(app).preferences().edit().clear().apply();
        DelayResult r = new DelayResult();
        r.of.fps = 60;
        r.shown = 60;       // a case counts only if the car showed its pictures
        r.video = new DelayResult.Stat(92, 101, 8, 9);
        r.audio = new DelayResult.Stat(140, 150, 8, 3);
        r.lost = 0;
        r.gaps = 0;
        Files.write(app.getFilesDir().toPath().resolve("delay-results.txt"), (r.line() + "\n").getBytes("UTF-8"));
    }

    private static DelayActivity screen() {
        DelayActivity a = Robolectric.buildActivity(DelayActivity.class).setup().get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return a;
    }

    private static String words(DelayActivity a, int id) {
        return ((TextView) a.findViewById(id)).getText().toString();
    }

    private static void click(DelayActivity a, int id) {
        a.findViewById(id).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private static AlertDialog dialog() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    @Test
    public void keptResultsAreShownAndTheRunCanGoOn() {
        DelayActivity a = screen();
        assertEquals("Go on", words(a, R.id.car_measure_start));
        assertTrue(words(a, R.id.car_measure_table).contains("896x1024@60"));
        assertTrue(words(a, R.id.car_measure_recommendation).contains("Lowest delay"));
        assertTrue(words(a, R.id.car_measure_recommendation).contains("The time of the computer and of the internet is not in them"));
    }

    @Test
    public void thePermissionsAreAskedWithAReason() {
        DelayActivity a = screen();
        click(a, R.id.car_measure_start);
        assertTrue(((TextView) dialog().findViewById(android.R.id.message)).getText().toString().contains("camera"));
    }

    @Test
    public void withoutACarItSaysSo() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO);
        DelayActivity a = screen();
        click(a, R.id.car_measure_start);
        assertTrue(words(a, R.id.car_measure_state).startsWith("No car"));
    }

    @Test
    public void nothingIsAppliedBeforeOk() {
        DelayActivity a = screen();
        click(a, R.id.car_measure_apply);
        Shadows.shadowOf(dialog().getListView()).performItemClick(0);
        String preview = ((TextView) dialog().findViewById(android.R.id.message)).getText().toString();
        assertTrue(preview, preview.contains("automatic → 896x1024"));
        assertTrue(preview, preview.contains("Bit rate: stays as it is"));
        assertEquals(CarSettings.AUTO, new CarSettings(app).size());
        dialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("896x1024", new CarSettings(app).size());
        assertEquals(60, new CarSettings(app).fps());
        assertEquals(0, new CarSettings(app).kbps());           // the test does not measure the mobile network
    }

    @Test
    public void theResultFileGoesToTheShareSheet() {
        DelayActivity a = screen();
        click(a, R.id.car_measure_share);
        Intent chooser = Shadows.shadowOf(a).getNextStartedActivity();
        assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
        Intent send = chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertEquals("text/plain", send.getType());
        assertFalse(send.getParcelableExtra(Intent.EXTRA_STREAM) == null);
    }
}
