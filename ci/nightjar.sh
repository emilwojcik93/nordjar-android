#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Gets the version of Nightjar that our patches fit (ci/nightjar.version): ci/nightjar.sh FOLDER
set -eu
dir=${1:?usage: nightjar.sh FOLDER}
version=$(cd "$(dirname "$0")" && pwd)/nightjar.version
tag=$(sed -n 's/^tag=//p' "$version")
commit=$(sed -n 's/^commit=//p' "$version")
rm -rf "$dir"
git clone --quiet --depth 1 --branch "$tag" https://github.com/RamazanKara/nightjar.git "$dir"
[ "$(git -C "$dir" rev-parse HEAD)" = "$commit" ] || { echo "$tag is not $commit any more" >&2; exit 1; }
