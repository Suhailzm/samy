#!/usr/bin/env python3
"""
SAMYGRAPHER — Cloudflare Pages OTA Web Bundle Publisher & Signed Manifest Generator

Usage:
  # 1. One-time ECDSA P-256 signing keypair generation (keep private key OFFLINE, never commit!):
  python3 scripts/publish_web_bundle.py --generate-keys .ota-keys

  # 2. Pin the printed WEB_UPDATE_PUBLIC_KEY in AI Studio Secrets (or .env for local builds).

  # 3. Build & sign a new OTA release for Cloudflare Pages:
  python3 scripts/publish_web_bundle.py --version 1.0.1 --private-key .ota-keys/ota_private_key.pem

  # 4. Deploy dist-web/ to Cloudflare Pages:
  npx wrangler pages deploy dist-web --project-name your-samygrapher

  # Optional: Sync only bundled APK manifest.json (already protected by Android APK signing):
  python3 scripts/publish_web_bundle.py --version 1.0.0 --sync-assets-only
"""

import argparse
import base64
import hashlib
import json
import os
import shutil
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_SRC = ROOT / "app" / "src" / "main" / "assets" / "web_bundle"
DEFAULT_OUT = ROOT / "dist-web"
ALLOWED_EXTENSIONS = {".html", ".css", ".js", ".svg", ".png", ".jpg", ".jpeg", ".webp", ".woff2", ".json"}
SIGNATURE_ALGORITHM = "SHA256withECDSA"
MANIFEST_SIGNATURE_HEADER = "SAMYGRAPHER-OTA-MANIFEST-V1"


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while True:
            chunk = f.read(8192)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest()


def build_manifest(src_dir: Path, version: str, min_app_version_code: int, min_bridge_version: int, entry: str) -> dict:
    if not src_dir.is_dir():
        raise FileNotFoundError(f"Web bundle source directory not found: {src_dir}")

    files = []
    for root, _, filenames in os.walk(src_dir):
        for fname in sorted(filenames):
            if fname == "manifest.json" or fname.startswith("."):
                continue
            full_path = Path(root) / fname
            if full_path.suffix.lower() not in ALLOWED_EXTENSIONS:
                continue
            rel_path = full_path.relative_to(src_dir).as_posix()
            size = full_path.stat().st_size
            if size <= 0:
                raise ValueError(f"Empty asset file is not allowed: {rel_path}")
            files.append({
                "path": rel_path,
                "sha256": sha256_file(full_path),
                "size": size,
            })

    files.sort(key=lambda item: item["path"])
    if not any(f["path"] == entry for f in files):
        raise ValueError(f"Entry file '{entry}' not found in {src_dir}")

    return {
        "version": version,
        "minAppVersionCode": min_app_version_code,
        "minBridgeVersion": min_bridge_version,
        "entry": entry,
        "files": files,
    }


def build_canonical_manifest_payload(manifest: dict) -> bytes:
    """
    Produces the exact deterministic UTF-8 payload verified by WebUpdateValidator.kt.
    """
    sorted_files = sorted(manifest["files"], key=lambda item: item["path"])
    lines = [
        MANIFEST_SIGNATURE_HEADER,
        f"version={manifest['version']}",
        f"minAppVersionCode={manifest['minAppVersionCode']}",
        f"minBridgeVersion={manifest['minBridgeVersion']}",
        f"entry={manifest['entry']}",
        f"files={len(sorted_files)}",
    ]
    for item in sorted_files:
        lines.append(f"{item['path']}|{item['size']}|{item['sha256'].lower()}")
    return "\n".join(lines).encode("utf-8")


def run_openssl(args: list[str], input_bytes: bytes | None = None) -> bytes:
    proc = subprocess.run(
        ["openssl", *args],
        input=input_bytes,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        check=False,
    )
    if proc.returncode != 0:
        err = proc.stderr.decode("utf-8", errors="replace").strip()
        raise RuntimeError(f"openssl {' '.join(args)} failed: {err}")
    return proc.stdout


def extract_spki_base64(pub_pem_path: Path) -> str:
    lines = [
        line.strip()
        for line in pub_pem_path.read_text(encoding="utf-8").splitlines()
        if line.strip() and not line.startswith("-----")
    ]
    return "".join(lines)


def generate_keypair(out_dir: Path) -> None:
    out_dir.mkdir(parents=True, exist_ok=True)
    private_pem = out_dir / "ota_private_key.pem"
    public_pem = out_dir / "ota_public_key.pem"
    if private_pem.exists() or public_pem.exists():
        raise FileExistsError(f"Key files already exist in {out_dir}. Refusing to overwrite existing keys.")

    raw_ec = run_openssl(["ecparam", "-name", "prime256v1", "-genkey", "-noout"])
    pkcs8_priv = run_openssl(["pkcs8", "-topk8", "-nocrypt"], input_bytes=raw_ec)
    private_pem.write_bytes(pkcs8_priv)
    os.chmod(private_pem, 0o600)

    pub_pem_bytes = run_openssl(["pkey", "-in", str(private_pem), "-pubout"])
    public_pem.write_bytes(pub_pem_bytes)

    spki_b64 = extract_spki_base64(public_pem)
    print(f"Generated ECDSA P-256 signing keypair in: {out_dir}")
    print(f"  Private key (KEEP SECRET, NEVER COMMIT): {private_pem}")
    print(f"  Public key:                              {public_pem}")
    print("\nPin this public key in AI Studio Secrets (WEB_UPDATE_PUBLIC_KEY):")
    print(f"WEB_UPDATE_PUBLIC_KEY={spki_b64}")


def sign_manifest(manifest: dict, private_key_path: Path) -> dict:
    if not private_key_path.is_file():
        raise FileNotFoundError(f"Signing private key not found: {private_key_path}")

    payload = build_canonical_manifest_payload(manifest)
    with tempfile.TemporaryDirectory() as tmp:
        tmp_dir = Path(tmp)
        payload_file = tmp_dir / "payload.txt"
        sig_file = tmp_dir / "sig.der"
        pub_file = tmp_dir / "pub.pem"

        payload_file.write_bytes(payload)
        run_openssl(["dgst", "-sha256", "-sign", str(private_key_path), "-out", str(sig_file), str(payload_file)])

        # Self-verify immediately against derived public key
        pub_bytes = run_openssl(["pkey", "-in", str(private_key_path), "-pubout"])
        pub_file.write_bytes(pub_bytes)
        run_openssl(["dgst", "-sha256", "-verify", str(pub_file), "-signature", str(sig_file), str(payload_file)])

        sig_b64 = base64.b64encode(sig_file.read_bytes()).decode("ascii")

    signed = dict(manifest)
    signed["signatureAlgorithm"] = SIGNATURE_ALGORITHM
    signed["signature"] = sig_b64
    return signed


def main() -> None:
    parser = argparse.ArgumentParser(description="Build & sign manifest.json and Cloudflare Pages dist-web/ folder.")
    parser.add_argument("--generate-keys", metavar="DIR", help="Generate a new ECDSA P-256 signing keypair in DIR")
    parser.add_argument("--version", default="1.0.0", help="Semantic version string (e.g., 1.0.1)")
    parser.add_argument("--min-app-version-code", type=int, default=1, help="Minimum Android versionCode")
    parser.add_argument("--min-bridge-version", type=int, default=1, help="Minimum native bridge version")
    parser.add_argument("--entry", default="index.html", help="Entry HTML filename")
    parser.add_argument("--src", default=str(DEFAULT_SRC), help="Source web bundle directory")
    parser.add_argument("--out", default=str(DEFAULT_OUT), help="Output directory for Cloudflare Pages deploy")
    parser.add_argument(
        "--private-key",
        default=os.environ.get("SAMYGRAPHER_OTA_PRIVATE_KEY", ""),
        help="Path to ECDSA P-256 private key PEM (required for dist-web/ OTA publishing)",
    )
    parser.add_argument("--sync-assets-only", action="store_true", help="Only update manifest.json inside src directory")
    args = parser.parse_args()

    if args.generate_keys:
        generate_keypair(Path(args.generate_keys).resolve())
        return

    src_dir = Path(args.src).resolve()
    manifest = build_manifest(
        src_dir=src_dir,
        version=args.version.strip(),
        min_app_version_code=args.min_app_version_code,
        min_bridge_version=args.min_bridge_version,
        entry=args.entry.strip(),
    )

    private_key_str = args.private_key.strip()
    if private_key_str:
        manifest = sign_manifest(manifest, Path(private_key_str).resolve())
    elif not args.sync_assets_only:
        raise SystemExit(
            "ERROR: Remote OTA bundles must be digitally signed. "
            "Pass --private-key <path/to/ota_private_key.pem> (or set SAMYGRAPHER_OTA_PRIVATE_KEY). "
            "Generate a keypair first with: python3 scripts/publish_web_bundle.py --generate-keys .ota-keys"
        )

    manifest_json = json.dumps(manifest, indent=2) + "\n"
    (src_dir / "manifest.json").write_text(manifest_json, encoding="utf-8")
    sig_status = "signed (SHA256withECDSA)" if manifest.get("signature") else "unsigned (APK bundled only)"
    print(f"Updated {src_dir / 'manifest.json'} (version={manifest['version']}, files={len(manifest['files'])}, {sig_status})")

    if not args.sync_assets_only:
        out_dir = Path(args.out).resolve()
        if out_dir.exists():
            shutil.rmtree(out_dir)
        out_dir.mkdir(parents=True, exist_ok=True)
        for item in manifest["files"]:
            src_file = src_dir / item["path"]
            dst_file = out_dir / item["path"]
            dst_file.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src_file, dst_file)
        (out_dir / "manifest.json").write_text(manifest_json, encoding="utf-8")
        # Cloudflare Pages cache headers: manifest.json must never be stale
        headers_content = (
            "/manifest.json\n"
            "  Cache-Control: no-cache, no-store, must-revalidate\n"
            "/*\n"
            "  X-Content-Type-Options: nosniff\n"
        )
        (out_dir / "_headers").write_text(headers_content, encoding="utf-8")
        print(f"Built signed Cloudflare Pages deploy bundle at: {out_dir}")


if __name__ == "__main__":
    main()
