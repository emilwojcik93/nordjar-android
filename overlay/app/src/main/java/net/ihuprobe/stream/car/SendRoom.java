// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import java.io.IOException;
import java.net.Socket;

/**
 * The room of the kernel for the data of one car. Data that the car has not confirmed must stay in the room: with 32 KiB
 * (the value before 0.8.3) the link carried 32 KiB for each round trip, which is 10 Mbit/s at 26 ms and less than the
 * stream at 50 ms. The pictures then waited in the phone. The round trip over a hotspot was 35 to 350 ms in a car.
 * Data that is not sent yet must stay in our own queue, where it can be dropped: UNSENT is the limit for it.
 */
final class SendRoom {
    private static final int ROOM = 262144;
    private static final int UNSENT = 16384;
    /** Without the limit for unsent data the room holds old pictures, so it stays smaller. */
    private static final int ROOM_WITHOUT_LIMIT = 65536;
    /** TCP_NOTSENT_LOWAT of Linux; OsConstants does not have it. */
    private static final int TCP_NOTSENT_LOWAT = 25;

    private SendRoom() {
    }

    static void set(Socket socket) throws IOException {
        boolean limited = false;
        try (ParcelFileDescriptor same = ParcelFileDescriptor.fromSocket(socket)) {
            Os.setsockoptInt(same.getFileDescriptor(), OsConstants.IPPROTO_TCP, TCP_NOTSENT_LOWAT, UNSENT);
            limited = true;
        } catch (ErrnoException | RuntimeException e) {
            Journal.say("no limit for unsent data: " + e);
        }
        socket.setSendBufferSize(limited ? ROOM : ROOM_WITHOUT_LIMIT);
        Journal.say("room for sent data: " + socket.getSendBufferSize() / 1024 + " KiB, limit for unsent data " + (limited ? "on" : "off"));
    }
}
