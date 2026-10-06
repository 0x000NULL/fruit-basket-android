#!/usr/bin/env bash
# Runs the screenshot tour (app/src/androidTest/.../tour/ScreenshotTour.kt) on the connected
# device or AVD and pulls the PNGs into an output folder (default build/tour), the Android
# counterpart of the iOS FruitBasketScreenshots scheme + scripts/export-screenshots.sh.
#
#     scripts/screenshot-tour.sh [outdir] [test method]
#
# Needs ANDROID_HOME (adb) and a booted device. Installs the debug app and its test APK; the
# tour wipes the app's games, saves and settings.
set -euo pipefail

out="${1:-build/tour}"
method="${2:-}"
adb="${ANDROID_HOME:?ANDROID_HOME is not set}/platform-tools/adb"
[ -x "$adb" ] || adb="$adb.exe"
pkg=net.ethanaldrich.fruitbasket
remote=/sdcard/Android/data/$pkg/files/tour

./gradlew --console=plain -q installDebug installDebugAndroidTest

export MSYS_NO_PATHCONV=1
"$adb" shell rm -rf "$remote"
class="$pkg.tour.ScreenshotTour${method:+#$method}"
log=$("$adb" shell am instrument -w -e class "$class" "$pkg.test/androidx.test.runner.AndroidJUnitRunner")
echo "$log" | tail -5

rm -rf "$out"
mkdir -p "$out"
"$adb" pull "$remote/." "$out" > /dev/null
echo "$(ls "$out" | wc -l) screenshots in $out"

# am instrument exits 0 even when tests fail; its summary says OK only when all passed.
echo "$log" | grep -q "^OK (" || { echo "screenshot tour failed" >&2; exit 1; }
