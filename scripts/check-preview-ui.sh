#!/usr/bin/env bash
# Run only on the disposable API 35 test emulator.
set -euo pipefail
app=ir.raha.netmonitor.preview
screen() {
    local name="$1" text="$2"
    adb shell am start -W -n "$app/ir.raha.netmonitor.MainActivity"
    for i in {1..8}; do
        sleep 2
        adb shell uiautomator dump "/sdcard/$name.xml" || continue
        adb pull "/sdcard/$name.xml" || continue
        if grep -q "Quickstep isn't responding" "$name.xml"; then
            # A launcher dialog occasionally covers the app on a cold emulator.
            # Never dismiss an app failure or a permission dialog.
            adb shell input keyevent KEYCODE_BACK
            continue
        fi
        if grep -Fq "package=\"$app\"" "$name.xml" && grep -q 'مصرف امروز' "$name.xml" && grep -q "$text" "$name.xml"; then
            return 0
        fi
    done
    adb exec-out screencap -p > dashboard.png
    return 1
}
sha256sum app-preview.apk
adb install app-preview.apk
screen home 'دسترسی به آمار مصرف فعال نیست'
adb shell appops set "$app" GET_USAGE_STATS allow
adb shell am force-stop "$app"
screen allowed 'منبع'
adb exec-out screencap -p > dashboard.png
