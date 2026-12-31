#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Tests of our changes inside the app, with Robolectric: tests/app.sh /path/to/nightjar
# The checkout must have the patches and the overlay (run build.sh first). Needs what build.sh needs.
set -eu
cd "${1:?usage: app.sh /path/to/nightjar}"
# One test JVM: some tests open the real port 47800, and two JVMs at once would take it from each other.
./gradlew --no-daemon --max-workers="$(nproc)" testDebugUnitTest -PabiFilters=arm64-v8a -PrustProfile=android-dev -PunitTestForks=1 \
    --tests 'com.limelight.CarOutputTest' --tests 'com.limelight.CarKeepsTest' \
    --tests 'net.ihuprobe.stream.car.CarLinkTest' --tests 'net.ihuprobe.stream.car.CarServiceTest' \
    --tests 'com.limelight.preferences.CarSettingRulesTest' \
    --tests 'net.ihuprobe.stream.car.CarSettingsActivityTest' --tests 'net.ihuprobe.stream.car.DelayActivityTest' --tests 'com.limelight.ui.CarHapticsTest' \
    --tests 'net.ihuprobe.stream.car.SupportedActivityTest' \
    --tests 'net.ihuprobe.stream.car.InstallTest'
