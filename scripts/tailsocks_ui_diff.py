#!/usr/bin/env python3
"""Print a reviewable patch for changes in TailSocks' shared Compose components."""

import argparse
import difflib
import re
from pathlib import Path
import subprocess
import sys

BASE = "f208daf2a76fdc2d633a4b24b9bf3a3a240a7d05"
ROOT = Path(__file__).resolve().parents[1]
UI = "app/src/main/java/io/github/bropines/tailscaled/ui"
# Only shared controls and layouts. Keep account, route and service logic local.
COMPONENTS = (
    "Adaptive.kt", "AdaptiveColumns.kt", "AppSheet.kt", "AppTopBar.kt",
    "ButtonBusyIndicator.kt", "ExplainedRow.kt", "Focus.kt", "GestureKit.kt",
    "MainCanvas.kt", "MainLayoutEditor.kt", "PickerSheet.kt",
    "SettingsSearch.kt", "SettingsSearchUi.kt", "theme/Shape.kt", "theme/Theme.kt",
)


# Files whose implementation is shared verbatim after package translation.
# Product-specific KDoc is intentionally different.
SHARED = (
    "core/AppJson.kt", "core/NetAddr.kt", "core/UpdateChannel.kt",
    "ui/Adaptive.kt", "ui/AdaptiveColumns.kt", "ui/AppTopBar.kt",
    "ui/ButtonBusyIndicator.kt", "ui/ExplainedRow.kt", "ui/theme/Shape.kt", "ui/Motion.kt",
)


def source(path):
    code = path.read_text().replace("io.github.bropines.tailscaled", "io.github.bropines.birdsocks")
    return re.sub(r"/\*\*.*?\*/", "", code, flags=re.DOTALL).splitlines(keepends=True)


def check(repo):
    shared = Path(UI).parent
    local = ROOT / shared.parent / "birdsocks"
    changed = False
    for name in SHARED:
        upstream = repo / shared / name
        if not upstream.is_file():
            print(f"Missing TailSocks file: {name}", file=sys.stderr)
            changed = True
            continue
        diff = list(difflib.unified_diff(source(upstream), source(local / name),
                                         f"TailSocks/{name}", f"BirdSocks/{name}"))
        if diff:
            sys.stdout.writelines(diff)
            changed = True
    if not changed:
        print(f"All {len(SHARED)} shared Kotlin files match.")
    return int(changed)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, default=ROOT.parent / "tailsocks")
    parser.add_argument("--base", default=BASE, help="last reviewed TailSocks commit")
    parser.add_argument("--to", default="HEAD", help="new TailSocks commit")
    parser.add_argument("--check", action="store_true", help="compare shared code in both working trees")
    args = parser.parse_args()
    if args.check:
        return check(args.repo)
    result = subprocess.run(
        ["git", "-C", str(args.repo), "diff", "--no-ext-diff", "--no-color",
         "--no-renames", "--diff-filter=M", "--end-of-options", args.base, args.to,
         "--", *(f"{UI}/{name}" for name in COMPONENTS)],
        stdout=subprocess.PIPE,
    )
    if result.returncode:
        return result.returncode
    if not result.stdout:
        print("No changes to shared components.", file=sys.stderr)
    for line in result.stdout.splitlines(keepends=True):
        if line.startswith(b"index "):
            continue  # TailSocks blob IDs do not apply after package translation.
        sys.stdout.buffer.write(
            line.replace(UI.encode(), UI.replace("tailscaled", "birdsocks").encode())
                .replace(b"io.github.bropines.tailscaled.", b"io.github.bropines.birdsocks.")
        )
    return 0


if __name__ == "__main__":
    sys.exit(main())
