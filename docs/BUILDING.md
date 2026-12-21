# Building BirdSocks

## What gets built

* **`libnetbird.so`** — the NetBird daemon: NetBird's `client/server` behind our
  entry point `appctr/birdsocksd`, built from the release pinned in
  `appctr/NETBIRD_VERSION` (checked against `appctr/NETBIRD_SHA256`) with the
  patches in `appctr/patches/`. It is a static `GOOS=linux` binary, one per ABI,
  that the app runs as its own process.
* **`appctr.aar`** — the gomobile bridge (`appctr/*.go`): starts the daemon and
  talks to its gRPC API.
* **`libhev-socks5-tunnel.so`** — the VPN mode's tunnel, from the
  `app/src/main/jni/hev-socks5-tunnel` submodule, built by Gradle's ndkBuild.
* **`libbyedpi.so`** — ByeDPI (`app/src/main/jni/byedpi`), also built by ndkBuild.
* **The APK** — Kotlin and Compose, with all of the above.

The daemon and bridge use the Go version from `appctr/go.mod`. The local HEV
adapter returns a startup result to Kotlin. An upstream prebuilt library
has a different JNI signature. To test HEV and ByeDPI on Linux, set
`JAVA_HOME` and run `sh app/src/test/jni/check.sh` from the repository root.

## Steps

```bash
git clone --recursive https://github.com/bropines/birdsocks.git && cd birdsocks
# an existing clone: git submodule update --init
export ANDROID_HOME=~/android-sdk ANDROID_NDK_HOME=~/android-sdk/ndk/28.2.13676358
cd appctr && bash build.sh && cd ..      # TS_ABIS=arm64-v8a builds one ABI
./gradlew app:assembleDebug              # installs beside a release (.dev)
```

`build.sh` needs Go (the version in `appctr/go.mod`), unzip and the NDK.
It builds temporary copies of gomobile and gobind if the installed versions
differ from x/mobile in go.mod. Each JNI library must use the patched NetBird
tree so the bridge and daemon agree on the RPC fields.
Run it after every Go or patch change: the APK only packages what it built.

A release build needs a keystore:

```bash
KEYSTORE_FILE="$PWD/birdsocks.jks" KEYSTORE_PASSWORD=... \
KEY_ALIAS=... KEY_PASSWORD=... ./gradlew app:assembleRelease
```

It makes one APK per ABI and a universal one; `-PtargetAbi=arm64-v8a` builds
only that ABI. The whole release procedure: [`RELEASING.md`](RELEASING.md).

## Preparing F-Droid metadata

Run `python3 -B scripts/ci/fdroid_metadata.py --draft` to preview a recipe.
It contains `RELEASE_COMMIT_REQUIRED` until the release is tagged. Once the
tag and four signed APKs are public, run the script without `--draft` in a
clean checkout of the tag. Write the output to
`metadata/io.github.bropines.birdsocks.yml` in a separate fdroiddata checkout
and check it with the F-Droid tools.

For comparison use the same Go version, NDK and working directory
`/home/vagrant/build/io.github.bropines.birdsocks` as release CI.
When using `-PtargetAbi`, select the named split. Keeping the additional
universal output preserves manifest ordering. Store installs turn off
updates at runtime through `UpdateChannel`. Setting `-PselfUpdate=false`
changes the binary. Verify each pair with
`apksigcopier compare --unsigned signed.apk unsigned.apk`.

## Changing the daemon

Edit `appctr/netbird_src/`, then regenerate the patches:

```bash
bash appctr/patches/recreate_patches.sh
```

It diffs against the pristine `appctr/netbird_orig/` and names each patch's
files; add a `make_patch` line for a new one. Patches must apply with
`patch -p1 -F0`.

`build.sh --prepare` also verifies go-rosenpass v0.5.42 against NetBird's
original `go.sum` and applies `appctr/rosenpass/*.patch` in a private copy.
Keep transport and lifecycle changes in those patches. The regeneration
script handles only NetBird, including patches 13 (netstack) and 14 (status).
Use `bash appctr/build.sh --prepare --clean` to recreate both trees after
saving your edits.

The optional strict Rosenpass guard lives in NetBird patch 15 and `appctr/wireguard/guard.patch`. The latter applies to a private copy of the wireguard-go version pinned in NetBird. Run `go test -race -run TestRosenpassGuard ./device` in `appctr/wireguard_src` after preparation. If the server requires ML-KEM, the connection will stop.

## Testing the daemon without a phone

The Go tests need only the patched tree, not the NDK; CI runs the packages
listed in `.github/workflows/ci.yml`:

```bash
bash appctr/build.sh --prepare
cd appctr/netbird_src && go test -ldflags=-checklinkname=0 \
    ./client/iface/netstack/... ./client/net/ ./client/birdsocksd/ ./client/internal/rosenpass
```

A host build runs the same code (it is a Linux binary):

```bash
cd appctr/netbird_src && CGO_ENABLED=0 go build -ldflags=-checklinkname=0 \
    -o /tmp/nb/libnetbird.so ./client/birdsocksd && cd ..
BIRDSOCKS_LIVE_LIB=/tmp/nb go test -run TestDaemonLive -v .
```

With `BIRDSOCKS_LIVE_SETUP_KEY=<key>` the test also registers and connects.

## Regression checks

CI runs a 20-second SOCKS5 load test on Linux. Each round leaves 128 TCP
connections half-closed, verifies bidirectional relay and checks that descriptor
and goroutine counts return close to their baseline. To repeat the weekly
ten-minute run after preparing the patched tree, use

```bash
cd appctr/netbird_src
BIRDSOCKS_SOAK_SECONDS=600 go test -ldflags=-checklinkname=0 -count=1 \
    -run '^TestSOCKS5Soak$' -timeout=13m -v ./client/iface/netstack/
```

The Android job builds an x86_64 debug APK and instrumentation APK. Disposable
emulators exercise a local SOCKS5 round trip while mobile data goes offline and
recovers on API 24, 29 and 37. API 29 and 37 also switch between Wi-Fi and
mobile data. These tests run without a NetBird login and cover the local proxy.

Run `bash scripts/ci/compare_ui.sh` after building the arm64 core to compare
eleven previews covering Connection, Diagnostics, VPN, Logs and tablet layouts
in English and Russian. On an intentional change, review the renders from `./gradlew app:updateDebugScreenshotTest` under
`app/src/screenshotTestDebug/reference/` and copy only the corresponding PNGs to
`scripts/ci/golden/`.

Every Monday and on manual dispatch, `reliability.yml` also applies the patches
to the latest stable NetBird source in a temporary directory and compares shared
Kotlin code with TailSocks. Run `bash scripts/ci/netbird_update.sh` with an
authenticated GitHub CLI and `python3 scripts/tailsocks_ui_diff.py --check`
with a sibling TailSocks checkout. Neither check updates the source trees.
The release workflow reports per-ABI APK size changes and compares the embedded
dependency manifest with the preceding stable tag in its job summary.
