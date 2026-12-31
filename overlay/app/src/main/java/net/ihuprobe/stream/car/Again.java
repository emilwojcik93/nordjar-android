// SPDX-License-Identifier: GPL-3.0-or-later
package net.ihuprobe.stream.car;

/**
 * When a stream is started again by itself. After a change of the video output the PC can still be closing the app
 * of the old session ("Desktop"), and it then ends the new stream about a second after its start (measured).
 * No Android calls: testable on a PC.
 */
public final class Again {
    public static final int TRIES = 2;
    /** A stream that the PC ends this soon after its start did not really start. */
    public static final long EARLY_MS = 5000;

    /**
     * True: start again. byPc: the PC ended the stream (a graceful end that this phone did not ask for).
     * changedOutput: the stream was started by a change of the video output. done: how often it was started again.
     * sinceStartMs: the time since the stream connected, negative if it never did.
     */
    public static boolean again(boolean byPc, boolean changedOutput, int done, long sinceStartMs) {
        return byPc && changedOutput && done < TRIES && sinceStartMs < EARLY_MS;
    }
}
