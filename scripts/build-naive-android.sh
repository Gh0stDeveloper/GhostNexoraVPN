#!/usr/bin/env bash
set -euo pipefail

# Packages the standalone `naive` binary as an Android-executable PIE
# (libgnxnaive.so) for each supported ABI. naive provides the NaiveProxy
# client that neither Xray-core nor the bundled sing-box can speak. It runs
# as a subprocess exposing a local SOCKS inbound; the Xray TUN then routes
# to that SOCKS endpoint, reusing the same bridge mechanism already used
# for the SSH family and for TUIC via sing-box.
#
# naive is built from the Chromium tree, so it cannot be compiled here with
# a plain Go cross-build (building it from source needs depot_tools and the
# full Chromium toolchain). Instead this script downloads the prebuilt
# Android plugin APKs published by upstream (klzgrad/naiveproxy), verifies
# their SHA-256, and extracts the PIE binary each APK already ships as
# lib/<abi>/libnaive.so — the same trust model as the prebuilt Xray AAR
# fetched by fetch-xray-core.sh. Only the three ABIs in the app's
# abiFilters are packaged (x86 is published upstream but unused).

root="$(cd "$(dirname "$0")/.." && pwd)"
version="${NAIVE_TAG:-v154.0.8037.49-5}"
base="https://github.com/klzgrad/naiveproxy/releases/download/$version"

# Pinned SHA-256 of the upstream plugin APKs for $version.
declare -A apk_sha256=(
    [arm64-v8a]=3a532e6894d87c1fca5c527d3598892627829c76cb5b75ed831555f384841bd0
    [armeabi-v7a]=9acbf08afea2d35aad492d5312444b6aecd5fafa41f29d794d4821549f330da5
    [x86_64]=af3e8070e882f0008b6511394ae4d3737ece508e9b34abee94cb2f59ddb5e940
)

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

package_abi() {
    local abi="$1"
    local apk="$work/naiveproxy-plugin-$version-$abi.apk"
    local output="$root/app/build/generated/naive/jniLibs/$abi"
    curl -fsSL -o "$apk" "$base/naiveproxy-plugin-$version-$abi.apk"
    printf '%s  %s\n' "${apk_sha256[$abi]}" "$apk" | sha256sum -c -
    mkdir -p "$output"
    unzip -o -q "$apk" "lib/$abi/libnaive.so" -d "$work/unpack-$abi"
    mv "$work/unpack-$abi/lib/$abi/libnaive.so" "$output/libgnxnaive.so"
    chmod 755 "$output/libgnxnaive.so"
    file "$output/libgnxnaive.so" | grep -q "pie executable" || {
        echo "libgnxnaive.so for $abi is not a PIE executable" >&2
        exit 1
    }
}
package_abi arm64-v8a
package_abi armeabi-v7a
package_abi x86_64

mkdir -p "$root/app/build/generated/naive/licenses"
curl -fsSL -o "$root/app/build/generated/naive/licenses/naive.txt" \
    "https://raw.githubusercontent.com/klzgrad/naiveproxy/$version/LICENSE"
grep -q "The Chromium Authors" "$root/app/build/generated/naive/licenses/naive.txt"
