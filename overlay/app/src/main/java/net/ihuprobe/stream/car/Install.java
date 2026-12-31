// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import com.limelight.BuildConfig;

import java.security.SecureRandom;
import java.util.Locale;

/**
 * This install: an id of 4 characters, made once and kept, and the number of the run. The id is no number of the
 * device and says nothing about the person. It only puts the logs of the phone, the car and the PC together.
 */
public final class Install {
    private static final String FILE = "nordjarInstall";
    private static volatile Context app;
    private static int run;

    private Install() {
    }

    public static void start(Context context) {
        app = context.getApplicationContext();
    }

    public static synchronized String id(Context context) {
        SharedPreferences p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        String id = p.getString("id", "");
        if (!valid(id)) {
            id = String.format(Locale.ROOT, "%04X", new SecureRandom().nextInt(0x10000));
            p.edit().putString("id", id).commit();
        }
        return id;
    }

    static boolean valid(String id) {
        return id.matches("[0-9A-F]{4}");
    }

    /** Counts the starts of the app: the same number for the whole run. */
    static synchronized int run(Context context) {
        if (run == 0) {
            SharedPreferences p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
            run = p.getInt("run", 0) + 1;
            p.edit().putInt("run", run).commit();
        }
        return run;
    }

    /** The first line of each log. */
    static String firstLine(Context context) {
        return "NordJar " + BuildConfig.VERSION_NAME + ", build " + BuildConfig.BUILD_COMMIT + ", run " + run(context)
                + ", id=" + id(context) + ", Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")";
    }

    /**
     * The name that the PC gets in place of the model of the phone. A host takes it when it pairs; a pairing that
     * exists keeps the name that the host has stored.
     */
    public static String clientName() {
        Context context = app;
        return context == null ? "NordJar (phone)"
                : "NordJar " + id(context) + (CarService.link != null ? " (car)" : " (phone)");
    }
}
