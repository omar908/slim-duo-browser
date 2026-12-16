"""Validate a release tag and its APK without third-party Python dependencies."""
import argparse
import hashlib
import json
import re
import subprocess
from pathlib import Path
from zipfile import ZipFile


def version(path):
    values = dict(line.strip().split("=", 1) for line in path.read_text().splitlines()
                  if line.strip() and not line.lstrip().startswith("#"))
    name = values["versionName"]
    code = int(values["versionCode"])
    if not re.fullmatch(r"(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)", name):
        raise ValueError("versionName must be a stable major.minor.patch version")
    if not 1 <= code <= 2100000000:
        raise ValueError("versionCode is outside Android's supported range")
    return name, code


def validate_tag(tag, name):
    if tag != f"v{name}":
        raise ValueError(f"Tag must match version.properties: v{name}")


def validate_apk(path):
    with ZipFile(path) as apk:
        names = set(apk.namelist())
        if "AndroidManifest.xml" not in names or "classes.dex" not in names:
            raise ValueError("APK is missing its manifest or bytecode")
        for abi in ("arm64-v8a", "armeabi-v7a", "x86", "x86_64"):
            if f"lib/{abi}/libvbrowser_filtering.so" not in names:
                raise ValueError(f"APK is missing the filtering library for {abi}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("tag")
    parser.add_argument("--apk", type=Path)
    args = parser.parse_args()
    name, code = version(Path("version.properties"))
    validate_tag(args.tag, name)
    commit = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
    tagged = subprocess.check_output(["git", "rev-parse", f"refs/tags/{args.tag}^{{commit}}"], text=True).strip()
    if tagged != commit:
        raise ValueError("Checked-out commit does not match the release tag")
    subprocess.run(["git", "merge-base", "--is-ancestor", commit, "origin/main"], check=True)
    if args.apk:
        validate_apk(args.apk)
        digest = hashlib.sha256(args.apk.read_bytes()).hexdigest()
        args.apk.with_suffix(".apk.sha256").write_text(f"{digest}  {args.apk.name}\n")
        metadata = {"version": name, "versionCode": code, "commit": commit,
                    "tag": args.tag, "apk": args.apk.name, "sha256": digest,
                    "applicationId": "com.squirrelly.slimbrowser"}
        args.apk.with_suffix(".json").write_text(json.dumps(metadata, indent=2) + "\n")
    print(f"Validated {args.tag} (Android versionCode {code}) at {commit}")


if __name__ == "__main__":
    main()
