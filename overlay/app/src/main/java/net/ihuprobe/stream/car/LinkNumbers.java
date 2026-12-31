// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

import java.util.Map;

/** The numbers of the link over the last second, for the statistics. No Android calls: testable on a PC. */
public final class LinkNumbers {
    /** Pictures that came from the computer (direct) or left the encoder, in the last second. */
    public final long pictures;
    /** kbit/s of the H.264 stream that goes to the car. */
    public final long kbps;
    /** Pictures that the phone did not send to the car, in the last second. */
    public final long dropped;
    /** Mean wait of a picture for the socket, in ms. */
    public final long queueMs;
    /** Time of the computer for one picture, in ms; -1 if the computer does not tell it. */
    public final long hostMs;
    /** Round trip to the computer in ms, as Nightjar measures it; -1 if unknown. */
    public final long hostRttMs;
    /** Pictures of the computer that the network did not bring, in the last second; -1 if unknown. */
    public final long lost;
    /** What decode and encode in the phone add to the delay, in ms: 0 on the direct way, -1 if unknown. */
    public final long phoneMs;
    /** The last REPORT of the car; empty before the first one. */
    public final Map<String, String> report;

    LinkNumbers(long pictures, long kbps, long dropped, long queueMs, long hostMs, long hostRttMs,
            long lost, long phoneMs, Map<String, String> report) {
        this.pictures = pictures;
        this.kbps = kbps;
        this.dropped = dropped;
        this.queueMs = queueMs;
        this.hostMs = hostMs;
        this.hostRttMs = hostRttMs;
        this.lost = lost;
        this.phoneMs = phoneMs;
        this.report = report;
    }
}
