// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * In the debug build only: starts and stops the test of picture and sound from a computer, without a touch. The
 * manifest lets only the shell of adb send it (permission DUMP).
 *
 * adb shell am broadcast -n PACKAGE/net.ihuprobe.stream.car.CarTestReceiver --ez on true
 */
public final class CarTestReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String result;
        if (!intent.getBooleanExtra("on", true)) {
            CarLink.stopTest();
            result = "test stopped";
        } else if (!CarLink.isOn(context) || CarService.server == null) {
            result = "the car link is off: open the app with the car switch on";
        } else {
            CarLink.startTest(context);
            result = CarService.test != null ? "test runs"
                    : "no test: no car that is a display is connected, or a stream runs";
        }
        Journal.say("test from adb: " + result);
        setResultData(result);
    }
}
