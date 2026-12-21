#!/usr/bin/env bash
# Stage just these goldens. Always restore local screenshot references.
set -euo pipefail
cd "$(dirname "$0")/../.."
refs=app/src/screenshotTestDebug/reference/io/github/bropines/birdsocks/ui
backup=$(mktemp -d)
mkdir -p "$refs/ReadmeShotsKt" "$refs/LogsShotsKt"
reference() {
    case "$1" in
        Logs*) printf '%s/LogsShotsKt/%s' "$refs" "$1" ;;
        *) printf '%s/ReadmeShotsKt/%s' "$refs" "$1" ;;
    esac
}
restore() {
    for name in "$backup"/*.png; do
        [[ -e "$name" ]] || continue
        cp "$name" "$(reference "$(basename "$name")")"
    done
    for name in "$backup"/*.missing; do
        [[ -e "$name" ]] || continue
        rm -f "$(reference "$(basename "$name" .missing)")"
    done
    rm -rf "$backup"
}
trap restore EXIT
for image in scripts/ci/golden/*.png; do
    name=$(basename "$image")
    target=$(reference "$name")
    if [[ -f "$target" ]]; then
        cp "$target" "$backup/"
    else
        touch "$backup/$name.missing"
    fi
    cp "$image" "$target"
done
./gradlew app:validateDebugScreenshotTest -PtargetAbi=arm64-v8a --stacktrace \
    --tests '*ReadmeConnection*' --tests '*ReadmeVpn*' --tests '*ReadmeTablet*' --tests '*ReadmeDiagnostics*' --tests '*LogsPhone*' --tests '*LogsTablet*'
# A renamed preview can quietly drop out of a Gradle --tests filter.
python3 - <<'PY'
from xml.etree import ElementTree

report = ElementTree.parse("app/build/test-results/validateDebugScreenshotTest/TEST-preview-screenshot-test-engine.xml")
expected = sorted(f"Readme{screen}_{lang}" for screen in ("Connection", "Diagnostics", "Vpn", "Tablet") for lang in ("en", "ru"))
expected = sorted(expected + ["LogsPhone_en", "LogsPhone_ru", "LogsTablet_en"])
actual = sorted(case.attrib["name"].split("_{")[0] for case in report.findall("testcase") if case.find("skipped") is None)
if actual != expected:
    raise SystemExit(f"Unexpected UI comparison set: {actual}, expected {expected}")
PY
