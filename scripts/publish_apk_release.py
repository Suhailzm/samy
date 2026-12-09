#!/usr/bin/env python3
"""
SAMYGRAPHER — Signed APK OTA Release Manifest Generator

Generates a cryptographically signed apk-manifest.json (ECDSA P-256 / SHA256withECDSA)
for hosting on any authorized HTTPS update server (Cloudflare Pages, R2, GitHub Releases, etc.).

Usage:
  # 1. Generate a new ECDSA P-256 signing keypair (keep private key offline, NEVER commit):
  python3 scripts/publish_apk_release.py --generate-keys .ota-keys

  # 2. Pin WEB/APK public key in AI Studio Secrets:
  #    APK_UPDATE_MANIFEST_URL=https://<your-domain>/apk-manifest.json
  #    APK_UPDATE_PUBLIC_KEY=<printed single-line Base64 SPKI public key>

  # 3. Sign a new APK release manifest:
  python3 scripts/publish_apk_release.py \
      --apk path/to/samygrapher-v1.1.0.apk \
      --version-name 1.1.0 \
      --version-code 2 \
      --apk-url https://<your-domain>/releases/samygrapher-v1.1.0.apk \
      --release-notes "Bug fixes and performance improvements." \
      --private-key .ota-keys/ota_private_key.pem \
      --out dist-apk/apk-manifest.json
"""

import argparse
import base64
import hashlib
import json
import os
import subprocess
import tempfile
from pathlib import Path

DEFAULT_PACKAGE_NAME = "com.aistudio.samygrapher.kxrmvq"
SIGNATURE_ALGORITHM = "SHA256withECDSA"
MANIFEST_SIGNATURE_HEADER = "SAMYGRAPHER-APK-OTA-V1"


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        while True:
            chunk = f.read(16384)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest()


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
    print("\nPin this public key in AI Studio Secrets (APK_UPDATE_PUBLIC_KEY):")
    print(f"APK_UPDATE_PUBLIC_KEY={spki_b64}")


def build_canonical_payload(manifest: dict) -> bytes:
    """
    Produces the exact deterministic UTF-8 payload verified by ApkUpdateValidator.kt.
    """
    notes_hash = sha256_bytes(manifest["releaseNotes"].encode("utf-8"))
    lines = [
        MANIFEST_SIGNATURE_HEADER,
        f"packageName={manifest['packageName']}",
        f"versionCode={manifest['versionCode']}",
        f"versionName={manifest['versionName']}",
        f"apkUrl={manifest['apkUrl']}",
        f"apkSize={manifest['apkSize']}",
        f"apkSha256={manifest['apkSha256'].lower()}",
        f"releaseNotesSha256={notes_hash}",
    ]
    return "\n".join(lines).encode("utf-8")


def sign_manifest(manifest: dict, private_key_path: Path) -> dict:
    if not private_key_path.is_file():
        raise FileNotFoundError(f"Private signing key not found: {private_key_path}")

    payload = build_canonical_payload(manifest)
    with tempfile.TemporaryDirectory() as tmp:
        tmp_dir = Path(tmp)
        payload_file = tmp_dir / "payload.txt"
        sig_file = tmp_dir / "sig.der"
        pub_file = tmp_dir / "pub.pem"

        payload_file.write_bytes(payload)
        run_openssl(["dgst", "-sha256", "-sign", str(private_key_path), "-out", str(sig_file), str(payload_file)])

        pub_bytes = run_openssl(["pkey", "-in", str(private_key_path), "-pubout"])
        pub_file.write_bytes(pub_bytes)
        run_openssl(["dgst", "-sha256", "-verify", str(pub_file), "-signature", str(sig_file), str(payload_file)])

        sig_b64 = base64.b64encode(sig_file.read_bytes()).decode("ascii")

    signed = dict(manifest)
    signed["signatureAlgorithm"] = SIGNATURE_ALGORITHM
    signed["signature"] = sig_b64
    return signed


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate and sign apk-manifest.json for SAMYGRAPHER APK OTA updates.")
    parser.add_argument("--generate-keys", metavar="DIR", help="Generate a new ECDSA P-256 signing keypair in DIR")
    parser.add_argument("--apk", help="Path to the signed Android APK file")
    parser.add_argument("--package-name", default=DEFAULT_PACKAGE_NAME, help="Android applicationId")
    parser.add_argument("--version-name", help="Version name (e.g., 1.1.0)")
    parser.add_argument("--version-code", type=int, help="Strictly increasing integer versionCode (e.g., 2)")
    parser.add_argument("--apk-url", help="Public HTTPS download URL where the APK will be hosted")
    parser.add_argument("--release-notes", default="", help="Update description shown to users")
    parser.add_argument(
        "--private-key",
        default=os.environ.get("SAMYGRAPHER_OTA_PRIVATE_KEY", ""),
        help="Path to ECDSA P-256 private key PEM",
    )
    parser.add_argument("--out", default="dist-apk/apk-manifest.json", help="Output path for signed apk-manifest.json")
    args = parser.parse_args()

    if args.generate_keys:
        generate_keypair(Path(args.generate_keys).resolve())
        return

    if not args.apk or not args.version_name or not args.version_code or not args.apk_url:
        raise SystemExit("ERROR: --apk, --version-name, --version-code, and --apk-url are required.")
    if not args.apk_url.strip().startswith("https://"):
        raise SystemExit("ERROR: --apk-url must start with https://")
    if not args.private_key.strip():
        raise SystemExit("ERROR: --private-key (or SAMYGRAPHER_OTA_PRIVATE_KEY) is required to sign the manifest.")

    apk_path = Path(args.apk).resolve()
    if not apk_path.is_file():
        raise FileNotFoundError(f"APK file not found: {apk_path}")

    apk_size = apk_path.stat().st_size
    if apk_size <= 0:
        raise ValueError("APK file is empty.")

    manifest = {
        "packageName": args.package_name.strip(),
        "versionName": args.version_name.strip(),
        "versionCode": args.version_code,
        "releaseNotes": args.release_notes.strip(),
        "apkUrl": args.apk_url.strip(),
        "apkSha256": sha256_file(apk_path),
        "apkSize": apk_size,
    }
    signed = sign_manifest(manifest, Path(args.private_key).resolve())

    out_path = Path(args.out).resolve()
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(signed, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote signed APK manifest: {out_path}")
    print(f"  packageName:  {signed['packageName']}")
    print(f"  version:      {signed['versionName']} (versionCode={signed['versionCode']})")
    print(f"  apkSize:      {signed['apkSize']} bytes")
    print(f"  apkSha256:    {signed['apkSha256']}")
    print(f"  signatureAlg: {signed['signatureAlgorithm']} (self-verified OK)")


if __name__ == "__main__":
    main()
