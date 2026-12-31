#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Tests of ci/update.sh with a small made-up Nightjar, on a PC without network. Needs git, curl, jq.
set -eu
here=$(cd "$(dirname "$0")/.." && pwd)
t=$(mktemp -d)
trap 'rm -rf "$t"' EXIT
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.com GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.com
export GIT_CONFIG_GLOBAL=/dev/null NIGHTJAR_REPO="$t/upstream" NIGHTJAR_REPORT="$t/report.md"
unset GITHUB_OUTPUT

git init -q "$t/upstream"
cd "$t/upstream"
seq 1 30 > a.txt
release() { git add -A; git commit -qm "$1"; git tag "$1"; }
release v1.0.0
sed -i '1i new first line' a.txt; release v1.0.1        # our lines move
sed -i 's/^18$/eighteen/' a.txt; release v1.0.2         # a line next to ours changes: only a merge fits
sed -i 's/^15$/fifteen of Nightjar/' a.txt; release v1.0.3  # our line changes: conflict
git checkout -q v1.0.0; echo theirs > new.txt; release v1.0.4  # a file of the overlay exists now

fresh() {
    rm -rf "$t/ours"
    mkdir -p "$t/ours/ci" "$t/ours/patches" "$t/ours/overlay"
    cp "$here/ci/update.sh" "$t/ours/ci/"
    printf 'tag=v1.0.0\ncommit=%s\n' "$(git -C "$t/upstream" rev-parse v1.0.0)" > "$t/ours/ci/nightjar.version"
    git -C "$t/upstream" checkout -q v1.0.0
    sed -i 's/^15$/fifteen of NordJar/' "$t/upstream/a.txt"
    git -C "$t/upstream" -c core.abbrev=7 diff > "$t/ours/patches/a.patch"
    git -C "$t/upstream" checkout -q a.txt
    echo ours > "$t/ours/overlay/new.txt"
    sed 's/^15$/fifteen of NordJar/' "$t/upstream/a.txt" > "$t/ours/overlay/a.txt"  # an overlay file with a patch too
}
run() { git -C "$t/upstream" show "$1:a.txt" | sed 's/^15$/fifteen of NordJar/' > "$t/ours/overlay/a.txt"; code=0; sh "$t/ours/ci/update.sh" -d "$t/out" --any-tag "$1" > "$t/log" 2>&1 || code=$?; }
is() { [ "$code" = "$1" ] || { echo "FAIL: $2: exit $code"; cat "$t/log"; exit 1; }; }
has() { grep -q "$1" "$2" || { echo "FAIL: '$1' is not in $2"; cat "$2"; exit 1; }; }

fresh; run v1.0.0; is 3 "the same tag"
for tag in v1.0.1 v1.0.2; do
    fresh; cp "$t/ours/patches/a.patch" "$t/before"; run $tag; is 0 $tag
    has "^tag=$tag\$" "$t/ours/ci/nightjar.version"
    has 'fifteen of NordJar' "$t/out/a.txt"
    has ours "$t/out/new.txt"
    ! cmp -s "$t/before" "$t/ours/patches/a.patch" || { echo "FAIL: $tag: patch not written again"; exit 1; }
    git -C "$t/out" checkout -q . && git -C "$t/out" apply --check "$t/ours/patches/a.patch"
done
has '^merged: a.patch' "$t/log"
fresh; run v1.0.3; is 4 conflict
has 'fifteen of Nightjar' "$t/report.md"
has 'a.patch' "$t/report.md"
has '^tag=v1.0.0$' "$t/ours/ci/nightjar.version"
fresh; run v1.0.4; is 4 "a new file of Nightjar"
has 'overlay/new.txt' "$t/report.md"
fresh; code=0; sh "$t/ours/ci/update.sh" -d "$t/out" 'v1.0.1-rc.1' > "$t/log" 2>&1 || code=$?; is 1 "a candidate without --any-tag"
echo "update.sh: all tests passed"
