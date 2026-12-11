#!/usr/bin/env python3
"""
SAMYGRAPHER — Release Manifest Generator (APK_BUILDS/latest.json)

Inspects a real compiled & signed APK file on disk and writes APK_BUILDS/latest.json
with its exact packageName, versionCode, versionName, direct GitHub raw download URL,
byte size, SHA-256 checksum, and signing certificate SHA-256 digest.
Never invents version or hash data.
"""

import argparse
import hashlib
import json
import os
import re
import subprocess
from pathlib import Path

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


def find_apksigner() -> str:
    sdk_root = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME") or ""
    if sdk_root:
        build_tools = Path(sdk_root) / "build-tools"
        if build_tools.is_dir():
            versions = sorted([p for p in build_tools.iterdir() if p.is_dir()])
            for ver_dir in reversed(versions):
                candidate = ver_dir / "apksigner"
                if candidate.is_file():
                    return str(candidate)
    return "apksigner"


def extract_signing_cert_sha256(apk_path: Path) -> str:
    apksigner = find_apksigner()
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


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate APK_BUILDS/latest.json from a real built APK.")
    parser.add_argument("--apk", required=True, help="Path to the built & signed APK file")
    parser.add_argument("--version-code", type=int, required=True, help="Actual Android versionCode of the APK")
    parser.add_argument("--version-name", required=True, help="Actual Android versionName of the APK")
    parser.add_argument("--package-name", default=DEFAULT_PACKAGE_NAME, help="Android applicationId")
    parser.add_argument("--release-notes", default="", help="Release notes for this version")
    parser.add_argument("--out", default="APK_BUILDS/latest.json", help="Output path for latest.json")
    args = parser.parse_args()

    apk_path = Path(args.apk).resolve()
    if not apk_path.is_file():
        raise FileNotFoundError(f"APK file not found: {apk_path}")

    apk_size = apk_path.stat().st_size
    if apk_size <= 0:
        raise ValueError("APK file is empty.")

    apk_sha256 = sha256_file(apk_path)
    signing_cert_sha256 = extract_signing_cert_sha256(apk_path)
    apk_url = f"{GITHUB_RAW_BASE_URL}/{apk_path.name}"

    manifest = {
        "packageName": args.package_name.strip(),
        "versionCode": args.version_code,
        "versionName": args.version_name.strip(),
        "apkUrl": apk_url,
        "apkSize": apk_size,
        "apkSha256": apk_sha256,
        "signingCertSha256": signing_cert_sha256,
        "releaseNotes": args.release_notes.strip(),
    }

    out_path = Path(args.out).resolve()
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote {out_path} for {apk_path.name} (versionCode={args.version_code}, size={apk_size})")


if __name__ == "__main__":
    main()
