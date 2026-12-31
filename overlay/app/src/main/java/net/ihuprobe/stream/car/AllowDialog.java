// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.app.Activity;
import android.app.AlertDialog;

import com.limelight.R;

/** "Allow the car?" for the activity that is in front. */
final class AllowDialog {
    private final Activity activity;
    private AlertDialog dialog;

    AllowDialog(Activity activity) {
        this.activity = activity;
    }

    /** The token of the car that the dialog asks about. */
    private String asked;

    void update(CarServer s) {
        String[] question = s == null ? null : s.question();
        if (dialog != null && (question == null || !question[0].equals(asked))) {
            dismiss();
        }
        if (question != null && dialog == null) {
            String hash = question[0];
            asked = hash;
            dialog = new AlertDialog.Builder(activity)
                    .setTitle(R.string.car_ask_title)
                    .setMessage(activity.getString(R.string.car_ask_text, question[1]))
                    .setCancelable(false)
                    .setPositiveButton(R.string.car_allow, (d, w) -> decide(hash, true))
                    .setNegativeButton(R.string.car_deny, (d, w) -> decide(hash, false))
                    .show();
        }
    }

    void dismiss() {
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
    }

    private void decide(String hash, boolean allow) {
        dialog = null;
        CarServer s = CarService.server;
        if (s != null) {
            s.decide(hash, allow);
        }
    }
}
