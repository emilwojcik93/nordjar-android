// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

/** One combination that is measured. No Android calls: testable on a PC. */
final class DelayCase {
    /** The encoder of the phone: what differs from "base" (Baseline, CBR, low-latency keys, a key picture each 2 s). */
    static final String[] ENCODERS = {"base", "high", "nolow", "intra", "vbr"};

    int width = 896;
    int height = 1024;
    int fps = 30;
    int kbps = 7500;
    boolean udp;
    String encoder = "base";
    /** The sound buffers of the car; 0: the car has no switch for them. */
    int bufferMs = 10;
    int buffers = 4;
    int channels = 2;
    int present;
    /** True: the click goes to the car over Bluetooth, from the phone itself. */
    boolean bluetooth;
    /** The way to the car: usb, wifi or other. */
    String net = "usb";

    DelayCase copy() {
        DelayCase c = new DelayCase();
        c.width = width;
        c.height = height;
        c.fps = fps;
        c.kbps = kbps;
        c.udp = udp;
        c.encoder = encoder;
        c.bufferMs = bufferMs;
        c.buffers = buffers;
        c.channels = channels;
        c.present = present;
        c.bluetooth = bluetooth;
        c.net = net;
        return c;
    }

    String size() {
        return width + "x" + height;
    }

    String buffer() {
        return bufferMs == 0 ? "car" : bufferMs + "x" + buffers;
    }

    /** Equal cases have equal names; a run on another way to the car has other names. */
    String id() {
        return size() + "-" + fps + "-" + kbps + "-" + (udp ? "udp" : "tcp") + "-" + encoder + "-" + buffer() + "-"
                + channels + "-" + present + "-" + (bluetooth ? "bt-" : "") + net;
    }

    /** What the line of the table says about the case. */
    String words() {
        StringBuilder w = new StringBuilder(size()).append('@').append(fps).append(' ').append(kbps / 1000.0)
                .append("M ").append(udp ? "UDP" : "TCP");
        if (!encoder.equals("base")) {
            w.append(' ').append(encoder);
        }
        if (bufferMs > 0) {
            w.append(' ').append(buffer());
        }
        if (channels != 2) {
            w.append(' ').append(channels).append("ch");
        }
        if (present > 0) {
            w.append(" p").append(present);
        }
        if (bluetooth) {
            w.append(" BT");
        }
        return w.append(' ').append(net).toString();
    }

    /** The lines of SETTINGS for this case (docs/PROTOCOL.md, "Delay measurement"). */
    String probe(long udpKey) {
        return "probe_audio_ms=" + (bufferMs == 0 ? 10 : bufferMs) + "\nprobe_audio_buffers=" + buffers
                + "\nprobe_audio_channels=" + channels + "\nprobe_present=" + present + "\nprobe_link="
                + (udp ? "udp" : "tcp") + "\nprobe_udp_key=" + udpKey + "\n";
    }

    static final String PROBE_OFF = "probe_audio_ms=10\nprobe_audio_buffers=4\nprobe_audio_channels=2\n"
            + "probe_present=0\nprobe_link=tcp\n";
}
