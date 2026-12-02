#!/usr/bin/env bash
set -euo pipefail

app_id=com.nexora.tunnel
source_package=com.ghostnexora.vpn
adb install -g app/build/outputs/apk/debug/app-debug.apk
adb install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell cmd deviceidle whitelist +"$app_id"
trap 'adb logcat -d -t 1000 > emulator-vpn-logcat.log || true' EXIT
adb shell am instrument -w -r \
  -e class "$source_package.VpnLaunchTest,$source_package.ProfileProtectionTest,$source_package.ProfileBundleExportTest,$source_package.tunnel.XrayActiveOutboundTest,$source_package.tunnel.SshTlsXrayConfigTest" \
  "$app_id.test/androidx.test.runner.AndroidJUnitRunner" | tee emulator-vpn-launch.log
grep -Fq 'OK (8 tests)' emulator-vpn-launch.log
