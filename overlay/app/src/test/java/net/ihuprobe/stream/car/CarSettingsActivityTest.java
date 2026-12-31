// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.DialogInterface;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.materialswitch.MaterialSwitch;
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

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class CarSettingsActivityTest {
    private static final String CAPS = "app=0.8.0\nplace=748x856\nsizes=896x1024,672x768,1280x720\nshown=896x1024:31\n"
            + "sound_channels=2\nsound_ac3=0\n";
    private CarSettings settings;

    @Before
    public void caps() throws Exception {
        javax.crypto.SecretKey secret = javax.crypto.KeyGenerator.getInstance("AES").generateKey();
        SecretToken.key = () -> secret;       // Robolectric has no Android Keystore
        settings = new CarSettings(RuntimeEnvironment.getApplication());
        settings.keepCaps(CAPS);
    }

    private static CarSettingsActivity screen() {
        CarSettingsActivity a = Robolectric.buildActivity(CarSettingsActivity.class).setup().get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return a;
    }

    private static String words(View view) {
        if (view instanceof TextView) {
            return ((TextView) view).getText() + "\n";
        }
        StringBuilder all = new StringBuilder();
        if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                all.append(words(((ViewGroup) view).getChildAt(i)));
            }
        }
        return all.toString();
    }

    private static AlertDialog dialog() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    @Test
    public void automaticRowsShowWhatAutomaticGives() {
        CarSettingsActivity a = screen();
        assertTrue(words(a.findViewById(R.id.car_size)).contains("Automatic: 896×1024, 30 pictures/s"));
        assertTrue(words(a.findViewById(R.id.car_channels)).contains("Automatic: Stereo"));
        assertTrue(words(a.findViewById(R.id.car_channels)).contains("mixes"));
    }

    @Test
    public void eachSizeOfTheCarIsListedWithItsNotes() {
        CarSettingsActivity a = screen();
        a.findViewById(R.id.car_size).performClick();
        android.widget.ListView list = dialog().getListView();
        assertEquals(3, list.getAdapter().getCount());
        assertTrue(list.getAdapter().getItem(1).toString().contains("the car shows up to 31 pictures/s"));
        assertTrue(list.getAdapter().getItem(2).toString().contains("(56%)"));
    }

    /** With "even pictures" the car does not use the sound delay: the row says so. */
    @Test
    public void withEvenPicturesTheSoundDelayIsNotToBeChosen() {
        settings.keepCaps(CAPS.replace("app=0.8.0", "app=0.8.8"));
        settings.preferences().edit().putBoolean("even", true).apply();
        View delay = screen().findViewById(R.id.car_delay);
        assertFalse(delay.isEnabled());
        assertTrue(words(delay).contains("Even pictures"));
    }

    @Test
    public void dolbyCannotBeTouchedAndSaysWhy() {
        View dolby = screen().findViewById(R.id.car_dolby);
        assertFalse(dolby.isEnabled());
        assertFalse(dolby.hasOnClickListeners());
        assertTrue(words(dolby).contains("does not accept Dolby Digital"));
    }

    @Test
    public void drivingIsAskedBeforeItIsSwitchedOn() {
        MaterialSwitch driving = screen().findViewById(R.id.car_driving);
        assertFalse(driving.isChecked());
        driving.performClick();
        AlertDialog ask = dialog();
        assertNotNull(ask);
        assertFalse(settings.driving());
        assertFalse(driving.isChecked());
        assertTrue(words(ask.getWindow().getDecorView()).contains("The driver must not"));
        ask.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(settings.driving());
        assertTrue(driving.isChecked());
        driving.performClick();
        assertFalse(settings.driving());
    }

    @Test
    public void theNumbersHaveGroupsForThePhoneAndTheCar() {
        CarSettingsActivity a = screen();
        assertTrue(words(a.findViewById(R.id.car_numbers_phone)).contains("Game and computer, Stream and network"));
        String car = words(a.findViewById(R.id.car_numbers_car));
        assertTrue(car, car.contains("Stream and network, Car display"));
        assertTrue(car, car.contains("car 30 fps"));
        assertTrue(settings.message(true).contains("overlay=2\n"));

        a.findViewById(R.id.car_numbers_car).performClick();
        AlertDialog ask = dialog();
        ask.getListView().performItemClick(null, 2, 2);
        ask.getListView().performItemClick(null, 1, 1);
        ask.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(settings.carGroups().isEmpty());
        assertTrue(settings.message(true).contains("overlay=0\n"));
        assertTrue(words(a.findViewById(R.id.car_numbers_car)).contains("Nothing"));
    }

    @Test
    public void thePresetSplitsTheNumbers() {
        CarSettingsActivity a = screen();
        a.findViewById(R.id.car_numbers).performClick();
        dialog().getListView().performItemClick(null, 5, 5);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("both", settings.statistics());
        assertEquals("[game, display]", settings.carGroups().toString());
        assertEquals("[stream, sound, delay]", settings.phoneGroups().toString());
        assertTrue(words(a.findViewById(R.id.car_numbers)).contains("Split"));
    }

    @Test
    public void metricsAreOnFromTheStartAndCanBeSwitchedOff() {
        MaterialSwitch metrics = screen().findViewById(R.id.car_metrics);
        assertTrue(metrics.isChecked());
        assertTrue(metrics.getText().toString().contains("Only numbers"));
        metrics.performClick();
        assertFalse(settings.metrics());
    }

    @Test
    public void theDirectWayHasNoChoiceOfACodec() {
        CarSettingsActivity a = screen();
        View codec = a.findViewById(R.id.car_codec);
        assertFalse(codec.isEnabled());
        assertTrue(words(codec).contains("H.264\nThe car decodes only H.264"));
        assertEquals("h264", settings.codec());
    }

    @Test
    public void throughThePhoneOnlyHardwareDecodersAreOffered() {
        settings.preferences().edit().putBoolean("direct", false).putString("codec", "av1").apply();
        assertEquals("auto", settings.codec()); // Robolectric has no decoder
        CarSettingsActivity a = screen();
        View codec = a.findViewById(R.id.car_codec);
        assertTrue(codec.isEnabled());
        assertTrue(words(codec).contains("no hardware decoder for AV1"));
        codec.performClick();
        assertEquals(2, dialog().getListView().getAdapter().getCount());
    }

    @Test
    public void theBitRateSaysTheMobileData() {
        settings.preferences().edit().putInt("kbps", 10000).apply();
        assertTrue(words(screen().findViewById(R.id.car_kbps)).contains("10 Mbit/s is about 4.5 GB an hour"));
    }

    @Test
    public void anotherAddressOfTheServerDeletesTheToken() {
        settings.preferences().edit().putString("remoteLogServer", "logs.example.com")
                .putString("remoteLogToken", "old-secret-1234").apply();
        CarSettingsActivity a = screen();
        for (String[] step : new String[][] {{"https://logs.example.com/", "old-secret-1234"}, {"other.example.com", ""}}) {
            a.findViewById(R.id.car_log_server).performClick();
            AlertDialog ask = dialog();
            ((android.widget.EditText) ask.findViewById(R.id.car_log_field)).setText(step[0]);
            ask.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertEquals(step[1], settings.remoteLogToken());
        }
    }

    @Test
    public void theTokenNeverAppearsInATextOfTheScreen() {
        settings.preferences().edit().putString("remoteLogToken", "old-secret-1234").apply();
        CarSettingsActivity a = screen();
        View all = a.getWindow().getDecorView();
        assertFalse(words(all).contains("secret"));
        assertTrue(words(a.findViewById(R.id.car_log_token)).contains("entered"));

        a.findViewById(R.id.car_log_token).performClick();
        AlertDialog ask = dialog();
        assertFalse(words(ask.getWindow().getDecorView()).contains("secret"));
        assertTrue((ask.getWindow().getAttributes().flags & android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0);
        android.widget.EditText field = ask.findViewById(R.id.car_log_field);
        assertEquals("", field.getText().toString());
        assertEquals(android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD,
                field.getInputType() & android.text.InputType.TYPE_MASK_VARIATION);
        field.setText(" new-secret-5678 ");
        ask.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("new-secret-5678", settings.remoteLogToken());
        assertFalse(words(all).contains("secret"));
        assertFalse(settings.message(false).contains("secret"));
    }

    @Test
    public void theServerIsAHostNameAndTheLogIsOffFromTheStart() {
        assertTrue(settings.message(false).contains("log=0\n"));
        CarSettingsActivity a = screen();
        assertTrue(words(a.findViewById(R.id.car_log_server)).contains("for example logs.example.com"));
        a.findViewById(R.id.car_log_server).performClick();
        AlertDialog ask = dialog();
        ((android.widget.EditText) ask.findViewById(R.id.car_log_field)).setText(" HTTPS://logs.example.com/ ");
        ask.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("logs.example.com", settings.remoteLogServer());
        a.findViewById(R.id.car_log).performClick();
        assertTrue(settings.message(false).contains("log=1\n"));
    }

    @Test
    public void eachQuestionIsAskedFromTheStart() {
        assertEquals("ask", settings.newCar());
        assertEquals(0, settings.notAsked());
        assertTrue(settings.message(false).contains("if_unknown=ask\nafter_crash=ask\n"));
    }

    @Test
    public void noQuestionsLeavesTheOnesThatLoseSomething() {
        CarSettingsActivity a = screen();
        a.findViewById(R.id.car_ask_nothing).performClick();
        dialog().getListView().performItemClick(null, 0, 0);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("parked", settings.ifUnknown());
        assertEquals("go", settings.afterCrash());
        assertEquals("usb", settings.newCar());
        assertTrue(settings.goes("qDisconnect"));
        assertFalse(settings.goes("qOtherGame"));
        assertFalse(settings.goes("qClose"));
        assertTrue(settings.message(false).contains("if_unknown=parked\nafter_crash=go\n"));
        a.findViewById(R.id.car_q_disconnect).performClick();
        dialog().getListView().performItemClick(null, 0, 0);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(words(a.findViewById(R.id.car_ask_nothing)).contains("Partly"));
    }

    @Test
    public void theCarAsksNothingWhileDrivingIsOnSoThatRowIsOff() {
        settings.preferences().edit().putBoolean("driving", true).apply();
        View row = screen().findViewById(R.id.car_if_unknown);
        assertFalse(row.isEnabled());
        assertTrue(words(row).contains("asks nothing"));
    }

    @Test
    public void aQuestionAnswersItselfOnlyWithACarAndTheSetting() throws Exception {
        android.content.Context context = RuntimeEnvironment.getApplication();
        settings.preferences().edit().putBoolean("on", true).putString("qDisconnect", "go").apply();
        int[] pressed = {0};
        java.util.function.Supplier<AlertDialog> ask = () -> {
            AlertDialog d = com.limelight.preferences.CarSettingRules.answered(screen(), "qDisconnect",
                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(screen())
                            .setPositiveButton(android.R.string.ok, (x, which) -> pressed[0]++).create());
            d.show();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            return d;
        };
        ask.get();
        assertEquals("no car", 0, pressed[0]);
        java.lang.reflect.Field id = CarService.class.getDeclaredField("displayId");
        id.setAccessible(true);
        int before = id.getInt(null);
        try {
            id.setInt(null, org.robolectric.shadows.ShadowDisplayManager.addDisplay("w360dp-h640dp"));
            assertFalse(ask.get().isShowing());
            assertEquals(1, pressed[0]);
        } finally {
            id.setInt(null, before);
        }
    }

    @Test
    public void theTestNeedsACar() {
        assertFalse(screen().findViewById(R.id.car_test).isEnabled());
    }
}
