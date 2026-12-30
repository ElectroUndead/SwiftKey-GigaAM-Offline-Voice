#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
OUT_DIR="$ROOT_DIR/patches/src/main/resources/gigaam/lib/arm64-v8a"
OUT_SO="$OUT_DIR/libespeak_jni.so"

ESPEAK_SRC="${ESPEAK_SRC:-/Users/california/.gemini/antigravity/brain/f8c77d22-267c-4ca4-8fc6-6a0d9a1cb3ed/scratch/espeak-ng-src}"
ESPEAK_BUILD="${ESPEAK_BUILD:-/Users/california/.gemini/antigravity/brain/f8c77d22-267c-4ca4-8fc6-6a0d9a1cb3ed/scratch/espeak-ng-build-arm64}"

NDK_DIR="${ANDROID_NDK_HOME:-}"
if [ -z "$NDK_DIR" ] && [ -n "${ANDROID_HOME:-}" ] && [ -d "$ANDROID_HOME/ndk" ]; then
  NDK_DIR="$(ls -d "$ANDROID_HOME/ndk"/* 2>/dev/null | sort -V | tail -n 1 || true)"
fi
if [ -z "$NDK_DIR" ] && [ -d "$HOME/Library/Android/sdk/ndk" ]; then
  NDK_DIR="$(ls -d "$HOME/Library/Android/sdk/ndk"/* 2>/dev/null | sort -V | tail -n 1 || true)"
fi
if [ -z "$NDK_DIR" ] || [ ! -d "$NDK_DIR" ]; then
  echo "ERROR: Android NDK not found. Set ANDROID_NDK_HOME." >&2
  exit 1
fi

HOST_TAG="$(uname -s | tr '[:upper:]' '[:lower:]')-x86_64"
TOOLCHAIN="$NDK_DIR/toolchains/llvm/prebuilt/$HOST_TAG"
CXX="$TOOLCHAIN/bin/aarch64-linux-android26-clang++"
STRIP="$TOOLCHAIN/bin/llvm-strip"

mkdir -p "$OUT_DIR"

"$CXX" -std=c++17 -Os -fPIC -shared \
  -Wall -Wextra -Wno-unused-parameter \
  -ffunction-sections -fdata-sections \
  -fvisibility=hidden \
  -I"$ESPEAK_SRC/src/include" \
  "$SCRIPT_DIR/espeak_jni.cpp" \
  "$ESPEAK_BUILD/src/libespeak-ng/libespeak-ng.a" \
  "$ESPEAK_BUILD/src/ucd-tools/libucd.a" \
  -static-libstdc++ \
  -llog -lm \
  -Wl,--gc-sections \
  -Wl,-z,max-page-size=16384 \
  -Wl,--exclude-libs,ALL \
  -o "$OUT_SO"

"$STRIP" --strip-unneeded "$OUT_SO"
ls -lh "$OUT_SO"
