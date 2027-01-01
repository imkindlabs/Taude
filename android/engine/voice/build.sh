#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0
#
# Builds the program that reads aloud on the phone: voice.c with the needed part of audio.cpp (Apache-2.0).
# ../build.sh runs it at its end, as it makes the folder anew. To move on: change TAG, run this once with SHA256 empty and
# write down the sum it prints.
#
#   voice/build.sh [arm64-v8a] [x86_64]
set -euo pipefail

TAG=v0.9.10-preview-unsloth.1
SHA256=0c5919d58deb3ce6ccdba83aefa3f992ea9f06c10976dc1bfe2cf984472da9b6
NDK_VERSION=29.0.14206865
CMAKE_VERSION=3.31.5
VOICES=supertonic

here="$(cd "$(dirname "$0")" && pwd)"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Set ANDROID_HOME to the Android SDK}}"
command -v cygpath >/dev/null && sdk="$(cygpath -m "$sdk")" && here="$(cygpath -m "$here")"
ndk="$sdk/ndk/$NDK_VERSION"
tools="$sdk/cmake/$CMAKE_VERSION/bin"
work="${ENGINE_WORK:-$here/../work}"
source="$work/audio.cpp-$TAG"
[ $# -gt 0 ] || set -- arm64-v8a x86_64

mkdir -p "$work"
if [ ! -f "$source/.whole" ]; then
  archive="$work/audio-$TAG.tar.gz"
  [ -f "$archive" ] || curl -fL --retry 5 -C - -o "$archive" "https://github.com/unslothai/audio.cpp/releases/download/$TAG/audio.cpp-source-$TAG.tar.gz"
  sum="$(sha256sum "$archive" | cut -d' ' -f1)"
  if [ -z "$SHA256" ]; then echo "SHA256=$sum"; elif [ "$sum" != "$SHA256" ]; then echo "$archive is not the expected file: $sum" >&2; exit 1; fi
  (cd "$work" && tar -xzf "audio-$TAG.tar.gz")
  touch "$source/.whole"
fi

make() { # ABI, the processor's abilities, the file's name
  local build="$work/voice-$TAG-$1-$3" flags="$2 -ffunction-sections -fdata-sections"
  "$tools/cmake" -S "$here" -B "$build" -G Ninja -DCMAKE_MAKE_PROGRAM="$tools/ninja" -DAUDIOCPP_SOURCE="$source" \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$1" -DANDROID_PLATFORM=android-28 \
    -DANDROID_STL=c++_static -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_C_FLAGS="$flags" -DCMAKE_CXX_FLAGS="$flags" -DCMAKE_EXE_LINKER_FLAGS="-Wl,--gc-sections" \
    -DENGINE_ENABLE_NATIVE_CPU=OFF -DENGINE_ENABLE_OPENMP=OFF -DGGML_OPENMP=OFF -DAUDIOCPP_MODEL_SET=custom -DAUDIOCPP_MODELS="$VOICES"
  "$tools/cmake" --build "$build" --target taude-voice ${JOBS:+-j "$JOBS"}
  mkdir -p "$here/../libs/$1"
  "$(ls "$ndk"/toolchains/llvm/prebuilt/*/bin/llvm-strip* | head -1)" -o "$here/../libs/$1/$3.so" "$build/taude-voice"
  ls -l "$here/../libs/$1/$3.so"
}

# Android unpacks and allows to run only what is called lib*.so. Phones since about 2018 have what the first one needs.
for abi in "$@"; do
  case "$abi" in
    arm64-v8a) make "$abi" "-march=armv8.2-a+dotprod+fp16" libtaude-voice; make "$abi" "-march=armv8-a" libtaude-voice-plain ;;
    x86_64) make "$abi" "" libtaude-voice ;;
  esac
done
