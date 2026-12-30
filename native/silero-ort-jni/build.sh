#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
NDK_DIR="${ANDROID_NDK_HOME:-$(ls -d "$HOME/Library/Android/sdk/ndk/"* 2>/dev/null | sort -V | tail -n 1)}"

if [[ -z "$NDK_DIR" || ! -d "$NDK_DIR" ]]; then
  echo "Android NDK not found. Set ANDROID_NDK_HOME." >&2
  exit 1
fi

HOST_TAG="darwin-x86_64"
[[ -d "$NDK_DIR/toolchains/llvm/prebuilt/darwin-arm64" ]] && HOST_TAG="darwin-arm64"
CXX="$NDK_DIR/toolchains/llvm/prebuilt/$HOST_TAG/bin/aarch64-linux-android26-clang++"
STRIP="$NDK_DIR/toolchains/llvm/prebuilt/$HOST_TAG/bin/llvm-strip"

OUT_SO="$REPO_ROOT/patches/src/main/resources/gigaam/lib/arm64-v8a/libsilero_ort_jni.so"
mkdir -p "$(dirname "$OUT_SO")"

"$CXX" \
  -O3 \
  -std=c++17 \
  -fPIC \
  -shared \
  -fno-exceptions \
  -fno-rtti \
  -fvisibility=hidden \
  -static-libstdc++ \
  -Wl,-z,max-page-size=16384 \
  -I"$SCRIPT_DIR" \
  "$SCRIPT_DIR/silero_ort_jni.cpp" \
  -o "$OUT_SO" \
  -llog -ldl -lm

"$STRIP" --strip-unneeded "$OUT_SO"
ls -lh "$OUT_SO"
