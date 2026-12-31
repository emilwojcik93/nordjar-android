#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Puts all our changes into a clean checkout of Nightjar: hooks, new files, name, pictures, checks. It needs git,
# Python 3.11 and perl, but no Android SDK and no network.
#
#   ci/apply.sh SOURCE [REPORT]
#
# Exit: 0 done, 4 our changes do not fit (see REPORT; SOURCE is not usable then), 1 or another number: error.
# A feature with "lose" can be left out with exit 0: REPORT names it, and SOURCE/app/nordjar-left-out.txt lists it.
set -eu
here=$(cd "$(dirname "$0")/.." && pwd)
src=${1:?usage: apply.sh SOURCE [REPORT]}
report=${2:-$(mktemp)}
case $report in /*) ;; *) report=$PWD/$report ;; esac
cd "$src"
if [ -e app/nordjar.gradle ] || [ -n "$(git status --porcelain)" ]; then
    echo "the checkout is not clean" >&2
    exit 1
fi
bad=0
misfit() {
    # The text can come from Nightjar: indented in a block, it stays text.
    { printf '### %s: does not fit\n\n~~~~~~\n' "$1"; printf '%s\n' "$2" | sed 's/^/    /'; printf '~~~~~~\n\n'; } >> "$report"
    echo "DOES NOT FIT: $1: $2"
    bad=4
}
# A note does not stop a build. Its text can have names from Nightjar: only plain characters go into the line.
note() {
    printf '### note: %s\n\n' "$(printf '%s' "$1" | tr -cd 'A-Za-z0-9 _.:/-')" >> "$report"
    echo "note: $1"
}

# Hooks: calls inside the code of Nightjar.
: > "$report"
code=0
python3 "$here/ci/weave.py" "$here/hooks" . --report "$report" || code=$?
case $code in
    0) ;;
    4) bad=4 ;;
    *) exit "$code" ;;
esac

# The model of the phone stays on the phone. Each place that reads it gets the name of this app instead, also a place
# that a new Nightjar adds. A file in "harmless" keeps it: for a report that the person shares, or for a rule of the
# decoder or of a controller. "known" are the places that send a name; another one is a note.
java=app/src/main/java/com/limelight
harmless='binding/input/ControllerDeviceClassifier.java binding/video/MediaCodecCapabilities.java
 binding/video/MediaCodecLowLatencyOptions.java GameOverlays.java LatencyBenchmarkActivity.java utils/CrashCapture.java
 utils/ProblemReport.java'
known='nvstream/http/NvHTTP.java computers/HostActions.java computers/HostFlowRoutes.java computers/Invites.java
 computers/PrivateNetworks.java computers/WakeRelayService.java'
for f in $(grep -rlE '\bBuild\s*\.\s*MODEL\b|import static android\.os\.Build\.(MODEL|\*)' app/src/main/java | sort); do
    name=${f#"$java"/}
    if printf '%s\n' $harmless | grep -qxF "$name"; then continue; fi
    if grep -qE 'import static android\.os\.Build\.(MODEL|\*)' "$f"; then
        misfit private-name "$name reads the model of the phone in a form that ci/apply.sh does not know."
        continue
    fi
    perl -0777 -pi -e 's/(?<![\w.])(?:android\.os\.)?Build\s*\.\s*MODEL\b/net.ihuprobe.stream.car.Install.clientName()/g' "$f"
    if ! printf '%s\n' $known | grep -qxF "$name"; then
        note "A new place reads the phone model and gets the name of this app: $name"
    fi
done
grep -rqF 'Install.clientName()' app/src/main/java || misfit private-name "No place sends the name of this app."

# Addresses of Nightjar that a person opens: its source page and its issues. Ours take their place. The help pages and the
# releases of the computer program stay: the app reads them.
ours=https://github.com/emilwojcik93/nordjar-android
theirs='https://github\.com/RamazanKara/nightjar'
files=$(grep -rlE "$theirs(/?[\"<]|/issues)" app/src/main/java app/src/main/res || true)
if [ -n "$files" ]; then
    OURS=$ours perl -pi -e 's{https://github\.com/RamazanKara/nightjar/issues(?:/new(?:\?[^"<\s]*)?)?(?=["<])}{$ENV{OURS}/issues/new}g;
        s{(?<=[">])https://github\.com/RamazanKara/nightjar/?(?=["<])}{$ENV{OURS}}g' $files
fi
grep -rqF "\"$ours\"" app/src/main/java app/src/main/res \
    || note "No link to the source of this app: check the page about the app."
for f in $(grep -rlE "\"$theirs(\"|/[^\"]*\")" app/src/main/java app/src/main/res | sort); do
    if grep -E "\"$theirs(\"|/[^\"]*\")" "$f" | grep -qvE '/(blob|releases|raw)/'; then
        note "An address of Nightjar is in $f"
    fi
done

# New files. None may hide a file of Nightjar.
for f in $(cd "$here/overlay" && find . -type f | sed 's|^\./||' | sort); do
    if [ -e "$f" ]; then misfit "overlay/$f" "Nightjar has a file with this name now."; fi
done
cp -R "$here/overlay/." .

# The name: the texts of the app say NordJar. The names of styles keep "Nightjar": the code uses them.
for f in app/src/*/res/values*/*.xml; do
    case $f in app/src/test*|app/src/androidTest*) continue ;; esac
    perl -pi -e 's/(?:(?<=\\n)|(?<![.\w\/]))Nightjar(?=s?\b)(?!\.\w)/NordJar/g' "$f"
    # The donation page is that of the author of Nightjar: the button says so.
    perl -pi -e 's/>Support development</>Support Nightjar</' "$f"
done

# The pictures: each picture of Nightjar gets ours, found by its name or by the note of its generator.
# A new picture of Nightjar with such a name gets ours too.
res=app/src/main/res
pictures=$({
    find $res -type f \( -path '*/drawable*/*' -o -path '*/mipmap*/*' \) \
        \( -name '*nightjar*' -o -name 'atv_banner*' -o -name 'ic_launcher*' \)
    grep -rl 'nightjar\.svg' $res/drawable* $res/mipmap* 2> /dev/null || true
} | sort -u)
[ -n "$pictures" ] || misfit pictures "No picture of Nightjar is in $res."
for f in $pictures; do
    name=${f##*/}
    case $f in
        *foreground*|*monochrome*) ours=foreground ;;
        *banner*) ours=banner ;;
        */mipmap-anydpi-v*/ic_launcher*) ours=launcher-v26 ;;
        */ic_launcher*) ours=launcher ;;
        *) ours=icon ;;
    esac
    case $name in
        *.xml) cp "$here/brand/$ours.xml" "$f" ;;
        *)
            # A picture of pixels gives way to our drawing with the same name, so each use of the name stays good.
            rm "$f"
            case $ours in
                launcher*) to=$res/mipmap-anydpi/${name%%.*}.xml ;;
                *) to=$res/drawable/${name%%.*}.xml ;;
            esac
            mkdir -p "${to%/*}"
            [ -f "$to" ] || cp "$here/brand/$ours.xml" "$to"
            ;;
    esac
done

# Checks: no text of the app names Nightjar, except the button for its author.
# A comment does not count, nor a translation: the app is in English.
left=$(perl -0777 -ne 's/<!--.*?-->//sg; print "$ARGV: $1\n" while />([^<>]*(?:(?<=\\n)|(?<![.\w\/]))Nightjar(?!\.\w)[^<>]*)</g' app/src/main/res/values*/*.xml \
    | grep -v -e ': Support Nightjar$' -e '/values-[a-z][a-z][-/]' || true)
[ -z "$left" ] || misfit name "A text of the app still names Nightjar:
$left"

[ "$bad" = 0 ] || { echo "our changes do not fit; report: $report"; exit 4; }
# The features that were left out, for the tests inside the app. For build.sh this file says that all is in.
sed -n 's/^### \([^:]*\): left out\..*/\1/p' "$report" > app/nordjar-left-out.txt
echo "our changes are in $src"
