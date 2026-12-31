#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Tries ci/apply.sh on releases of Nightjar, without a build. One line for each. It needs what apply.sh needs, and network.
#
#   ci/history.sh [-n COUNT] [REF...]
#
# Without REF: the newest COUNT stable releases (default 8) and the main branch. NIGHTJAR_REPO: another source.
# Exit: 0 our changes fit each REF (a feature with "lose" can be left out), 4 not so, 1 or another number: error.
set -eu
here=$(cd "$(dirname "$0")/.." && pwd)
repo=${NIGHTJAR_REPO:-https://github.com/RamazanKara/nightjar.git}
count=8
if [ "${1:-}" = -n ]; then count=$2; shift 2; fi
if [ $# = 0 ]; then
    tags=$(git ls-remote --tags --refs "$repo" | sed -n 's|.*refs/tags/\(v[0-9]*\.[0-9]*\.[0-9]*\)$|\1|p' | sort -V | tail -n "$count")
    [ -n "$tags" ] || { echo "no releases in $repo" >&2; exit 1; }
    set -- $tags main
fi
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

# One try: its line goes to $tmp/N.line.
try() {
    d=$tmp/$1
    git init -q "$d"
    git -C "$d" remote add origin "$repo"
    if ! { git -C "$d" fetch -q --depth 1 --filter=blob:limit=150k origin "$2" \
            && git -C "$d" -c advice.detachedHead=false checkout -q FETCH_HEAD; }; then
        echo "$2: cannot get it" > "$tmp/$1.line"
        return 0
    fi
    code=0
    "$here/ci/apply.sh" "$d" "$tmp/$1.md" > "$tmp/$1.log" 2>&1 || code=$?
    if [ "$code" != 0 ] && [ "$code" != 4 ]; then
        echo "$2: error $code: $(tail -n 1 "$tmp/$1.log")" > "$tmp/$1.line"
        return 0
    fi
    fit=$(sed -n 's/^\([0-9]* of [0-9]*\) features fit.*/\1/p' "$tmp/$1.log")
    lost=$(sed -n 's/^### \([^:]*\): left out\..*/\1/p' "$tmp/$1.md" | tr '\n' ' ')
    bad=$(sed -n 's/^### \([^:]*\): does not fit$/\1/p' "$tmp/$1.md" | tr '\n' ' ')
    # A note of a hook has its name; a note of apply.sh has a text.
    notes=$(sed -n -e 's/^### \([^:]*\): note$/\1/p' -e 's/^### note: //p' "$tmp/$1.md" | tr '\n' ' ')
    echo "$2: $fit fit; left out: ${lost:-none }; do not fit: ${bad:-none}${notes:+; notes: $notes}" > "$tmp/$1.line"
    rm -rf "$d"
}

n=0
for ref in "$@"; do
    n=$((n + 1))
    try $n "$ref" &
    [ $((n % 4)) != 0 ] || wait
done
wait
code=0
i=0
while [ $i -lt $n ]; do
    i=$((i + 1))
    cat "$tmp/$i.line"
    grep -qE 'do not fit: none(;|$)' "$tmp/$i.line" || code=4
done
exit $code
