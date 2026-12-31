// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import java.io.IOException;
import java.net.Socket;

/** The PC has no android.system.Os: only the size of the room is set. */
final class SendRoom {
    static void set(Socket socket) throws IOException {
        socket.setSendBufferSize(65536);
    }
}
