// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.content.Context;
import android.os.Handler;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.time.Duration;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class CarServiceTest {
    private static void pass(CarService service, long ms) throws Exception {
        Field f = CarService.class.getDeclaredField("handler");
        f.setAccessible(true);
        shadowOf(((Handler) f.get(service)).getLooper()).idleFor(Duration.ofMillis(ms));
    }

    /** The port as another app has it; the server of a test before may need a moment to let it go. */
    private static ServerSocket take() throws Exception {
        for (int tries = 0; ; tries++) {
            ServerSocket other = new ServerSocket();
            other.setReuseAddress(true);
            try {
                other.bind(new InetSocketAddress(CarServer.PORT));
                return other;
            } catch (java.net.BindException e) {
                other.close();
                if (tries == 100) {
                    throw e;
                }
                Thread.sleep(50);
            }
        }
    }

    /** Another app has the port: the notification says so, and the link works as soon as the port is free. */
    @Test
    public void aTakenPortIsTriedAgain() throws Exception {
        ServerSocket other = take();
        ServiceController<CarService> controller = Robolectric.buildService(CarService.class).create().startCommand(0, 0);
        CarService service = controller.get();
        try {
            pass(service, 0);
            assertNull(CarService.server);
            assertEquals(true, CarService.portTaken);
            Notification n = shadowOf(service).getLastForegroundNotification();
            assertNotNull(n);
            assertEquals("net.ihuprobe.stream.car.CarSettingsActivity",
                    shadowOf(n.contentIntent).getSavedIntent().getComponent().getClassName());
            pass(service, CarService.PORT_AGAIN_MS);
            assertNull(CarService.server);
            other.close();
            pass(service, CarService.PORT_AGAIN_MS);
            assertNotNull(CarService.server);
            assertEquals(false, CarService.portTaken);
        } finally {
            other.close();
            controller.destroy();
        }
    }

    /** A car app without the display bit (0.5.0 and older): the rate is the chosen one, at most what it takes. */
    @Test
    public void anOldCarGetsItsRate() {
        Context context = RuntimeEnvironment.getApplication();
        CarService.fps = 30;
        assertEquals(30, CarLink.streamFps(context));
        CarService.fps = 60;
        assertEquals(60, CarLink.streamFps(context));
        new CarSettings(context).preferences().edit().putInt("rate", 30).apply();
        assertEquals(30, CarLink.streamFps(context));
        CarService.fps = 0;
    }
}
