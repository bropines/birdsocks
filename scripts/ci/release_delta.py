#!/usr/bin/env python3
"""Compare the release APKs with the preceding stable release on GitHub."""

import argparse
import json
import os
from pathlib import Path
import re
import subprocess
from zipfile import ZipFile


def api(repo, resource, accept="application/vnd.github+json"):
    return json.loads(subprocess.check_output([
        "gh", "api", f"repos/{repo}/{resource}", "-H", f"Accept: {accept}",
    ]))


def version(tag):
    if re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+", tag):
        return tuple(map(int, tag[1:].split(".")))
    return ()


def previous(releases, current):
    return max((r for r in releases if not r["draft"] and not r["prerelease"]
                and () < version(r["tag_name"]) < version(current)),
               key=lambda r: version(r["tag_name"]), default=None)


def dependencies(manifest):
    result = set()
    for section in manifest["sections"]:
        for item in section["components"]:
            prefix = f'{section["id"]} / {item["name"]}'
            result.add(f'{prefix} {item["version"]}'.rstrip())
            for dep in item["includes"]:
                result.add(f"{prefix} / {dep}")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("version", help="VERSION_NAME without v")
    parser.add_argument("directory", type=Path, help="dist/release")
    args = parser.parse_args()
    current = f"v{args.version}"
    if not version(current):
        parser.error("Expected MAJOR.MINOR.PATCH")
    repo = os.environ.get("GITHUB_REPOSITORY", "bropines/birdsocks")
    old = previous(api(repo, "releases?per_page=100"), current)
    if not old:
        print("No earlier stable release found.")
        return
    tag = old["tag_name"]
    sizes = {a["name"]: a["size"] for a in old["assets"]}
    print(f"### APK sizes from {tag} to {current}\n")
    print("| ABI | Previous bytes | Current bytes | Change |")
    print("|---|---:|---:|---:|")
    for apk in sorted(args.directory.glob(f"*/BirdSocks-{current}-*-release.apk")):
        abi = apk.parent.name
        before = sizes.get(apk.name.replace(current, tag))
        after = apk.stat().st_size
        delta = f"{after-before:+,} ({(after-before)/before:+.1%})" if before else "new"
        print(f'| {abi} | {before or "—"} | {after} | {delta} |')

    print(f"\n### Dependency manifest changes ({tag} source vs {current} universal APK)\n")
    before = dependencies(api(repo, f"contents/app/src/main/assets/licenses.json?ref={tag}",
                              "application/vnd.github.raw+json"))
    with ZipFile(args.directory / "universal" / f"BirdSocks-{current}-universal-release.apk") as apk:
        after = dependencies(json.loads(apk.read("assets/licenses.json")))
    if before == after:
        print("No changes.")
    else:
        print("```diff")
        for dep in sorted(before - after):
            print("-", dep)
        for dep in sorted(after - before):
            print("+", dep)
        print("```")


if __name__ == "__main__":
    main()
