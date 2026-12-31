#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Compiles the Java code of the app, without the native code and without an APK: ci/compile.sh FOLDER
# FOLDER has our changes (ci/apply.sh). Needs what build.sh needs.
set -eu
cd "${1:?usage: compile.sh FOLDER}"
./gradlew --no-daemon --max-workers="$(nproc)" :app:compileReleaseJavaWithJavac -PabiFilters=arm64-v8a \
    -PrustProfile=android-dev -PappId=net.ihuprobe.stream -PappVersion=0.0.0 -PappBuild=compile -PbrandName="NordJar" \
    -PgithubUpdates=false
