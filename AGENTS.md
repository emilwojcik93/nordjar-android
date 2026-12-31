# Context for an AI agent

## Goal

NordJar for Android: Nightjar (GPL-3.0) as patches and overlay. The screen of a car with an IHU 3.0 is the external display of the game stream. The phone decides all settings and keeps the controls.

## Map

- `overlay/`: new files, with the same paths as in Nightjar. `net/ihuprobe/stream/car/` is the car link.
- `patches/`: one `git diff` for each changed file of Nightjar.
- `brand/`: files that replace pictures of Nightjar. `build.sh` copies them.
- `tests/`: PC tests and their stubs. `app.sh` runs the unit tests inside the app.
- `ci/`: tools, the source of Nightjar, the update script, `nightjar.version`, the certificate of the releases.
- `docs/`: protocol and test results. `openspec/specs/`: requirements.

## Commands

    sh tests/update.sh && sh tests/run.sh && sh tests/run-ui.sh && sh tests/run-log.sh   # JDK, git, curl, jq; port 47800
    sh tests/delay.sh                    # needs python3, about 4 minutes; --no-probe: a car app without switches
    ci/tools.sh > tools.env              # load tools.env into the environment (see README)
    ci/nightjar.sh nightjar && sh build.sh "$PWD/nightjar"
    tests/app.sh "$PWD/nightjar"

## Change a file of Nightjar

1. Change it in a checkout that has the patches and the overlay.
2. Write its patch: `git diff FILE > patches/<name>.patch`. Do not include the name change of `build.sh` in a patch of a `res/values*` file.
3. Put a new file into `overlay/`.
4. `build.sh` applies the patches only once. Build again from a clean checkout.

Keep the patches small. The logic of the car goes into `overlay/`, and a patch only calls it.

## A new release of Nightjar

The workflow `nightjar` looks once a day. GitHub stops the schedule of a repository after 60 days without activity: then switch it on again under "Actions". A version tag without a release is started again the next day. If the patches fit and all tests pass, it raises the version, commits to `main`, tags and starts a pre-release. If not, it writes the issue "New release of Nightjar". To update by hand:

1. Run `ci/update.sh [TAG]`. Exit 0: ready. Exit 3: nothing new. Exit 4: a patch or a file does not fit.
2. On exit 4, apply the patches to the new tag with `git apply --3way`, write them again, and write the tag and commit into `ci/nightjar.version`.
3. Build and run all tests.
4. Look for logos and for the name "Nightjar" in the new app.
5. Put the new Nightjar version into README and THIRD-PARTY.md. Raise the version.

## A release

1. Set `version=` in `build.sh`. Add a part to `CHANGELOG.md` with the heading `## <version>`.
2. Push the tag `v<version>`. `release.yml` builds without a secret, then signs and publishes in the environment `release`.
3. Secrets of that environment: `ANDROID_KEYSTORE` (base64 of the key store, alias `debug`) and `ANDROID_KEYSTORE_PASSWORD` (store and key).

`versionName` is the version. `versionCode` is `(major*10000 + minor*100 + patch) * 10000 + versionCode of Nightjar` (`overlay/app/nordjar.gradle`). Never lower the version. No patch may touch the version lines.

## Facts that the code does not show

- The car opens the connection, because the unit drops incoming connections.
- The car client waits 60 seconds in silence during WAIT, then connects again. Its controller channel waits 12 seconds.
- The host takes some seconds to end a session. Without a wait of 3 seconds it ends the new stream 0.4 s after its start.
- A click of a view ends the vibration of the game on the phone. The host sends only changes, so it does not come back.
- On a phone held upright, `Display.getRealSize` turns the size of the display of the car. `CarOutput.realSize` uses the mode.
- A car with the bit "display" (`wants` 64): `CarServer` sends the messages 40 to 43, `CarLink` is what the app calls.
- The send buffer of the car socket is small on purpose (`SendRoom`): a large one holds old pictures that nothing drops.
- The computer is asked for one reference frame because `CarPicture` has no reference frame invalidation.
- AUDIO has the channel order FL FR FC LFE BL BR SL SR. The protocol has no message for AC-3.
- A `Presentation` ends when its display changes size. A display car gets a new size only while no stream runs.
- Delay measurement: `Signal`, `DelayCase`, `DelayResult`, `DelayPlan` and `DelayRun` have no Android calls.
- `tests/car.py HOST 47800 SECONDS FOLDER` is a pretend car for a phone on the desk.
- The tests of Nightjar are not run. Some check its house style, which this app does not follow.

## Rules

- A setting for something that the car cannot do is off (`CarSettingRules`). The settings of the car are on one screen.
- Games are for a parked car. The reversing camera always has priority. Never weaken these checks.
- Never log a token, a full address, the picture or typed text.
- Keep every attribution in `THIRD-PARTY.md`. The name and the pictures must not look like Nightjar.
- The leading copy of `docs/PROTOCOL.md` is in the repository `nordjar`.
- A job that runs code of Nightjar gets no secret and no write permission.
- The app is in English. Put our texts into `res/values/` only.
- The first line of each log is `Install.firstLine`. Never write a model, a name or an address into it.
- The pairing is in the files of the app (`identity.json`). Never change the package name, the signing key or these files.

## Method

Make small changes, with one check for each.
