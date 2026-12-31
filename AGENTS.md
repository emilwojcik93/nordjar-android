# Context for an AI agent

## Goal

NordJar for Android: Nightjar (GPL-3.0) with hooks and overlay. The screen of a car with an IHU 3.0 is the external display of the game stream. The phone decides all settings and keeps the controls.

## Map

- `overlay/`: new files, with the same paths as in Nightjar. `net/ihuprobe/stream/car/` is the car link. `app/nordjar.gradle` and `app/nordjar/` are what the build system does for us: manifest entries, resources, English only, the app id and the version.
- `hooks/`: one TOML file for one feature. The head of `ci/weave.py` explains the format.
- `brand/`: our pictures. `ci/apply.sh` finds each picture of Nightjar by its name and replaces it. It also puts our addresses in place of the source page and the issues page of Nightjar, and the name of this app in each place that reads the model of the phone. A file that needs the model is in its list `harmless`.
- `tests/`: PC tests and their stubs. `app.sh` runs the unit tests inside the app.
- `ci/`: tools, the source of Nightjar, `apply.sh`, `compile.sh`, `history.sh`, `update.sh`, `nightjar.version`, the certificate of the releases.
- `docs/`: protocol and test results.

## Commands

    python3 tests/test_weave.py && sh tests/update.sh   # python3 3.11, git, curl, jq, perl
    sh tests/run.sh && sh tests/run-ui.sh && sh tests/run-log.sh   # JDK; port 47800
    sh tests/delay.sh                    # needs python3, about 4 minutes; --no-probe: a car app without switches
    ci/tools.sh > tools.env              # load tools.env into the environment (see README)
    ci/nightjar.sh nightjar && sh build.sh "$PWD/nightjar"
    tests/app.sh "$PWD/nightjar"
    ci/history.sh v8.3.0 main            # tries our changes, without a build
    ci/compile.sh "$PWD/nightjar"        # after ci/apply.sh: compiles the Java code only

The workflow `history`, started by hand, does both for the newest releases and the main branch and writes one table.

## Change a file of Nightjar

1. First use the build system: `overlay/app/nordjar.gradle`, the manifest and the resources in `overlay/app/nordjar/`.
2. Else write a hook. Put a call at the start or the end of a function if possible. Use a short anchor. Use `$NAME` for each part that can change.
3. Put the logic into a file in `overlay/`. A hook only calls it.
4. Mark a feature with `lose` only if the app runs well without it. Then no file in `overlay/` can need what its hooks add. Its tests call `LeftOut.assumeIn`.
5. The car link, its picture, sound and touch, privacy and update safety never get `lose`.
6. Use the shortest header and anchor that are unique: `void perform(`, not all parameters. Put `$NAME` for each part that our code does not need. Do not read a local name of Nightjar if our code can get the value in another way. A wrong place is worse than no place.
7. `gone = "..."` is only for an edit that removes or replaces something of Nightjar. `ci/apply.sh` or the build must then check that the thing is gone.
8. `ci/apply.sh` needs a clean checkout. Build again from a clean checkout.

## A hook does not fit

1. Run `ci/update.sh [TAG]`. The report names the hook file, the edit and the lines that look most like the place.
2. Open the file of Nightjar at the new tag. Find where the code went.
3. Change `in` or `find` in the hook. If the old release must fit too, add `[[edit.or]]`.
4. If Nightjar removed the function, put the call at another place with the same effect, or remove the feature and tell it in `CHANGELOG.md`.
5. A line `### ...: note` in the report does not stop a build. Read it: the thing that a hook removes can be at a new place.
6. Run `ci/history.sh TAG`, then `ci/update.sh TAG`, build and run all tests.

## A new release of Nightjar

The workflow `nightjar` looks once a day. GitHub stops the schedule of a repository after 60 days without activity: then switch it on again under "Actions". A version tag without a release is started again the next day. If our changes fit and all tests pass, it raises the version, commits to `main`, tags and starts a pre-release. If not, it writes the issue "New release of Nightjar". To update by hand:

1. Run `ci/update.sh [TAG]`. Exit 0: ready. Exit 3: nothing new. Exit 4: our changes do not fit.
2. On exit 4, see "A hook does not fit".
3. Build and run all tests.
4. Look for logos and for the name "Nightjar" in the new app. Look for new places that send the model of the phone or go to a server of Nightjar.
5. Read the new settings of Nightjar. A setting for something that the car cannot do goes into `CarSettingRules`.
6. Put the new Nightjar version into README and THIRD-PARTY.md. Raise the version.

## A release

1. Set `version=` in `build.sh`. Add a part to `CHANGELOG.md` with the heading `## <version>`.
2. Push the tag `v<version>`. `release.yml` builds without a secret, then signs and publishes in the environment `release`.
3. Secrets of that environment: `ANDROID_KEYSTORE` (base64 of the key store, alias `debug`) and `ANDROID_KEYSTORE_PASSWORD` (store and key).

`versionName` is the version. `versionCode` is `(major*10000 + minor*100 + patch) * 10000 + versionCode of Nightjar` (`overlay/app/nordjar.gradle`). Never lower the version. No hook may touch the version lines.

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

- Make small steps, with one check for each. Write the test first where possible, see it fail, then see it pass.
- Think first and state each assumption. Write the least code. Change only what is necessary.
- For large work, give the parts to agents with roles (search, build, break, review). Two agents never write to the same files.
- An agent that did not write the code reviews it.
- Write all text in English in the style of ASD-STE100: short sentences, active voice, one term for one thing.
- Use skills and MCP servers where they help.
