// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import net.ihuprobe.stream.car.CarLink;
import net.ihuprobe.stream.car.CarSettings;
import net.ihuprobe.stream.car.CarStatistics;
import net.ihuprobe.stream.car.LinkNumbers;

/**
 * NordJar: the numbers of a stream in the car, once a second. The long text stands in the empty middle of the
 * phone's control surface and takes no touch; up to three short lines go to the strip under the picture in the car. While
 * an on-screen controller or keyboard needs the phone, the text is away and, with "Automatycznie", the car has the lines.
 */
final class CarNumbers extends TextView {
    private final Game game;
    private final CarSettings settings;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            update();
            postDelayed(this, 1000);
        }
    };

    private CarNumbers(Game game) {
        super(game);
        this.game = game;
        settings = new CarSettings(game);
        setId(R.id.car_numbers_text);
        setTextColor(0xFFE8E8EC);
        setTextSize(13);
        setLineSpacing(0, 1.15f);
        setBackgroundColor(0x99000000);
        int pad = Math.round(8 * getResources().getDisplayMetrics().density);
        setPadding(pad, pad, pad, pad);
        setFocusable(false);
        setVisibility(GONE);
    }

    /** Puts the view on the stream screen, once. */
    static void attach(Game game) {
        View hint = game.findViewById(R.id.inputOnlyStatus);
        if (hint == null || game.findViewById(R.id.car_numbers_text) != null) {
            return;
        }
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        place.bottomMargin = Math.round(48 * game.getResources().getDisplayMetrics().density);
        ((ViewGroup) hint.getParent()).addView(new CarNumbers(game), place);
    }

    private void update() {
        boolean inCar = game.externalPresentation != null
                && CarLink.isCar(game.externalPresentation.getDisplay());
        LinkNumbers n = inCar ? CarLink.numbers() : null;
        show(n, inCar && CarOutput.controlsUp(game));
    }

    /** n: null without a car, then nothing shows anywhere. */
    void show(LinkNumbers n, boolean phoneTaken) {
        // The direct picture never reaches the decoder of the phone, so only the request tells its size.
        String size = game.streamWidth > 0 ? game.streamWidth + "×" + game.streamHeight
                : game.prefConfig == null ? "" : game.prefConfig.width + "×" + game.prefConfig.height;
        CarLink.overlay(n != null && settings.numbersInCar(phoneTaken)
                ? CarStatistics.car(settings.carGroups(), n, size) : "");
        // Never over the controls, also when the person chose the phone.
        boolean here = n != null && !phoneTaken && settings.numbersOnPhone(false)
                && !settings.phoneGroups().isEmpty();
        if (here) {
            setText(CarStatistics.text(words(), settings.phoneGroups(), n, size));
        }
        setVisibility(here ? VISIBLE : GONE);
    }

    private CarStatistics.Words words() {
        CarStatistics.Words w = new CarStatistics.Words();
        w.computer = game.getString(R.string.car_numbers_computer);
        w.link = game.getString(R.string.car_numbers_link);
        w.lost = game.getString(R.string.car_numbers_lost);
        w.car = game.getString(R.string.car_numbers_car);
        w.sound = game.getString(R.string.car_numbers_sound);
        w.delay = game.getString(R.string.car_numbers_delay);
        w.soundStates = getResources().getStringArray(R.array.car_sound_states);
        return w;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        tick.run();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        CarLink.overlay("");
        super.onDetachedFromWindow();
    }
}
