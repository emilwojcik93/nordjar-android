#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Tests of ci/update.sh, ci/apply.sh and ci/history.sh with a small made-up Nightjar, on a PC without network.
# Needs git, curl, jq, python3, perl. The hooks engine has its own tests (test_weave.py).
set -eu
here=$(cd "$(dirname "$0")/.." && pwd)
t=$(mktemp -d)
trap 'rm -rf "$t"' EXIT
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.com GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.com
export GIT_CONFIG_GLOBAL=/dev/null NIGHTJAR_REPO="$t/upstream" NIGHTJAR_REPORT="$t/report.md"
unset GITHUB_OUTPUT

res=app/src/main/res
git init -q -b main "$t/upstream"
cd "$t/upstream"
git config uploadpack.allowFilter true
mkdir -p app/src/main/java $res/values $res/drawable $res/drawable-xhdpi $res/mipmap-mdpi
echo "android {}" > app/build.gradle
printf 'class A {\n    void a() {\n        one();\n        two();\n    }\n}\n' > app/src/main/java/A.java
printf '<resources>\n    <string name="app">Nightjar</string>\n</resources>\n' > $res/values/strings.xml
echo theirs > $res/drawable/ic_nightjar_foreground.xml
echo pixels > $res/drawable-xhdpi/atv_banner.png
echo pixels > $res/mipmap-mdpi/ic_launcher.png
mkdir -p app/src/main/java/com/limelight/computers app/src/main/java/com/limelight/utils
cat > app/src/main/java/com/limelight/utils/Links.java <<'T'
String source = "https://github.com/RamazanKara/nightjar";
String form = "https://github.com/RamazanKara/nightjar/issues/new?template=x.yml";
String help = "https://github.com/RamazanKara/nightjar/blob/main/docs/";
T
echo 'String model = Build.MODEL;' > app/src/main/java/com/limelight/utils/CrashCapture.java
release() { git add -A; git commit -qm "$1"; git tag "$1"; }
release v1.0.0
sed -i '1i // a new first line' app/src/main/java/A.java; echo 'String m = Build.MODEL;' > app/src/main/java/com/limelight/New.java; echo theirs > $res/drawable/ic_nightjar_new.xml; release v1.0.1
sed -i 's/two();/zwei();/' app/src/main/java/A.java; release v1.0.2      # the feature with "lose" does not fit
sed -i 's/one();/eins();/' app/src/main/java/A.java; release v1.0.3      # the feature that must be there does not fit
git checkout -q v1.0.0; echo theirs > new.txt; release v1.0.4            # a file of the overlay exists now
git checkout -q -f main

fresh() {
    rm -rf "$t/ours"
    mkdir -p "$t/ours/ci" "$t/ours/hooks" "$t/ours/overlay"
    cp "$here/ci/update.sh" "$here/ci/apply.sh" "$here/ci/history.sh" "$here/ci/weave.py" "$t/ours/ci/"
    cp -R "$here/brand" "$t/ours/"
    printf 'tag=v1.0.0\ncommit=%s\n' "$(git -C "$t/upstream" rev-parse v1.0.0)" > "$t/ours/ci/nightjar.version"
    echo ours > "$t/ours/overlay/new.txt"
    cat > "$t/ours/hooks/build.toml" <<'T'
why = "build"
[[edit]]
file = "app/build.gradle"
end = "apply from: 'nordjar.gradle'"
T
    cat > "$t/ours/hooks/must.toml" <<'T'
why = "must"
[[edit]]
file = "app/src/main/java/A.java"
in = "void a()"
find = "one();"
after = "Ours.one();"
T
    cat > "$t/ours/hooks/extra.toml" <<'T'
why = "extra"
lose = "No extra."
[[edit]]
file = "app/src/main/java/A.java"
find = "two();"
after = "Ours.two();"
T
}
run() { code=0; sh "$t/ours/ci/update.sh" -d "$t/out" --any-tag "$1" > "$t/log" 2>&1 || code=$?; }
fail() { echo "FAIL: $*"; cat "$t/log"; exit 1; }
is() { [ "$code" = "$1" ] || fail "$2: exit $code"; }
has() { grep -q -- "$1" "$2" || fail "'$1' is not in $2"; }

fresh; run v1.0.0; is 3 "the same tag"
fresh; run v1.0.1; is 0 "lines that move"
has '^tag=v1.0.1$' "$t/ours/ci/nightjar.version"
has 'Ours.one();' "$t/out/app/src/main/java/A.java"
has 'Ours.two();' "$t/out/app/src/main/java/A.java"
has ours "$t/out/new.txt"
has "apply from: 'nordjar.gradle'" "$t/out/app/build.gradle"
has '>NordJar<' "$t/out/$res/values/strings.xml"
links=$t/out/app/src/main/java/com/limelight/utils/Links.java
has 'source = "https://github.com/emilwojcik93/nordjar-android";' "$links"
has 'form = "https://github.com/emilwojcik93/nordjar-android/issues/new";' "$links"
has 'help = "https://github.com/RamazanKara/nightjar/blob/main/docs/";' "$links"
has '^### note: A new place reads the phone model and gets the name of this app: New.java$' "$t/report.md"
! grep -q CrashCapture "$t/report.md" || fail "a harmless file is in the report"
! grep -q theirs "$t/out/$res/drawable/ic_nightjar_foreground.xml" "$t/out/$res/drawable/ic_nightjar_new.xml" || fail "a picture stayed"
[ ! -e "$t/out/$res/drawable-xhdpi/atv_banner.png" ] && [ -f "$t/out/$res/drawable/atv_banner.xml" ] || fail "banner"
[ ! -e "$t/out/$res/mipmap-mdpi/ic_launcher.png" ] && [ -f "$t/out/$res/mipmap-anydpi/ic_launcher.xml" ] || fail "icon"

fresh; run v1.0.2; is 0 "a feature with lose"
has '^### extra: left out. No extra.' "$t/report.md"
has '^extra$' "$t/out/app/nordjar-left-out.txt"
fresh; run v1.0.3; is 4 "a feature that must be there"
has '^### must: does not fit' "$t/report.md"
has 'eins();' "$t/report.md"
has '^tag=v1.0.0$' "$t/ours/ci/nightjar.version"
git -C "$t/upstream" checkout -q v1.0.0
echo 'String m = Build.MODEL;' > "$t/upstream/app/src/main/java/com/limelight/computers/Invites.java"
git -C "$t/upstream" add -A; git -C "$t/upstream" commit -qm v1.0.5; git -C "$t/upstream" tag v1.0.5
printf 'import static android.os.Build.MODEL;\nString m = MODEL;\n' > "$t/upstream/app/src/main/java/com/limelight/Other.java"
git -C "$t/upstream" add -A; git -C "$t/upstream" commit -qm v1.0.6; git -C "$t/upstream" tag v1.0.6
fresh; run v1.0.5; is 0 "a file that sends the model of the phone"
has 'String m = net.ihuprobe.stream.car.Install.clientName();' "$t/out/app/src/main/java/com/limelight/computers/Invites.java"
has 'String model = Build.MODEL;' "$t/out/app/src/main/java/com/limelight/utils/CrashCapture.java"
fresh; run v1.0.6; is 4 "the model of the phone in an unknown form"
fresh; run v1.0.4; is 4 "a new file of Nightjar"
has 'overlay/new.txt' "$t/report.md"
fresh; code=0; sh "$t/ours/ci/update.sh" -d "$t/out" 'v1.0.1-rc.1' > "$t/log" 2>&1 || code=$?; is 1 "a candidate without --any-tag"
fresh; code=0; sh "$t/ours/ci/history.sh" v1.0.1 v1.0.2 v1.0.3 > "$t/log" 2>&1 || code=$?; is 4 "history"
has '^v1.0.1: 3 of 3 fit; left out: none ; do not fit: none; notes: A new place' "$t/log"
has '^v1.0.2: 2 of 3 fit; left out: extra ; do not fit: none; notes: ' "$t/log"
has '^v1.0.3: 1 of 3 fit; left out: extra ; do not fit: must ; notes: ' "$t/log"
echo "update.sh: all tests passed"
