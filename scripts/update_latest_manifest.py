#!/usr/bin/env python3
"""
SAMYGRAPHER — Release Manifest Generator (APK_BUILDS/latest.json)

Inspects a real compiled & signed APK file on disk using Android `aapt2` and `apksigner`,
cross-verifies packageName / versionCode / versionName / signing signature, and writes
APK_BUILDS/latest.json with exact metadata including SHA-256 checksum and ISO-8601 releaseDate.
Never invents version, signature, or hash data.
"""

import argparse
import datetime
import hashlib
import json
import os
import re
import subprocess
from pathlib import Path
from typing import Optional, Tuple

DEFAULT_PACKAGE_NAME = "com.aistudio.samygrapher.kxrmvq"
GITHUB_RAW_BASE_URL = "https://github.com/Suhailzm/samy/raw/refs/heads/main/APK_BUILDS"


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while True:
            chunk = f.read(16384)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest()


def find_build_tool(tool_name: str) -> str:
    sdk_root = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or ""
    if sdk_root:
        build_tools = Path(sdk_root) / "build-tools"
        if build_tools.is_dir():
            versions = sorted([p for p in build_tools.iterdir() if p.is_dir()])
            for ver_dir in reversed(versions):
                candidate = ver_dir / tool_name
                if candidate.is_file():
                    return str(candidate)
    return tool_name


def extract_apk_badging(apk_path: Path) -> Tuple[str, int, str]:
    aapt2 = find_build_tool("aapt2")
    proc = subprocess.run(
        [aapt2, "dump", "badging", str(apk_path)],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        raise RuntimeError(f"aapt2 dump badging failed: {proc.stderr.strip() or proc.stdout.strip()}")
    first_line = ""
    for line in proc.stdout.splitlines():
        if line.startswith("package:"):
            first_line = line
            break
    pkg_m = re.search(r"name='([^']+)'", first_line)
    code_m = re.search(r"versionCode='(\d+)'", first_line)
    name_m = re.search(r"versionName='([^']+)'", first_line)
    if not (pkg_m and code_m and name_m):
        raise RuntimeError(f"Could not parse package badging from aapt2 output: {first_line}")
    return pkg_m.group(1), int(code_m.group(1)), name_m.group(1)


def extract_signing_cert_sha256(apk_path: Path) -> str:
    apksigner = find_build_tool("apksigner")
    proc = subprocess.run(
        [apksigner, "verify", "--print-certs", str(apk_path)],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        check=False,
    )
    if proc.returncode != 0:
        raise RuntimeError(f"apksigner verify failed: {proc.stderr.strip() or proc.stdout.strip()}")
    match = re.search(r"Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]{64})", proc.stdout)
    if not match:
        raise RuntimeError("Could not extract Signer #1 SHA-256 digest from apksigner output.")
    return match.group(1).lower()


def utc_now_iso() -> str:
    return datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate APK_BUILDS/latest.json from a real verified APK.")
    parser.add_argument("--apk", required=True, help="Path to the built & signed APK file")
    parser.add_argument("--version-code", type=int, default=None, help="Expected Android versionCode of the APK")
    parser.add_argument("--version-name", default=None, help="Expected Android versionName of the APK")
    parser.add_argument("--package-name", default=DEFAULT_PACKAGE_NAME, help="Expected Android applicationId")
    parser.add_argument("--apk-url", default="", help="Optional direct HTTPS download URL override")
    parser.add_argument("--release-notes", default="", help="Release notes for this version")
    parser.add_argument("--release-date", default="", help="ISO-8601 UTC release date (defaults to current UTC time)")
    parser.add_argument("--out", default="APK_BUILDS/latest.json", help="Output path for latest.json")
    args = parser.parse_args()

    apk_path = Path(args.apk).resolve()
    if not apk_path.is_file():
        raise FileNotFoundError(f"APK file not found: {apk_path}")

    apk_size = apk_path.stat().st_size
    if apk_size <= 0:
        raise ValueError("APK file is empty.")

    actual_pkg, actual_code, actual_name = extract_apk_badging(apk_path)
    if args.package_name and actual_pkg != args.package_name.strip():
        raise ValueError(f"APK packageName '{actual_pkg}' does not match expected '{args.package_name}'.")
    if args.version_code is not None and actual_code != args.version_code:
        raise ValueError(f"APK versionCode ({actual_code}) does not match expected ({args.version_code}).")
    if args.version_name is not None and actual_name != args.version_name.strip():
        raise ValueError(f"APK versionName '{actual_name}' does not match expected '{args.version_name}'.")

    apk_sha256 = sha256_file(apk_path)
    signing_cert_sha256 = extract_signing_cert_sha256(apk_path)
    apk_url = args.apk_url.strip() or f"{GITHUB_RAW_BASE_URL}/{apk_path.name}"
    release_date = args.release_date.strip() or utc_now_iso()

    manifest = {
        "packageName": actual_pkg,
        "versionCode": actual_code,
        "versionName": actual_name,
        "apkUrl": apk_url,
        "apkSize": apk_size,
        "apkSha256": apk_sha256,
        "signingCertSha256": signing_cert_sha256,
        "releaseNotes": args.release_notes.strip(),
        "releaseDate": release_date,
    }

    out_path = Path(args.out).resolve()
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(
        f"Wrote {out_path} for {apk_path.name} "
        f"(package={actual_pkg}, versionCode={actual_code}, versionName={actual_name}, size={apk_size})"
    )


if __name__ == "__main__":
    main()
