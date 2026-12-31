// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight;

import static org.junit.Assume.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;

/** NordJar: a feature whose hooks do not fit a release of Nightjar is left out. Its tests are skipped. */
public final class LeftOut {
    private LeftOut() {
    }

    public static void assumeIn(String feature) {
        try {
            assumeTrue("left out: " + feature,
                    !Files.readAllLines(Paths.get("nordjar-left-out.txt")).contains(feature));
        } catch (IOException e) {
            throw new AssertionError("ci/apply.sh writes app/nordjar-left-out.txt", e);
        }
    }
}
