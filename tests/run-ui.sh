#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Tests of the numbers in words, on a PC. Needs JAVA_HOME (JDK 17 or later) or javac in PATH.
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
src=overlay/app/src/main/java/net/ihuprobe/stream/car
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 --release 17 -d "$out" \
    $src/CarStatistics.java $src/LinkNumbers.java $src/Text.java tests/UiTests.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -Dstdout.encoding=UTF-8 -classpath "$out" net.ihuprobe.stream.car.UiTests
