#!/usr/bin/env bash
# Check the latest stable source tree without executing its build scripts or
# changing the pinned archive, its checksum or the developer's patched tree.
set -euo pipefail
cd "$(dirname "$0")/../.."
latest=$(gh api repos/netbirdio/netbird/releases/latest --jq .tag_name)
[[ $latest =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]]
pinned=$(<appctr/NETBIRD_VERSION)
echo "NetBird pinned $pinned, latest $latest"
if [[ $latest != "$pinned" ]]; then
    echo "::warning::NetBird $latest is available. Review its source and archive digest before changing the pin."
fi
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
curl -fsSL --retry 3 "https://github.com/netbirdio/netbird/archive/refs/tags/$latest.tar.gz" -o "$scratch/source.tar.gz"
digest=$(sha256sum "$scratch/source.tar.gz" | cut -d' ' -f1)
echo "$digest  $latest"
if [[ $latest == "$pinned" ]]; then
    [[ "$digest" == "$(awk -v v="$pinned" '$2 == v { print $1 }' appctr/NETBIRD_SHA256)" ]]
fi
mkdir "$scratch/src"
tar -xzf "$scratch/source.tar.gz" --strip-components=1 -C "$scratch/src"
failed=0
for file in appctr/patches/*.patch; do
    if ! patch -p1 --batch --forward -F0 -d "$scratch/src" <"$file" >"$scratch/patch.log" 2>&1; then
        echo "::error file=$file::Cannot apply to $latest"
        cat "$scratch/patch.log"
        failed=1
    else
        echo "Applied $file"
    fi
done
exit "$failed"
