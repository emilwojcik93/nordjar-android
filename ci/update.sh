#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Moves our changes to another release of Nightjar.
#
#   ci/update.sh [-d FOLDER] [--any-tag] [TAG]
#
# Without TAG it takes the newest stable release. TAG must also be a stable release; --any-tag permits each tag
# (for tries on a PC only). The checkout with our changes goes into FOLDER (default "nightjar"; it is deleted first).
# If ci/apply.sh puts our changes in, the script writes ci/nightjar.version. NIGHTJAR_REPORT: the file for the report
# (default nightjar-report.md): a conflict, or the features that are left out.
#
# Exit: 0 ready, 3 nothing new, 4 our changes do not fit, 1 or another number: error.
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
git -C "$dir" fetch --quiet --depth 1 "$repo" "$commit" || die "cannot fetch $commit"
git -C "$dir" -c advice.detachedHead=false checkout --quiet "$commit"

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
code=0
"$here/ci/apply.sh" "$dir" "$tmp/report" || code=$?
if [ "$code" = 4 ]; then
    {
        printf 'Our changes do not fit Nightjar %s (commit %s). They fit %s.\n\n' "$tag" "$commit" "$old_tag"
        cat "$tmp/report"
    } > "$report"
    echo "report: $report"
    exit 4
fi
[ "$code" = 0 ] || die "apply.sh: exit $code"
cp "$tmp/report" "$report"
printf 'tag=%s\ncommit=%s\n' "$tag" "$commit" > "$here/ci/nightjar.version"
echo "ready: $dir"
