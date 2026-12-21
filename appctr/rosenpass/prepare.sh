#!/usr/bin/env bash
# Run after applying NetBird patches. Keep the Go module cache pristine and
# the unmodified NetBird go.sum as the trust anchor for the module archive.
set -euo pipefail
cd "$(dirname "$0")/.."
# Prepare one pinned local dependency at a time. Never modify the Go cache.
case ${2:-rosenpass} in
    rosenpass)
        patches=rosenpass
        module=cunicu.li/go-rosenpass
        version=v0.5.42 ;;
    wireguard)
        patches=wireguard
        module=github.com/netbirdio/wireguard-go
        version=v0.0.0-20261021152105-0de46b309cdb ;;
    *) exit 2 ;;
esac
target=${patches}_src
replace="replace $module => ../$target"

if ! awk -v m="$module" -v v="$version" '$1 == m && $2 == v {found=1} END{exit !found}' netbird_src/go.mod; then
    echo "Expected $module $version in NetBird. Review the $patches patches." >&2
    exit 1
fi

stamp=$(sha256sum rosenpass/prepare.sh "$patches"/*.patch netbird_orig/go.sum | sha256sum | cut -d' ' -f1)
if [[ ${1:-} == --clean || ! -f $target/go.mod || $(cat "$target/.patch_stamp" 2>/dev/null || true) != "$stamp" ]]; then
    mkdir -p tmp
    tmp=$(mktemp -d "$PWD/tmp/$patches.XXXXXXXX")
    trap 'chmod -R u+w "$tmp" && rm -rf "$tmp"' EXIT
    printf 'module birdsocks.local/prepare\n\ngo 1.24.0\n\nrequire %s %s\n' "$module" "$version" > "$tmp/go.mod"
    awk -v m="$module" -v v="$version" '$1 == m && ($2 == v || $2 == v "/go.mod") {print}' netbird_orig/go.sum > "$tmp/go.sum"
    if [[ $(wc -l < "$tmp/go.sum") != 2 ]]; then
        echo "Missing pinned checksums for $module $version" >&2
        exit 1
    fi

    # Go verifies the zip against NetBird's pinned module hash even on a
    # warm build. Use a private cache, with the regular cache as a read-only proxy.
    (
        export GOWORK=off
        cache=$(go env GOMODCACHE)
        goroot=$(go env GOROOT)
        if [[ -f "$cache/cache/download/$module/@v/$version.zip" ]]; then
            export GOPROXY="file://$cache/cache/download,$(go env GOPROXY)"
        fi
        cd "$tmp"
        GOROOT="$goroot" GOTOOLCHAIN=local GOMODCACHE="$tmp/cache" "$goroot/bin/go" mod download "$module"
    )
    src="$tmp/cache/$module@$version"
    chmod -R u+w "$src"
    for patchfile in "$patches"/*.patch; do
        patch -p1 --batch --forward -F0 -d "$src" < "$patchfile"
    done
    echo "$stamp" > "$src/.patch_stamp"
    rm -rf "$target"
    mv "$src" "$target"
fi

if ! grep -Fxq "$replace" netbird_src/go.mod; then
    printf '\n%s\n' "$replace" >> netbird_src/go.mod
fi
