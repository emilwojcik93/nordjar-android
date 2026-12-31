#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Tests of our changes inside the app, with Robolectric: tests/app.sh /path/to/nightjar
# The checkout must have our changes (run build.sh first). Needs what build.sh needs.
set -eu
cd "${1:?usage: app.sh /path/to/nightjar}"
# One test JVM: some tests open the real port 47800, and two JVMs at once would take it from each other.
app_tests() {
    ./gradlew --no-daemon --max-workers="$(nproc)" testDebugUnitTest -PabiFilters=arm64-v8a -PrustProfile=android-dev -PunitTestForks=1 \
        --tests 'com.limelight.CarOutputTest' --tests 'com.limelight.CarKeepsTest' \
        --tests 'net.ihuprobe.stream.car.CarLinkTest' --tests 'net.ihuprobe.stream.car.CarServiceTest' \
        --tests 'com.limelight.preferences.CarSettingRulesTest' \
        --tests 'net.ihuprobe.stream.car.CarSettingsActivityTest' --tests 'net.ihuprobe.stream.car.DelayActivityTest' --tests 'com.limelight.ui.CarHapticsTest' \
        --tests 'net.ihuprobe.stream.car.SupportedActivityTest' \
        --tests 'net.ihuprobe.stream.car.InstallTest'
}
# Robolectric downloads its Android jar in the first test of a run. A network error there fails a whole test class:
# then run again, at most 3 times.
t=$(mktemp -d)
trap 'rm -rf "$t"' EXIT
for try in 1 2 3; do
    { app_tests && echo good > "$t/good"; } 2>&1 | tee "$t/log"
    [ ! -f "$t/good" ] || exit 0
    # Gradle names a download that the server refuses (429: too many requests) "Could not GET".
    grep -q 'Could not GET' "$t/log" ||
        { grep -q 'MavenArtifactFetcher\|classMethod FAILED' "$t/log" && grep -q 'java.io.IOException\|UnknownHost\|SocketTimeout' "$t/log"; } || break
    echo "the download of a test file failed; try $try of 3" >&2
    sleep 30
done
exit 1
