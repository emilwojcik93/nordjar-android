// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.TextView;

import com.limelight.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
@SuppressWarnings("deprecation")
public class SupportedActivityTest {
    private Application app;
    private CarSettings car;
    private SharedPreferences main;

    @Before
    public void clean() {
        app = RuntimeEnvironment.getApplication();
        car = new CarSettings(app);
        car.preferences().edit().clear().apply();
        main = PreferenceManager.getDefaultSharedPreferences(app);
        main.edit().clear().apply();
        app.getSharedPreferences("LowerBitrate", Context.MODE_PRIVATE).edit().clear().apply();
    }

    private static SupportedActivity screen() {
        SupportedActivity a = Robolectric.buildActivity(SupportedActivity.class).setup().get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return a;
    }

    private static TextView row(SupportedActivity a, String id) {
        return (TextView) a.findViewById(android.R.id.content).findViewWithTag(id);
    }

    private static void click(View v) {
        v.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    /** The choice of the PC of the last car stream wins over the global one, and "sooner" stays "sooner". */
    @Test
    public void lowerBitrateIsTheOneThatTheStreamUses() {
        car.keepPcId("pc1");
        SharedPreferences pc = app.getSharedPreferences("LowerBitrate", Context.MODE_PRIVATE);
        pc.edit().putString("pc1", "sooner").apply();
        main.edit().putString("lower_bitrate", "keep").apply();
        SupportedActivity a = screen();
        assertTrue(row(a, "lower").getText().toString().contains("Now: on"));
        click(row(a, "lower"));
        assertTrue(row(a, "lower").getText().toString().contains("Now: off"));
        click(row(a, "lower"));
        assertEquals("sooner", pc.getString("pc1", null));
        assertEquals("keep", main.getString("lower_bitrate", null));
    }

    @Test
    public void errorCorrectionAndPatienceAreOfTheCarAndARateHasOneDecimal() {
        car.preferences().edit().putInt("kbps", 7500).apply();
        SupportedActivity a = screen();
        assertTrue(row(a, "grace").getText().toString().contains("Now: 30 s"));
        assertTrue(row(a, "kbps").getText().toString().contains("7.5 Mb/s"));
        assertTrue("what differs stands out", bold(row(a, "kbps"), "Now"));
        assertTrue("what is as recommended does not", !bold(row(a, "grace"), "Now"));
        a.findViewById(R.id.car_supported_set).performClick();
        ((androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog())
                .getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, car.kbps());
        assertTrue(!main.contains("list_network_grace") || "0".equals(main.getString("list_network_grace", "0")));
    }

    /** The sound delay of an old profile goes back, and "automatic" says which size it gives. */
    @Test
    public void theButtonTakesAnOldSoundDelayBackAndNamesTheAutomaticSize() {
        car.preferences().edit().putInt("soundDelay", 200).putString("size", "896x1024").apply();
        car.keepCaps("app=0.8.8\nplace=748x856\nexact=good\nsizes=896x1024");
        SupportedActivity a = screen();
        assertTrue(row(a, "sound_delay").getText().toString().contains("Now: 200 ms · recommended: 60 ms"));
        assertTrue(row(a, "size").getText().toString().contains("automatic (748x856)"));
        a.findViewById(R.id.car_supported_set).performClick();
        ((androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog())
                .getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(60, car.soundDelay());
    }

    private static boolean bold(TextView row, String from) {
        Spanned text = (Spanned) row.getText();
        int at = text.toString().indexOf(from);
        return text.getSpans(at, at + 1, StyleSpan.class).length > 0;
    }
}
