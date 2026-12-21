"""Render BirdSocks fdroiddata metadata from a stable release tag, or a local draft."""
import argparse
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[2]
CERT = "ad2e7313d8b5450e419d91a54ab19916ea79e01e40115e1e038eeb05d292751f"
ABIS = ("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
REPO = "https://github.com/bropines/birdsocks"


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT, text=True).strip()


def metadata(version, code, commit, go, mobile, ndk):
    if not re.fullmatch(r"\d+\.\d+\.\d+", version) or code % 100:
        raise ValueError("A stable version and an ABI-free version code are required")
    if commit and not re.fullmatch(r"[a-f0-9]{40}", commit):
        raise ValueError("Expected the release commit hash")
    if not re.fullmatch(r"1\.\d+\.\d+", go) or not re.fullmatch(r"v[0-9a-f.\-]+", mobile):
        raise ValueError("Invalid Go or mobile pin")
    if not re.fullmatch(r"\d+\.\d+\.\d+", ndk):
        raise ValueError("Invalid NDK pin")
    text = "" if commit else "# DRAFT ONLY. Regenerate from the public tag before submission.\n"
    text += f"""Categories:
  - Connectivity
  - VPN & Proxy
License: BSD-3-Clause
AuthorName: bropines
SourceCode: {REPO}
IssueTracker: {REPO}/issues
Changelog: {REPO}/blob/HEAD/CHANGELOG.md

AutoName: BirdSocks

RepoType: git
Repo: {REPO}.git

Builds:
"""
    for offset, abi in enumerate(ABIS, 1):
        text += f"""  - versionName: {version}
    versionCode: {code + offset}
    commit: {commit or 'RELEASE_COMMIT_REQUIRED'}
    subdir: app
    submodules: true
    sudo:
      - apt-get update
      - apt-get install -y make patch curl
      - apt-get install -y -t trixie-backports golang-1.27-go
    gradle:
      - yes
    output: build/outputs/apk/release/app-{abi}-release-unsigned.apk
    binary: {REPO}/releases/download/v%v/BirdSocks-v%v-{abi}-release.apk
    srclibs:
      - go@go{go}
    prebuild:
      - sdkmanager 'platforms;android-37.0' 'platforms;android-36' 'build-tools;35.0.0'
      - rm src/main/jni/hev-socks5-tunnel/third-part/wintun/bin/wintun.dll
    build:
      - export GOROOT_BOOTSTRAP=/usr/lib/go-1.27
      - pushd $$go$$/src
      - ./make.bash
      - popd
      - export PATH=$$go$$/bin:$HOME/go/bin:$PATH
      - export GOTOOLCHAIN=local
      - export ANDROID_HOME=$$SDK$$
      - export ANDROID_NDK_HOME=$$NDK$$
      - go install golang.org/x/mobile/cmd/gomobile@{mobile}
      - go install golang.org/x/mobile/cmd/gobind@{mobile}
      - cd ../appctr
      - TS_ABIS={abi} bash build.sh
    ndk: {ndk}
    gradleprops:
      - allowUnsignedRelease
      - skipReleaseLint
      - targetAbi={abi}

"""
    return text + rf"""AllowedAPKSigningKeys: {CERT}

AutoUpdateMode: Version
UpdateCheckMode: Tags ^v\d+\.\d+\.\d+$
VercodeOperation:
  - '%c + 1'
  - '%c + 2'
  - '%c + 3'
  - '%c + 4'
UpdateCheckData: version.properties|VERSION_CODE=(\d+)|.|VERSION_NAME=([\d.]+)
CurrentVersion: {version}
CurrentVersionCode: {code + len(ABIS)}
"""


def generate(draft=False):
    properties = dict(re.findall(r"^(VERSION_\w+)=(.*)$", (ROOT / "version.properties").read_text(), re.M))
    version = properties["VERSION_NAME"]
    commit = None
    if not draft:
        if not re.fullmatch(r"\d+\.\d+\.\d+", version):
            raise SystemExit("A stable release is required")
        tag = "refs/tags/v" + version
        if not git("tag", "--list", "v" + version):
            raise SystemExit(f"Missing {tag}. Use --draft for an unpublished version.")
        commit = git("rev-parse", tag + "^{commit}")
        if git("rev-parse", "HEAD") != commit or git("status", "--porcelain"):
            raise SystemExit("Run in a clean checkout of the exact release tag")
    module = (ROOT / "appctr/go.mod").read_text()
    gradle = (ROOT / "app/build.gradle.kts").read_text()
    go = re.search(r"^go (\S+)$", module, re.M)[1]
    mobile = re.search(r"^\s*golang.org/x/mobile (\S+)", module, re.M)[1]
    ndk = re.search(r'ndkVersion = "([^"]+)"', gradle)[1]
    return metadata(version, int(properties["VERSION_CODE"]), commit, go, mobile, ndk)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--draft", action="store_true", help="omit the commit, never submit this output")
    print(generate(parser.parse_args().draft), end="")
