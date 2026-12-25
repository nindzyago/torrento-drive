#!/bin/sh
# Builds the torrent engine (Rust) into app/src/main/jniLibs, for the processors given or those TV boxes have.
set -eu
cd "$(dirname "$0")/../engine"
[ $# -gt 0 ] || set -- armeabi-v7a arm64-v8a
for abi; do set -- "$@" -t "$abi"; shift; done
cargo ndk "$@" --platform 28 -o ../app/src/main/jniLibs build --release
