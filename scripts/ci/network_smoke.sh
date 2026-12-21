#!/usr/bin/env bash
# Disposable, local-only CI AVD. The instrumentation opts in to network
# changes only on a goldfish/ranchu device with the matching argument.
set -euo pipefail
api=${1:?expected Android API 24, 29 or 37}
case "$api" in
    24|29) platform=$api ;;
    37) platform=37.0 ;;
    *) echo "Unexpected API: $api" >&2; exit 1 ;;
esac
sdk=${ANDROID_HOME:?ANDROID_HOME is required}
export PATH="$sdk/platform-tools:$sdk/emulator:$sdk/cmdline-tools/latest/bin:$PATH"
export ANDROID_AVD_HOME
ANDROID_AVD_HOME=$(mktemp -d)
image="system-images;android-$platform;google_apis;x86_64"
mkdir -p reports
cleanup() {
    if [[ -n ${pid:-} ]]; then
        if kill -0 "$pid" 2>/dev/null; then
            timeout 15 adb logcat -d -b crash >reports/crashes.log 2>&1 || true
            kill "$pid" || true
            wait "$pid" || true
        fi
    fi
    rm -rf "$ANDROID_AVD_HOME"
}
trap cleanup EXIT
(yes || true) | sdkmanager --install "emulator" "platform-tools" "$image" >/dev/null
echo no | avdmanager create avd --name smoke -k "$image" --device pixel
# Choose a free port pair, and never permit adb to select another device.
port=5554
while ss -H -ltn | grep -Eq ":($port|$((port+1))) "; do
    port=$((port+2))
done
export ANDROID_SERIAL="emulator-$port"
adb start-server
emulator -avd smoke -port "$port" -no-window -no-audio -no-snapshot -no-boot-anim \
    -gpu swiftshader_indirect -accel on -memory 2048 >reports/emulator.log 2>&1 &
pid=$!
for ((i=0;i<120;i++)); do
    kill -0 "$pid" || { tail -50 reports/emulator.log; exit 1; }
    if [[ "$(timeout 5 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then
        break
    fi
    sleep 3
done
[[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]
[[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" == "$api" ]]
adb shell input keyevent 82
adb install -t apks/app-x86_64-debug.apk
adb install -t apks/app-debug-androidTest.apk
timeout 420 adb shell am instrument -w -e disposableAvd true \
    io.github.bropines.birdsocks.dev.test/io.github.bropines.birdsocks.NetworkSmoke \
    | tee reports/smoke.log
grep -q BIRDSOCKS_NETWORK_SMOKE_OK reports/smoke.log
