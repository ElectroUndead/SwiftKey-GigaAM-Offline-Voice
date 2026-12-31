#!/usr/bin/env bash
# Reproducible release APK builder for SwiftKey Reborn Beta (Standard + Clone, compact arm64-v8a).
# Produces bit-consistent patch sets, strips non-arm64 ABIs and unused bundled language packs
# (keeping raw/lp.zip, raw-en/lp.zip, raw-ru/lp.zip), compresses .so/.dex with DEFLATE while
# preserving STORED resources.arsc, runs zipalign -p -f 4, and optionally signs with apksigner
# verifying the expected signing certificate SHA-256 so updates never break signature compatibility.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

if [[ -z "${JAVA_HOME:-}" && -d /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home ]]; then
  export JAVA_HOME="/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"
fi
export PATH="${JAVA_HOME:+$JAVA_HOME/bin:}$PATH"

ANDROID_SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BUILD_TOOLS_DIR="$(ls -1 "$ANDROID_SDK/build-tools" 2>/dev/null | sort -V | tail -n 1)"
ZIPALIGN="$ANDROID_SDK/build-tools/$BUILD_TOOLS_DIR/zipalign"
APKSIGNER="$ANDROID_SDK/build-tools/$BUILD_TOOLS_DIR/apksigner"

INPUT_APK=""
MPP_FILE=""
OUT_DIR=""
VERSION="$(grep '^version=' "$REPO_ROOT/gradle.properties" | cut -d= -f2 | tr -d '\r')"
SWIFTKEY_VERSION="9.13.22.5"
KEYSTORE=""
KS_PASS="android"
KEY_PASS=""
KEY_ALIAS=""
EXPECTED_SHA256="5b9cb820bff8b6939c06e62621c106fc849e09a3304ea7b4623d6983890b13e0"
ALLOW_UNSIGNED=false
SKIP_SHA_CHECK=false

usage() {
  cat <<EOF
Usage: $0 --input <swiftkey-beta.apkm|apk> [options]

Options:
  --input <path>           Source SwiftKey Beta .apkm or .apk (required)
  --mpp <path>             Compiled .mpp bundle (default: latest patches/build/libs/*.mpp)
  --out-dir <dir>          Output directory (default: dist/v<version>)
  --version <ver>          Release version label (default from gradle.properties: $VERSION)
  --swiftkey-ver <ver>     Target SwiftKey version label (default: $SWIFTKEY_VERSION)
  --keystore <path>        Keystore to sign final APKs (if omitted and --unsigned not set, fails)
  --ks-pass <pass>         Keystore password (default: android)
  --key-pass <pass>        Key password (defaults to --ks-pass)
  --key-alias <alias>      Key alias (optional for single-entry keystores)
  --expected-sha256 <hex>  Required signer SHA-256 hex (default: $EXPECTED_SHA256)
  --skip-sha-check         Skip expected SHA-256 certificate check
  --unsigned               Output zipaligned unsigned APKs (for signing on another machine)
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --input) INPUT_APK="$2"; shift 2 ;;
    --mpp) MPP_FILE="$2"; shift 2 ;;
    --out-dir) OUT_DIR="$2"; shift 2 ;;
    --version) VERSION="$2"; shift 2 ;;
    --swiftkey-ver) SWIFTKEY_VERSION="$2"; shift 2 ;;
    --keystore) KEYSTORE="$2"; shift 2 ;;
    --ks-pass) KS_PASS="$2"; shift 2 ;;
    --key-pass) KEY_PASS="$2"; shift 2 ;;
    --key-alias) KEY_ALIAS="$2"; shift 2 ;;
    --expected-sha256) EXPECTED_SHA256="$2"; shift 2 ;;
    --skip-sha-check) SKIP_SHA_CHECK=true; shift ;;
    --unsigned) ALLOW_UNSIGNED=true; shift ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown arg: $1" >&2; usage; exit 1 ;;
  esac
done

if [[ -z "$INPUT_APK" || ! -f "$INPUT_APK" ]]; then
  echo "ERROR: --input <swiftkey.apkm|apk> is required and must exist." >&2
  exit 1
fi
if [[ -z "$MPP_FILE" ]]; then
  MPP_FILE="$(ls -t "$REPO_ROOT"/patches/build/libs/swiftkey-reborn-patches-*.mpp | head -n 1)"
fi
if [[ ! -f "$MPP_FILE" ]]; then
  echo "ERROR: MPP bundle not found: $MPP_FILE" >&2
  exit 1
fi
if [[ -z "$OUT_DIR" ]]; then
  OUT_DIR="$REPO_ROOT/dist/v$VERSION"
fi
mkdir -p "$OUT_DIR"
KEY_PASS="${KEY_PASS:-$KS_PASS}"

if [[ -z "$KEYSTORE" && "$ALLOW_UNSIGNED" != "true" && -f "$HOME/.android/swiftkey-release.keystore" ]]; then
  KEYSTORE="$HOME/.android/swiftkey-release.keystore"
fi

if [[ "$ALLOW_UNSIGNED" != "true" && ( -z "$KEYSTORE" || ! -f "$KEYSTORE" ) ]]; then
  echo "ERROR: Provide --keystore <path> or pass --unsigned." >&2
  exit 1
fi

MORPHE_JAR="$REPO_ROOT/tools/morphe-desktop-2.1.1-all.jar"
WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/swiftkey-release.XXXXXX")"
trap 'rm -rf "$WORK_DIR"' EXIT

# Canonical Beta release patch list (23 patches for Standard, 24 with Install alongside for Clone).
# Optional patches left disabled: iOS emoji, iOS key sounds, GigaAM Ukrainian, Debug: export mod screens for ADB.
COMMON_PATCH_FLAGS=(
  -e "Capital I"
  -e "Clipboard grid layout"
  -e "Clipboard with Mac"
  -e "Custom layouts (Tanh / Kirhe / space arrows)"
  -e "Extra symbols on layouts"
  -e "Gesture zones"
  -e "Hide space bar logo"
  -e "Hint watermarks"
  -e "Key press ripple"
  -e "Keys Cafe effects"
  -e "Layout Studio (visual layout editor)"
  -e "Liquid Glass keys"
  -e "Pinned clipboard items on top"
  -e "Rainbow swipe trail"
  -e "Text-to-Speech (TTS)"
  -e "Two-finger input"
  -d "Debug: export mod screens for ADB"
  -d "iOS emoji"
  -d "iOS key sounds"
  -d "GigaAM Ukrainian"
)

compact_and_align() {
  local raw_apk="$1"
  local aligned_apk="$2"
  local repacked_apk="$WORK_DIR/repacked.apk"
  rm -f "$repacked_apk" "$aligned_apk"

  python3 - "$raw_apk" "$repacked_apk" <<'PY'
import sys, zipfile

src_path, dst_path = sys.argv[1], sys.argv[2]
KEEP_LP = {"res/raw/lp.zip", "res/raw-en/lp.zip", "res/raw-ru/lp.zip"}
KEEP_STORED_EXT = {"arsc", "png", "jpg", "jpeg", "webp", "ogg", "mp3", "wav", "gz", "zip", "prof", "profm", "sig"}

kept = 0
dropped = 0
with zipfile.ZipFile(src_path, "r") as zin, zipfile.ZipFile(dst_path, "w") as zout:
    for info in zin.infolist():
        name = info.filename
        # Drop old signature metadata before re-signing
        if name.startswith("META-INF/") and (name.endswith(".SF") or name.endswith(".RSA") or name.endswith(".DSA") or name.endswith(".EC") or name == "META-INF/MANIFEST.MF"):
            dropped += 1
            continue
        # Keep arm64-v8a only
        if name.startswith("lib/") and not name.startswith("lib/arm64-v8a/"):
            dropped += 1
            continue
        # Strip non-en/ru bundled language packs (~95 MB) and any bundled whisper blobs
        if name.endswith("/lp.zip") and name.startswith("res/raw") and name not in KEEP_LP:
            dropped += 1
            continue
        if "whisper" in name.lower() and name.startswith("assets/"):
            dropped += 1
            continue

        data = zin.read(name)
        ext = name.rsplit(".", 1)[-1].lower() if "." in name else ""
        if name == "resources.arsc" or ext in KEEP_STORED_EXT:
            comp = zipfile.ZIP_STORED
        else:
            # Compress .so (extractNativeLibs=true), .dex, .xml, .ort, etc.
            comp = zipfile.ZIP_DEFLATED

        out_info = zipfile.ZipInfo(name, date_time=(1981, 1, 1, 1, 1, 0))
        out_info.compress_type = comp
        zout.writestr(out_info, data, compress_type=comp, compresslevel=6 if comp == zipfile.ZIP_DEFLATED else None)
        kept += 1

print(f"Compacted APK: kept={kept} dropped={dropped}")
PY

  "$ZIPALIGN" -p -f 4 "$repacked_apk" "$aligned_apk"
}

sign_and_verify() {
  local aligned_apk="$1"
  local signed_apk="$2"
  rm -f "$signed_apk" "$signed_apk.idsig"

  local sign_args=(
    sign
    --ks "$KEYSTORE"
    --ks-pass "pass:$KS_PASS"
    --key-pass "pass:$KEY_PASS"
    --v1-signing-enabled true
    --v2-signing-enabled true
    --v3-signing-enabled true
    --out "$signed_apk"
  )
  if [[ -n "$KEY_ALIAS" ]]; then
    sign_args+=(--ks-key-alias "$KEY_ALIAS")
  fi
  sign_args+=("$aligned_apk")
  "$APKSIGNER" "${sign_args[@]}"
  rm -f "$signed_apk.idsig"

  local cert_out
  cert_out="$("$APKSIGNER" verify --print-certs "$signed_apk")"
  echo "$cert_out" | grep -E "Signer #1 certificate (DN|SHA-256)" || true

  if [[ "$SKIP_SHA_CHECK" != "true" && -n "$EXPECTED_SHA256" ]]; then
    local actual
    actual="$(echo "$cert_out" | grep "Signer #1 certificate SHA-256 digest:" | awk '{print tolower($NF)}')"
    local want
    want="$(echo "$EXPECTED_SHA256" | tr -d ':' | tr '[:upper:]' '[:lower:]')"
    if [[ "$actual" != "$want" ]]; then
      echo "ERROR: Signer SHA-256 mismatch! Got $actual, expected $want" >&2
      rm -f "$signed_apk"
      exit 1
    fi
  fi
}

build_variant() {
  local variant="$1" # standard or clone
  local raw_apk="$WORK_DIR/${variant}-raw.apk"
  local aligned_apk="$WORK_DIR/${variant}-aligned.apk"
  local extra_flags=()
  local suffix=""
  if [[ "$variant" == "clone" ]]; then
    extra_flags+=(-e "Install alongside the original")
    suffix="-clone"
  else
    extra_flags+=(-d "Install alongside the original")
  fi

  echo "=== Patching $variant ($VERSION) ==="
  java -Xmx4g -jar "$MORPHE_JAR" patch \
    -p "$MPP_FILE" \
    "${COMMON_PATCH_FLAGS[@]}" \
    "${extra_flags[@]}" \
    -o "$raw_apk" \
    "$INPUT_APK"

  echo "=== Compacting & zipaligning $variant ==="
  compact_and_align "$raw_apk" "$aligned_apk"

  if [[ "$ALLOW_UNSIGNED" == "true" ]]; then
    local out_apk="$OUT_DIR/SwiftKey-Reborn-Beta-${SWIFTKEY_VERSION}-v${VERSION}${suffix}-arm64-unsigned.apk"
    cp "$aligned_apk" "$out_apk"
    ls -lh "$out_apk"
  else
    local out_apk="$OUT_DIR/SwiftKey-Reborn-Beta-${SWIFTKEY_VERSION}-v${VERSION}${suffix}-arm64-signed.apk"
    echo "=== Signing & verifying $variant ==="
    sign_and_verify "$aligned_apk" "$out_apk"
    ls -lh "$out_apk"
  fi
}

build_variant standard
build_variant clone

echo "=== Done! Artifacts in $OUT_DIR ==="
ls -lh "$OUT_DIR"
