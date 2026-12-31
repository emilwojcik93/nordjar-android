#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Tests of the live log against a small tus server, on a PC. Needs JAVA_HOME (JDK 17 or later) or javac in PATH.
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 --release 17 -d "$out" \
    overlay/app/src/main/java/net/ihuprobe/stream/car/LogSender.java tests/LogTests.java
"${JAVA_HOME:+$JAVA_HOME/bin/}keytool" -genkeypair -keyalg EC -dname CN=localhost -validity 2 \
    -keystore "$out/test.p12" -storetype PKCS12 -storepass password -keypass password >/dev/null 2>&1
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -classpath "$out" net.ihuprobe.stream.car.LogTests "$out/test.p12"
