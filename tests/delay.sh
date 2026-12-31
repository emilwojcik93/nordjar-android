#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# A whole delay measurement on a PC against the pretend car (tests/car.py), about four minutes. Needs JAVA_HOME (JDK 17
# or later) or javac in PATH, python3 and a free TCP and UDP port 47800. tests/delay.sh --no-probe: a car app
# without the switches.
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
src=overlay/app/src/main/java/net/ihuprobe/stream/car
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 --release 17 -d "$out" \
    $src/CarServer.java $src/Cars.java $src/Sizes.java $src/Text.java $src/Caps.java $src/Plan.java \
    $src/SendQueue.java $src/CarSound.java $src/Again.java $src/Numbers.java $src/CarPlan.java $src/Sps.java \
    $src/CarPicture.java $src/Fingers.java $src/CarMetrics.java $src/CarCodec.java \
    $src/Signal.java $src/DelayCase.java $src/DelayResult.java $src/DelayPlan.java $src/DelayRun.java \
    $src/CarSource.java $src/Techniques.java $(find tests/stubs -name '*.java') \
    tests/Tests.java tests/MediaTests.java tests/LinkTests.java tests/DelayTests.java tests/DelayRunTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -classpath "$out" net.ihuprobe.stream.car.DelayRunTest tests/car.py "$@"
