#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Builds NordJar from a clean checkout of Nightjar at the commit in ci/nightjar.version.
#
#   ./build.sh /path/to/nightjar          apply our changes (once) and build dist/nordjar-android-<version>.apk
#
# Needs: ANDROID_HOME (platform android-37.0, NDK 29.0.14206865), JDK 17 or later, Rust with the target
# aarch64-linux-android (CARGO, or ~/.cargo/bin/cargo). The signing key is KEYSTORE (default
# ~/.android/nord-debug.keystore), KEY_ALIAS (default debug), KEY_PASSWORD (default android); if the file is not
# there, this script makes it.
# VARIANT=Debug builds a debuggable test copy (net.ihuprobe.stream.debug) instead.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
src=${1:?usage: build.sh /path/to/nightjar}
base=$(sed -n 's/^commit=//p' "$here/ci/nightjar.version")
version=0.9.0
commit=$(git -C "$here" rev-parse --short HEAD 2> /dev/null || echo unknown)
variant=${VARIANT:-Release}
cd "$src"
[ "$(git rev-parse HEAD)" = "$base" ] || { echo "the checkout is not at $base" >&2; exit 1; }
if [ ! -d app/src/main/java/net/ihuprobe ]; then
    if [ -n "$(git status --porcelain)" ]; then echo "the checkout is not clean" >&2; exit 1; fi
    for p in "$here"/patches/*.patch; do git apply "$p"; done
    cp -R "$here"/overlay/. .
fi
# Name and pictures: nothing may look like Nightjar. Both steps give the same result when they run again.
# brand/ replaces pictures of Nightjar. A picture that Nightjar renamed would stay unseen, so the name must be there.
for f in $(cd "$here/brand" && find . -type f | sed 's|^\./||'); do
    [ "${f##*/}" = atv_banner.xml ] || [ -f "$f" ] || { echo "Nightjar has no $f any more (see brand/)" >&2; exit 1; }
done
cp -R "$here"/brand/. .
rm -f app/src/main/res/drawable-xhdpi/atv_banner.png app/src/main/res/mipmap-*dpi/ic_launcher.png
# The texts of the app name it NordJar. The names of styles keep "Nightjar": the code uses them.
perl -pi -e 's/(?<![.\w\/])Nightjar(?=s?\b)(?!\.\w)/NordJar/g' app/src/main/res/values*/*.xml
# The donation page is that of the author of Nightjar: the button says so.
perl -pi -e 's/>Support development</>Support Nightjar</' app/src/main/res/values*/*.xml
export BP_KEYSTORE=${KEYSTORE:-$HOME/.android/nord-debug.keystore}
export BP_KEYSTORE_PASSWORD=${KEY_PASSWORD:-android} BP_KEY_PASSWORD=${KEY_PASSWORD:-android}
export BP_KEY_ALIAS=${KEY_ALIAS:-debug}
if [ ! -f "$BP_KEYSTORE" ]; then
    mkdir -p "$(dirname "$BP_KEYSTORE")"
    "${JAVA_HOME:+$JAVA_HOME/bin/}keytool" -genkeypair -keystore "$BP_KEYSTORE" -storepass "$BP_KEYSTORE_PASSWORD" \
        -keypass "$BP_KEY_PASSWORD" -alias "$BP_KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug"
fi
# Lint is left out: it takes long and needs much disk space.
./gradlew --no-daemon --max-workers="$(nproc)" "assemble$variant" -PabiFilters=arm64-v8a -PrustProfile=android-dev \
    -PappId=net.ihuprobe.stream -PappVersion=$version -PappBuild="$commit" -PbrandName="NordJar" -PgithubUpdates=false -PallowDebugKey \
    -x lintVitalAnalyzeRelease -x lintVitalReportRelease -x lintVitalRelease
mkdir -p "$here/dist"
if [ "$variant" = Release ]; then
    cp app/build/outputs/apk/release/app-release.apk "$here/dist/nordjar-android-$version.apk"
    ls -l "$here/dist/nordjar-android-$version.apk"
else
    ls -l app/build/outputs/apk/debug/app-debug.apk
fi
# The map of the shrunk code: with it an address of a crash can be read.
if [ "$variant" = Release ]; then
    rm -f "$here/dist/nordjar-android-$version-symbols.zip"
    (cd app/build/outputs/mapping/release && python3 -m zipfile -c "$here/dist/nordjar-android-$version-symbols.zip" mapping.txt)
fi
