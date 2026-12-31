#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Moves our changes to another release of Nightjar.
#
#   ci/update.sh [-d FOLDER] [--any-tag] [TAG]
#
# Without TAG it takes the newest stable release. TAG must also be a stable release; --any-tag permits each tag
# (for tries on a PC only). The checkout with our changes goes into FOLDER (default "nightjar"; it is deleted first).
# If each patch fits, the script writes ci/nightjar.version and the patches that changed. It never guesses at a
# conflict. NIGHTJAR_REPORT: the file for the report of a conflict (default nightjar-report.md).
#
# Exit: 0 ready, 3 nothing new, 4 a patch or a new file does not fit, 1 or another number: error.
set -eu
here=$(cd "$(dirname "$0")/.." && pwd)
repo=${NIGHTJAR_REPO:-https://github.com/RamazanKara/nightjar.git}
api=https://api.github.com/repos/RamazanKara/nightjar/releases
dir=nightjar any= want=
report=${NIGHTJAR_REPORT:-nightjar-report.md}
die() { echo "$*" >&2; exit 1; }
while [ $# -gt 0 ]; do
    case $1 in
        -d) dir=$2; shift ;;
        --any-tag) any=1 ;;
        -*) die "usage: update.sh [-d FOLDER] [--any-tag] [TAG]" ;;
        *) want=$1 ;;
    esac
    shift
done
old_tag=$(sed -n 's/^tag=//p' "$here/ci/nightjar.version")
old_commit=$(sed -n 's/^commit=//p' "$here/ci/nightjar.version")

# The tag of a release that is published and stable, else nothing.
stable() {
    json=$(curl -sSf --retry 3 ${GH_TOKEN:+-H "Authorization: Bearer $GH_TOKEN"} "$api/$1") || return 1
    printf '%s' "$json" | jq -r 'select(.draft == false and .prerelease == false) | .tag_name'
}
if [ -z "$want" ]; then
    tag=$(stable latest) || die "cannot read the releases of Nightjar"
elif [ -n "$any" ]; then
    tag=$want
else
    printf '%s\n' "$want" | grep -Eqx 'v[0-9]+\.[0-9]+\.[0-9]+' || die "not the tag of a stable release: $want"
    tag=$(stable "tags/$want") || die "no release $want"
    [ "$tag" = "$want" ] || die "$want is not a stable release"
fi
printf '%s\n' "$tag" | grep -Eqx 'v[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.]+)?' || die "unexpected tag: $tag"
[ "$tag" != "$old_tag" ] || { echo "nothing new: $tag"; exit 3; }
# Without TAG, never go back to an older version.
if [ -z "$want" ] && [ "$(printf '%s\n%s\n' "$tag" "$old_tag" | sort -V | tail -1)" = "$old_tag" ]; then
    echo "nothing new: $tag is older than $old_tag"
    exit 3
fi

commit=$(git ls-remote "$repo" "refs/tags/$tag" "refs/tags/$tag^{}" | sort -k2 | tail -1 | cut -f1)
[ -n "$commit" ] || die "no tag $tag"
echo "Nightjar $tag is $commit (now $old_tag)"
if [ -n "${GITHUB_OUTPUT:-}" ]; then printf 'tag=%s\ncommit=%s\n' "$tag" "$commit" >> "$GITHUB_OUTPUT"; fi

rm -rf "$dir"
git init --quiet "$dir"
# The old commit too: a three-way merge needs the old files.
git -C "$dir" fetch --quiet --depth 1 "$repo" "$commit" "$old_commit" || die "cannot fetch $commit and $old_commit"
git -C "$dir" -c advice.detachedHead=false checkout --quiet "$commit"

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
: > "$tmp/bad"
for p in "$here"/patches/*.patch; do
    files=$(git apply --numstat "$p" | cut -f3)
    if git -C "$dir" apply --check "$p" 2> /dev/null; then
        git -C "$dir" apply "$p"
    elif git -C "$dir" -c merge.conflictStyle=diff3 apply --3way "$p" 2> "$tmp/err"; then
        echo "merged: ${p##*/}"
    else
        echo "DOES NOT FIT: ${p##*/}"
        {
            printf '\n### %s\n\n~~~~~~\n' "${p##*/}"
            cat "$tmp/err"
            git -C "$dir" diff -- $files | head -n 120
            printf '~~~~~~\n'
        } >> "$tmp/bad"
        git -C "$dir" reset --quiet HEAD -- $files
        git -C "$dir" checkout --quiet HEAD -- $files 2> /dev/null || true
    fi
done
# A new file of ours must not hide a file of Nightjar. A file that also has a patch is safe: the patch shows a change.
for p in "$here"/patches/*.patch; do git apply --numstat "$p" | cut -f3; done > "$tmp/patched"
for f in $(cd "$here/overlay" && find . -type f | sed 's|^\./||' | sort); do
    if git -C "$dir" cat-file -e "HEAD:$f" 2> /dev/null && ! grep -qxF "$f" "$tmp/patched"; then
        printf '\n### overlay/%s\n\nNightjar has a file with this name now.\n' "$f" >> "$tmp/bad"
    fi
done
# A picture of ours in brand/ replaces one of Nightjar: that one must still be there. The banner is a PNG there.
if [ -d "$here/brand" ]; then
    for f in $(cd "$here/brand" && find . -type f | sed 's|^\./||' | sort); do
        if [ "${f##*/}" != atv_banner.xml ] && ! git -C "$dir" cat-file -e "HEAD:$f" 2> /dev/null; then
            printf '\n### brand/%s\n\nNightjar has no file with this name now.\n' "$f" >> "$tmp/bad"
        fi
    done
fi
if [ -s "$tmp/bad" ]; then
    {
        printf 'Our changes do not fit Nightjar %s (commit %s). They fit %s.\n' "$tag" "$commit" "$old_tag"
        cat "$tmp/bad"
    } > "$report"
    echo "report: $report"
    exit 4
fi
cp -R "$here/overlay/." "$dir/"

# Write a patch again if the lines around it moved.
for p in "$here"/patches/*.patch; do
    files=$(git apply --numstat "$p" | cut -f3)
    git -C "$dir" add --intent-to-add -- $files
    git -C "$dir" -c core.abbrev=7 -c diff.noprefix=false -c diff.mnemonicPrefix=false \
        diff --no-ext-diff HEAD -- $files > "$tmp/patch"
    if [ ! -s "$tmp/patch" ]; then
        echo "Nightjar has this change now, patch removed: ${p##*/}"
        rm "$p"
    elif ! cmp -s "$tmp/patch" "$p"; then
        echo "written again: ${p##*/}"
        cp "$tmp/patch" "$p"
    fi
done
git -C "$dir" reset --quiet
printf 'tag=%s\ncommit=%s\n' "$tag" "$commit" > "$here/ci/nightjar.version"
echo "ready: $dir"
