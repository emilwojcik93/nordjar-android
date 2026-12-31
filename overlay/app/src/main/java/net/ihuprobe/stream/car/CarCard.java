// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.widget.TextView;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.limelight.R;

/** The card "Car" on the first screen: state, switch, and on a tap the screen with the settings. */
public final class CarCard extends MaterialCardView {
    private final TextView state;
    private final MaterialSwitch on;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            update();
            postDelayed(this, 1000);
        }
    };

    public CarCard(Context context, AttributeSet attributes) {
        super(context, attributes);
        LayoutInflater.from(context).inflate(R.layout.car_card, this, true);
        state = findViewById(R.id.car_card_state);
        on = findViewById(R.id.car_card_switch);
        setClickable(true);
        // Not on a television: the car takes the stream of a phone.
        if ((context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK)
                == Configuration.UI_MODE_TYPE_TELEVISION) {
            setVisibility(GONE);
        }
        setFocusable(true);
        setContentDescription(context.getString(R.string.car_card_open));
        setOnClickListener(v -> context.startActivity(new Intent(context, CarSettingsActivity.class)));
        on.setChecked(CarLink.isOn(context));
        on.setOnCheckedChangeListener((button, checked) -> {
            if (checked != CarLink.isOn(context)) {
                CarLink.setOn(context, checked);
                // The notification of the link; Android shows none without this permission.
                if (checked && context instanceof Activity && Build.VERSION.SDK_INT >= 33
                        && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    ((Activity) context).requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 0x1c6);
                }
            }
            update();
        });
    }

    private void update() {
        boolean checked = CarLink.isOn(getContext());
        if (on.isChecked() != checked) {
            on.setChecked(checked);
        }
        String now = CarLink.state(getContext());
        if (!now.contentEquals(state.getText())) {
            state.setText(now);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // On Home the card floats over the shelves: for touch only, so that keys and a pad move as before.
        if (getId() == R.id.car_card_home) {
            setFocusable(false);
            on.setFocusable(false);
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        }
        // A phone held sideways has no room for the card under the words of the first start.
        if (getId() == R.id.car_card_first_run && getResources().getConfiguration().screenHeightDp < 480) {
            setVisibility(GONE);
        }
        removeCallbacks(refresh);
        refresh.run();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(refresh);
        super.onDetachedFromWindow();
    }
}
