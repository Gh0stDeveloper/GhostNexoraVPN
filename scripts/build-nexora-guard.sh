#!/usr/bin/env bash
# Builds the Rust file-protection library (libnexoraguard.so) for every
# Android ABI shipped by the app and runs its host tests first.
#
# NEXORA_EXPORT_KEY (32 characters) selects the embedded application key.
# Without it the public development key is used; files exported by such a
# build only open in builds made with the same key.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
crate="$root/native/nexora-guard"
ndk_bin="${ANDROID_SDK_ROOT:?}/ndk/${ANDROID_NDK_VERSION:-27.0.12077973}/toolchains/llvm/prebuilt/linux-x86_64/bin"
out="$root/app/build/generated/nexora/jniLibs"
api=26

rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android >/dev/null

cargo test --release --manifest-path "$crate/Cargo.toml"

build_abi() {
    local abi="$1" target="$2" clang="$3"
    test -x "$ndk_bin/$clang"
    local env_target
    env_target="$(echo "$target" | tr '[:lower:]-' '[:upper:]_')"
    export "CARGO_TARGET_${env_target}_LINKER=$ndk_bin/$clang"
    export "CC_${target//-/_}=$ndk_bin/$clang"
    export "AR_${target//-/_}=$ndk_bin/llvm-ar"
    RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384" \
        cargo build --release --locked --target "$target" --manifest-path "$crate/Cargo.toml"
    mkdir -p "$out/$abi"
    cp "$crate/target/$target/release/libnexoraguard.so" "$out/$abi/libnexoraguard.so"
}

build_abi arm64-v8a aarch64-linux-android "aarch64-linux-android${api}-clang"
build_abi armeabi-v7a armv7-linux-androideabi "armv7a-linux-androideabi${api}-clang"
build_abi x86_64 x86_64-linux-android "x86_64-linux-android${api}-clang"

echo "libnexoraguard.so built for arm64-v8a, armeabi-v7a and x86_64"
