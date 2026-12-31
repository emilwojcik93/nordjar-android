// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class CarLinkTest {
    private static boolean call;

    private static final CarLink.Screen SCREEN = new CarLink.Screen() {
        @Override public void touch(int phase, int finger, float x, float y) { }
        @Override public void mouse(int x, int y, int width, int height) { }
        @Override public void button(boolean down) { }
        @Override public boolean phoneTaken() { return false; }
        @Override public void cannot(String size, String next) { }
        @Override public void newStart() { }
        @Override public boolean gone() { return false; }
        @Override public boolean silent() { return call; }
        @Override public void orphaned() { }
        @Override public long[] counts() { return null; }
    };

    /** The messages until the car gets nothing more for a moment: "type" or, for READY, "16:width". */
    private static List<String> messages(DataInputStream in) throws IOException {
        List<String> all = new ArrayList<>();
        try {
            while (true) {
                int type = in.readUnsignedByte();
                in.skipBytes(3);
                byte[] p = new byte[in.readInt()];
                in.readFully(p);
                if (type == 16) {
                    all.add("16:" + ByteBuffer.wrap(p).getShort(2));
                } else if (type == 43) {
                    all.add("43:" + p[0]);
                } else if (type == 42) {
                    all.add("42");
                }
            }
        } catch (java.net.SocketTimeoutException quiet) {
            return all;
        }
    }

    /** A refused size is marked until the person chooses it again. */
    @Test
    public void aRefusedSizeCanBeTriedAgain() {
        Application app = RuntimeEnvironment.getApplication();
        CarLink.cannot(app, 896, 1024, "no");
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(true, CarLink.refused(app, "896x1024"));
        CarLink.tryAgain(app, "896x1024");
        assertEquals(false, CarLink.refused(app, "896x1024"));
    }

    /** Through the phone the delay has decode and encode, or there is no estimate. */
    @Test
    public void thePhonesPartOfTheDelay() {
        Numbers encoder = new Numbers(new long[8], new long[8], new long[2], new long[] {10, 70000}, 1000);
        assertEquals(0, CarService.phoneMs(true, null, null));
        assertEquals(-1, CarService.phoneMs(false, new long[] {0, 0, 0, 0, 0}, encoder));
        assertEquals(-1, CarService.phoneMs(false, new long[] {0, 0, 0, 90, 10}, null));
        assertEquals(16, CarService.phoneMs(false, new long[] {0, 0, 0, 90, 10}, encoder));
    }

    @Test
    public void theDirectWayHasNoSizeBeforeThePictureOfTheComputer() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        // The car of this test was allowed before.
        Cars.prefs(app).edit().putString(Cars.hash("IHUTEST-LINK-001".getBytes()), "Test").apply();
        ServiceController<CarService> service = Robolectric.buildService(CarService.class).create().startCommand(0, 0);
        try {
            for (int i = 0; i < 100 && CarService.server == null; i++) {
                Thread.sleep(20);
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
            }
            try (Socket car = new Socket("127.0.0.1", CarServer.PORT)) {
                car.setSoTimeout(1000);
                byte[] name = "Test".getBytes();
                car.getOutputStream().write(ByteBuffer.allocate(36 + name.length).put((byte) 1).put((byte) 0)
                        .putShort((short) 0).putInt(28 + name.length).put("IHUC".getBytes()).putShort((short) 1)
                        .putShort((short) 748).putShort((short) 856).put((byte) 60).put((byte) (1 | 4 | 64))
                        .put("IHUTEST-LINK-001".getBytes()).put(name).array());
                DataInputStream in = new DataInputStream(car.getInputStream());
                assertEquals("[16:0, 43:0]", messages(in).toString());
                CarLink.streamBegins(app, SCREEN, 748, 856, 30, true);
                assertEquals("[43:1]", messages(in).toString());
                CarLink.streamConnected(SCREEN, "h264", 8000, 2);
                assertEquals("[43:2, 16:748]", messages(in).toString());
                byte[] sound = CarSound.message(0, 2, new short[960], 0, 480);
                call = true;
                CarLink.audio(sound, 480);
                assertEquals("[]", messages(in).toString());
                call = false;
                CarLink.audio(sound, 480);
                assertEquals("[42]", messages(in).toString());
                CarLink.streamEnded(SCREEN);
                assertEquals("[16:0, 43:0]", messages(in).toString());
            }
        } finally {
            call = false;
            service.destroy();
        }
    }
}
