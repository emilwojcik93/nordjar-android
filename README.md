<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# NordJar for Android

NordJar is an Android app that streams a game from your computer and shows it on the screen of a car with an IHU 3.0. It is for a person who plays in a parked car, with the phone as the controls.

NordJar is a changed copy of [Nightjar](https://github.com/RamazanKara/nightjar) 8.3.0 (GPL-3.0), modified in 2026 by emilwojcik93. The authors of Nightjar did not make it and do not support it. Do not send them problems with NordJar.

**This is an experiment.** Volvo, YouTube, Jellyfin, Google and the authors of Nightjar, Moonlight and Sunshine have no part in it. It is made for an IHU 3.0. Use it at your own risk.

**Safety.** The driver must not use the app, watch the game or play while the car moves. The reversing camera always has priority.

The app is in English.

## You need

- An Android phone with an arm64 processor.
- A car with an IHU 3.0 and the car app [NordJar](https://github.com/emilwojcik93/nordjar) 0.9.0 or newer.
- A computer with Sunshine, Apollo or Rubylight.

## Install

1. Install [Obtainium](https://github.com/ImranR98/Obtainium) on the phone.
2. In Obtainium, select "Add app" and enter `https://github.com/emilwojcik93/nordjar-android`.
3. Select "Add", then "Install". Android asks you to permit installs from Obtainium.
4. Install the car app, as its [README](https://github.com/emilwojcik93/nordjar) tells.

You can also get `nordjar-android-<version>.apk` from the releases and install it. NordJar installs beside Nightjar.

## While driving

The switch "While driving" in the car settings is off. If you switch it on, the picture stays while the car moves. The app asks first. It is for a passenger only. The driver must not watch or play while the car moves.

## Pair the computer

1. Connect the phone and the computer to the same network.
2. Open NordJar and select your computer. If it is not in the list, add its address.
3. Enter the PIN that the phone shows on the web page of Sunshine, Apollo or Rubylight.

## Connect the car

1. Connect the phone to the car with a USB cable and switch on USB tethering. As an alternative, connect the car to the hotspot of the phone.
2. Open NordJar on the phone. Set the switch on the card "Car" to on.
3. Open NordJar in the car.
4. The first time, the phone asks "Allow the car?". Press "Allow".
5. Start a game on the phone.

Keep NordJar in front on the phone. Android gives a controller, a keyboard and a mouse only to the app in front.

The phone is the touchpad. The button "Controller" shows the on-screen controller, "Keyboard" shows the keyboard and "Menu" opens the menu of the stream.

Tap the card "Car" (not the switch) to open all settings of the car. "Test picture and sound" needs no computer.

## The page "Available here"

Open it from the car settings. It also opens after a delay test. It lists each technique, its state, its value and the recommended value. "Use recommended" shows each change before it makes the change. Some rows are settings of Nightjar and count for each stream of the phone.

## The delay test

The test measures the time of picture and sound from the phone to the screen and the speakers of the car. The time of the computer and of the network to it is not in the result. Do it only in a parked car.

1. Connect the car. Open NordJar or [NordProbe](https://github.com/emilwojcik93/nordprobe) in the car.
2. On the phone, open the car settings, then "Delay measurement", then press "Start".
3. Hold the camera of the phone against the car screen, a quarter down from the top, centred.
4. Keep the car quiet, so that the microphone hears the car.

The app asks for the camera and the microphone. It saves and sends no picture and no sound.

## Id and name

Each install makes an id of 4 characters at its first start. It is not a number of the phone. The page about the app and the first line of each log show it.

- The car app gets the id and writes it into its log.
- A PC gets the name "NordJar XXXX (phone)" or "NordJar XXXX (car)" when it pairs. An existing pairing stays and keeps its old name. You can change that name on the web page of the PC.

## For developers

The group "For developers" in the car settings has these rows:

- "Live log": off. If you switch it on, the phone sends the logs of the app and of the car to your server. The server must use the tus protocol over HTTPS. The phone sends the token in the header `Authorization: Bearer` of each request to that server.
- "Log server", "Token", "Check the connection". The phone stores the token encrypted and never shows it again.
- "Detailed log": off. More lines with numbers, in the phone and in the car.
- "Copy log": the last two runs of the app, to the clipboard.
- "Delay measurement".

## Privacy

- The stream goes between the computer and the phone as in Nightjar.
- The picture, the sound and the touches go between the phone and the car without encryption. Use your own cable or hotspot. Do not use NordJar on a public Wi-Fi.
- The phone uses TCP and UDP port 47800 for the car. It refuses a car over mobile data.
- NordJar adds no telemetry. It has no updater of its own.
- The logs have no token, address in full, picture or typed text.

## Limits

- The car shows H.264, 8 bit, without HDR, at most 60 pictures a second.
- The car gets uncompressed sound (PCM), not Dolby Digital.
- Folders of screenshots and recordings keep the name "Nightjar".
- NordJar is not tried in a car with this version. See [docs/TESTED.md](docs/TESTED.md).

## Remove

1. Open the settings of Android, then "Apps", then "NordJar", then "Uninstall".
2. Remove the car app, as its [README](https://github.com/emilwojcik93/nordjar) tells.

## New versions

A workflow looks each day for a new release of Nightjar. If our changes fit and all tests pass, it makes a pre-release with the note "Not tested in a car". The note names each feature that this build leaves out, and each thing that a person must check. Obtainium shows pre-releases only if you select "Include prereleases". If something does not work, the workflow opens one issue.

## Check the APK

Each release APK has this certificate (SHA-256):

    ab2f81785030468a25d51ad24b33751a111ff057ebb21f10810c4521e7bdff3e

Check it with `apksigner verify --print-certs <file>.apk`. The file `.apk.sha256` of the release checks the download.

## Source and changes (GPL-3.0)

The complete source of a release is:

1. this repository at the tag of the release, and
2. Nightjar at the tag and commit in [ci/nightjar.version](ci/nightjar.version).

`build.sh` puts them together. These are the changes to Nightjar:

| Folder | Content |
|---|---|
| `overlay/` | New files: the car link, the car settings, "Available here", the delay test, texts, the icon |
| `hooks/` | One file for each feature: the calls of our code in the code of Nightjar. A hook names its place by code, not by line |
| `ci/` | `apply.sh` puts all changes into Nightjar, `history.sh` tries them on more releases, `update.sh` moves to a new release |
| `brand/` | Our pictures. Each picture of Nightjar gets one of them |
| `build.sh` | It changes the name "Nightjar" to "NordJar" in the texts |

The licence of the whole is the GNU General Public License, version 3 (GPL-3.0). A file that is wholly ours can say "or later" in its header. See [LICENSE](LICENSE) and [THIRD-PARTY.md](THIRD-PARTY.md).

## Build

You need Linux, JDK 17 or later, `git`, `curl`, `perl`, and an Android SDK with command-line tools, build tools and accepted licences.

    export ANDROID_HOME=/path/to/sdk
    ci/tools.sh > tools.env && set -a && . ./tools.env && set +a
    ci/nightjar.sh nightjar
    sh build.sh "$PWD/nightjar"

`ci/tools.sh` gets Rust, the platform `android-37.0` and the NDK. The result is `dist/nordjar-android-<version>.apk` with its symbols (the map of the shrunk code). The script signs it with `~/.android/nord-debug.keystore` and makes this key if it is not there. Such an APK does not update an installed release.

[AGENTS.md](AGENTS.md) has the tests and the way to a new version of Nightjar.
