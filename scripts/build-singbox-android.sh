#!/usr/bin/env bash
set -euo pipefail

# Builds sing-box as an Android-executable PIE binary (libgnxsingbox.so) for
# each supported ABI. sing-box provides the TUIC (and Hysteria2/QUIC) client
# that Xray-core cannot speak. It runs as a subprocess exposing a local SOCKS
# inbound; the Xray TUN then routes to that SOCKS endpoint, reusing the same
# bridge mechanism already used for the SSH family.

root="$(cd "$(dirname "$0")/.." && pwd)"
ndk_bin="${ANDROID_SDK_ROOT:?}/ndk/${ANDROID_NDK_VERSION:-27.0.12077973}/toolchains/llvm/prebuilt/linux-x86_64/bin"
version="${SINGBOX_TAG:-v1.14.6}"
# QUIC is required for TUIC and Hysteria2; uTLS improves TLS camouflage.
tags="with_quic,with_utls"

upstream="$(mktemp -d)"
trap 'rm -rf "$upstream"' EXIT
git -C "$upstream" init --quiet
git -C "$upstream" fetch --quiet --depth=1 https://github.com/SagerNet/sing-box.git "refs/tags/$version"
git -C "$upstream" checkout --quiet --detach FETCH_HEAD

cd "$upstream"
ldflags="-s -w -X github.com/sagernet/sing-box/constant.Version=${version#v} -extldflags=-Wl,-z,max-page-size=16384,-z,common-page-size=16384"

# Validate on the host build machine that the pinned tag and build tags compile
# and that the resulting binary is the expected sing-box.
go build -mod=readonly -tags "$tags" -trimpath -ldflags="-X github.com/sagernet/sing-box/constant.Version=${version#v}" \
    -o "$upstream/gnx-singbox" ./cmd/sing-box
"$upstream/gnx-singbox" version

build_abi() {
    local abi="$1" arch="$2" compiler="$3"
    local output="$root/app/build/generated/singbox/jniLibs/$abi"
    test -x "$ndk_bin/$compiler"
    mkdir -p "$output"
    GOOS=android GOARCH="$arch" CGO_ENABLED=1 CC="$ndk_bin/$compiler" \
        go build -mod=readonly -tags "$tags" -trimpath -buildmode=pie -ldflags="$ldflags" \
        -o "$output/libgnxsingbox.so" ./cmd/sing-box
}
build_abi arm64-v8a arm64 aarch64-linux-android26-clang
GOARM=7 build_abi armeabi-v7a arm armv7a-linux-androideabi26-clang
build_abi x86_64 amd64 x86_64-linux-android26-clang

mkdir -p "$root/app/build/generated/singbox/licenses"
cp LICENSE "$root/app/build/generated/singbox/licenses/sing-box.txt"
