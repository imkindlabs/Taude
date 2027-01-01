#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0
#
# Builds the engine that runs models on the phone: llama.cpp's own server (MIT licence).
# A new kind of model usually needs a newer engine. To move on: change TAG, run this once with SHA256 empty,
# write down the sum it prints, build the app and run its tests.
#
#   build.sh [arm64-v8a] [x86_64]     x86_64 is for the emulator only and stays out of the released app
set -euo pipefail

TAG=b13754
SHA256=94a16db628416773c2da8b025d70c359da43ebce62f288f7aaba3236b8285a42
NDK_VERSION=29.0.14206865
CMAKE_VERSION=3.31.5

here="$(cd "$(dirname "$0")" && pwd)"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Set ANDROID_HOME to the Android SDK}}"
command -v cygpath >/dev/null && sdk="$(cygpath -m "$sdk")" && here="$(cygpath -m "$here")"
ndk="$sdk/ndk/$NDK_VERSION"
tools="$sdk/cmake/$CMAKE_VERSION/bin"
work="${ENGINE_WORK:-$here/work}"
source="$work/llama.cpp-$TAG"
[ $# -gt 0 ] || set -- arm64-v8a x86_64

mkdir -p "$work"
if [ ! -f "$source/.whole" ]; then
  archive="$work/llama-$TAG.tar.gz"
  [ -f "$archive" ] || curl -fL --retry 5 -C - -o "$archive" "https://github.com/ggml-org/llama.cpp/archive/refs/tags/$TAG.tar.gz"
  sum="$(sha256sum "$archive" | cut -d' ' -f1)"
  if [ -z "$SHA256" ]; then echo "SHA256=$sum"; elif [ "$sum" != "$SHA256" ]; then echo "$archive is not the expected file: $sum" >&2; exit 1; fi
  (cd "$work" && tar -xzf "llama-$TAG.tar.gz")
  touch "$source/.whole"
fi

for abi in "$@"; do
  build="$work/build-$TAG-$abi"
  # Each phone gets the variant of the calculating part that its processor is fastest with, chosen when it starts.
  "$tools/cmake" -S "$source" -B "$build" -G Ninja -DCMAKE_MAKE_PROGRAM="$tools/ninja" \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-28 \
    -DANDROID_STL=c++_shared -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_C_FLAGS="-ffunction-sections -fdata-sections" -DCMAKE_CXX_FLAGS="-ffunction-sections -fdata-sections" \
    -DCMAKE_SHARED_LINKER_FLAGS="-Wl,--gc-sections" -DCMAKE_EXE_LINKER_FLAGS="-Wl,--gc-sections" \
    -DCMAKE_INSTALL_RPATH='$ORIGIN' -DCMAKE_BUILD_WITH_INSTALL_RPATH=ON -DBUILD_SHARED_LIBS=ON \
    -DGGML_BACKEND_DL=ON -DGGML_CPU_ALL_VARIANTS=ON -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF \
    -DLLAMA_BUILD_IS_DEV=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_APP=OFF -DLLAMA_BUILD_UI=OFF \
    -DLLAMA_USE_PREBUILT_UI=OFF -DLLAMA_OPENSSL=OFF -DLLAMA_SUBPROCESS=OFF
  "$tools/cmake" --build "$build" --target llama-server ${JOBS:+-j "$JOBS"}

  out="$here/libs/$abi"
  rm -rf "$out" && mkdir -p "$out"
  strip="$(ls "$ndk"/toolchains/llvm/prebuilt/*/bin/llvm-strip* | head -1)"
  for file in "$build"/bin/*.so; do "$strip" --strip-unneeded -o "$out/$(basename "$file")" "$file"; done
  # Android unpacks and allows to run only what is called lib*.so.
  "$strip" -o "$out/libtaude-engine.so" "$build/bin/llama-server"
  case "$abi" in arm64-v8a) triple=aarch64-linux-android ;; x86_64) triple=x86_64-linux-android ;; esac
  "$strip" --strip-unneeded -o "$out/libc++_shared.so" "$(ls "$ndk"/toolchains/llvm/prebuilt/*/sysroot/usr/lib/$triple/libc++_shared.so)"
  du -ch "$out"/* | sort -h | tail -20
done

# The voice that reads aloud is a small program of its own.
bash "$here/voice/build.sh" "$@"

# What this engine can run, so the app can tell before anybody downloads a model that is too new for it.
mkdir -p "$here/info"
{ echo "$TAG"; sed -n '/LLM_ARCH_NAMES = {/,/^};/p' "$source/src/llama-arch.cpp" | grep -oE '"[^"(]+"' | tr -d '"' | grep -vx clip; } > "$here/info/engine.txt"
[ "$(wc -l < "$here/info/engine.txt")" -gt 100 ] || { echo "The list of model designs was not found in llama-arch.cpp" >&2; exit 1; }
