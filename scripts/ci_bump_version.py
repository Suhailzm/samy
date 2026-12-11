#!/usr/bin/env python3
"""
SAMYGRAPHER — Monotonic Version Manager for Automated GitHub Actions Releases.

Computes the next unique, strictly increasing Android versionCode and versionName by checking:
1. version.properties
2. APK_BUILDS/latest.json
3. Existing APK_BUILDS/SAMYGRAPHER_v*.apk files

Guarantees an old versionCode is NEVER reused and multiple builds never collide.
"""

import argparse
import json
import re
from pathlib import Path
from typing import Tuple


def read_version_properties(path: Path) -> Tuple[int, str]:
    code = 0
    name = "1.0"
    if not path.is_file():
        return code, name
    for raw_line in path.read_text(encoding="utf-8").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, val = line.split("=", 1)
        key = key.strip()
        val = val.strip()
        if key == "VERSION_CODE" and val.isdigit():
            code = max(code, int(val))
        elif key == "VERSION_NAME" and val:
            name = val
    return code, name


def read_latest_manifest_version(path: Path) -> int:
    if not path.is_file():
        return 0
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
        val = int(data.get("versionCode", 0))
        return max(0, val)
    except Exception:
        return 0


def read_highest_apk_filename_version(apk_dir: Path) -> int:
    highest = 0
    if not apk_dir.is_dir():
        return highest
    pattern = re.compile(r"^SAMYGRAPHER_v(\d+)\.apk$", re.IGNORECASE)
    for child in apk_dir.iterdir():
        if not child.is_file():
            continue
        m = pattern.match(child.name)
        if m:
            highest = max(highest, int(m.group(1)))
    return highest


def compute_next_version_name(current_name: str, next_code: int, delta: int = 1) -> str:
    step = max(1, delta)
    clean = current_name.strip()
    parts = clean.split(".")
    if len(parts) >= 2 and all(p.isdigit() for p in parts):
        major = int(parts[0])
        if len(parts) == 2:
            minor = int(parts[1]) + step
            return f"{major}.{minor}"
        patch = int(parts[2]) + step
        return f"{major}.{parts[1]}.{patch}"
    return f"1.{max(0, next_code - 1)}"


def compute_next_version(
    version_props_path: Path,
    latest_manifest_path: Path,
    apk_builds_dir: Path,
) -> Tuple[int, str]:
    prop_code, prop_name = read_version_properties(version_props_path)
    manifest_code = read_latest_manifest_version(latest_manifest_path)
    apk_code = read_highest_apk_filename_version(apk_builds_dir)

    highest_existing = max(prop_code, manifest_code, apk_code)
    next_code = highest_existing + 1
    delta = max(1, next_code - prop_code) if prop_code > 0 else 1
    next_name = compute_next_version_name(prop_name, next_code, delta)
    return next_code, next_name


def write_version_properties(path: Path, version_code: int, version_name: str) -> None:
    content = (
        "# Authoritative SAMYGRAPHER app version (read by app/build.gradle.kts and GitHub Actions CI).\n"
        "# Never reuse an old VERSION_CODE; GitHub Actions increments this automatically on each successful release.\n"
        f"VERSION_CODE={version_code}\n"
        f"VERSION_NAME={version_name}\n"
    )
    path.write_text(content, encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser(description="Compute (and optionally write) next monotonic SAMYGRAPHER version.")
    parser.add_argument("--version-props", default="version.properties")
    parser.add_argument("--latest-json", default="APK_BUILDS/latest.json")
    parser.add_argument("--apk-dir", default="APK_BUILDS")
    parser.add_argument("--write", action="store_true", help="Write the computed next version back to version.properties")
    parser.add_argument("--github-output", default="", help="Optional path to $GITHUB_OUTPUT file")
    args = parser.parse_args()

    props_path = Path(args.version_props)
    manifest_path = Path(args.latest_json)
    apk_dir = Path(args.apk_dir)

    next_code, next_name = compute_next_version(props_path, manifest_path, apk_dir)

    if args.write:
        write_version_properties(props_path, next_code, next_name)

    if args.github_output:
        with Path(args.github_output).open("a", encoding="utf-8") as fh:
            fh.write(f"version_code={next_code}\n")
            fh.write(f"version_name={next_name}\n")

    print(json.dumps({"versionCode": next_code, "versionName": next_name}))


if __name__ == "__main__":
    main()
