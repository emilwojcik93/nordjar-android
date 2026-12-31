#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Gets Rust and the Android 37 platform into a folder that stays between the runs, and prints the environment for build.sh.
# Needs ANDROID_HOME with cmdline-tools, build-tools and accepted licences. It installs the platform and the NDK if they
# are not there. If ANDROID_HOME has a folder ndk or cmake, what Gradle or this script installs goes into that folder.
# IHU_TOOLS: another place for the folder.
set -eu
: "${ANDROID_HOME:?set ANDROID_HOME to an Android SDK}"
cache=${IHU_TOOLS:-$HOME/.cache/ihu-build}/android
rust=1.99.1
export RUSTUP_HOME="$cache/rustup" CARGO_HOME="$cache/cargo"
sdk=$cache/sdk
mkdir -p "$cache" "$sdk/platforms" "$sdk/licenses"
exec 9> "$cache/lock"
flock 9
if [ ! -x "$CARGO_HOME/bin/cargo" ]; then
    base=https://static.rust-lang.org/rustup/dist/x86_64-unknown-linux-gnu
    curl -sSf -o "$cache/rustup-init" "$base/rustup-init"
    echo "$(curl -sSf "$base/rustup-init.sha256" | cut -d' ' -f1)  $cache/rustup-init" | sha256sum -c - >&2
    chmod +x "$cache/rustup-init"
    "$cache/rustup-init" -y --no-modify-path --profile minimal --default-toolchain "$rust" --target aarch64-linux-android >&2
    rm "$cache/rustup-init"
fi
cp "$ANDROID_HOME"/licenses/* "$sdk/licenses/"
for d in build-tools cmake cmdline-tools ndk platform-tools; do [ -e "$sdk/$d" ] || ln -s "$ANDROID_HOME/$d" "$sdk/$d"; done
for p in "$ANDROID_HOME"/platforms/*; do [ -e "$sdk/platforms/${p##*/}" ] || ln -s "$p" "$sdk/platforms/"; done
for p in "platforms;android-37.0" "ndk;29.0.14206865"; do
    [ -e "$sdk/$(echo "$p" | tr ';' /)" ] || yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$sdk" "$p" >&2
done
cat <<V
ANDROID_HOME=$sdk
ANDROID_SDK_ROOT=$sdk
RUSTUP_HOME=$RUSTUP_HOME
CARGO_HOME=$CARGO_HOME
CARGO=$CARGO_HOME/bin/cargo
CARGO_INCREMENTAL=0
GRADLE_USER_HOME=$cache/gradle
V
