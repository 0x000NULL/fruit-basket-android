#!/usr/bin/env bash
# Saves survive an update: installs the debug APK, makes a battery save, an auto.state and
# library.json through a debug fb.rom boot, installs a build one versionCode higher over it
# (adb install -r, as Android's installer does for an in-app update), and checks every file is
# byte-for-byte unchanged, also after the new version has started.
#
#     scripts/update-survival.sh
#
# Needs ANDROID_HOME (adb), a booted device, and FB_TEST_ROMS (or the fruit-basket-ios checkout)
# for dmg-acid2.gb, a free test ROM. Uninstalls the app first: it wipes the app's games and saves.
set -euo pipefail

adb="${ANDROID_HOME:?ANDROID_HOME is not set}/platform-tools/adb"
[ -x "$adb" ] || adb="$adb.exe"
pkg=net.ethanaldrich.fruitbasket
roms="${FB_TEST_ROMS:-../fruit-basket-ios/test-roms}"
rom="$roms/gb/dmg-acid2.gb"
[ -f "$rom" ] || { echo "no $rom (set FB_TEST_ROMS)" >&2; exit 1; }
export MSYS_NO_PATHCONV=1

# Under build/, relative: adb.exe on Windows can't see Git Bash's /tmp.
work=build/update-survival
rm -rf "$work"
mkdir -p "$work"
cleanup() {
    "$adb" shell rm -f /data/local/tmp/dmg-acid2.gb || true
    rm -rf "$work"
}
trap cleanup EXIT

# Two APKs: this build, and the same build one versionCode higher.
./gradlew --console=plain -q assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk "$work/old.apk"
./gradlew --console=plain -q assembleDebug -Pfb.versionCodeOffset=1
cp app/build/outputs/apk/debug/app-debug.apk "$work/new.apk"
# Put the normal build back, so later steps install what they expect.
./gradlew --console=plain -q assembleDebug

as_app() { "$adb" exec-out run-as "$pkg" "$@"; }
version() { "$adb" shell dumpsys package "$pkg" | grep -o 'versionCode=[0-9]*' | head -1 | cut -d= -f2; }

"$adb" uninstall "$pkg" > /dev/null 2>&1 || true
"$adb" install "$work/old.apk" > /dev/null
old_version="$(version)"
echo "installed versionCode $old_version"

# Play for a moment, then Home: onPause writes auto.state, the session wrote library.json.
"$adb" push "$rom" /data/local/tmp/dmg-acid2.gb > /dev/null
"$adb" shell am start -W -n "$pkg/.MainActivity" --es fb.rom /data/local/tmp/dmg-acid2.gb > /dev/null
sleep 10
"$adb" shell input keyevent KEYCODE_HOME
sleep 3
"$adb" shell am force-stop "$pkg"
# dmg-acid2 has no battery RAM, so write its .sav the way the app would (after force-stop, so
# nothing overwrites it).
"$adb" shell "run-as $pkg sh -c 'printf fruit-basket-save-$RANDOM$RANDOM > files/Olive/games/dmg-acid2.sav'"

files="$(as_app find files -type f \( -name '*.sav' -o -name 'auto.state' -o -name 'library.json' -o -name 'dmg-acid2.gb' \) | tr -d '\r' | sort)"
echo "$files"
for want in dmg-acid2.sav auto.state library.json dmg-acid2.gb; do
    echo "$files" | grep -q "/$want\$" || { echo "missing $want before the update" >&2; exit 1; }
done
# shellcheck disable=SC2086
before="$(as_app sha256sum $files | tr -d '\r')"

"$adb" install -r "$work/new.apk" > /dev/null
new_version="$(version)"
echo "updated to versionCode $new_version"
[ "$new_version" -gt "$old_version" ] || { echo "the update didn't raise versionCode" >&2; exit 1; }

# shellcheck disable=SC2086
after="$(as_app sha256sum $files | tr -d '\r')"
if [ "$before" != "$after" ]; then
    echo "files changed across the update:" >&2
    diff <(echo "$before") <(echo "$after") >&2 || true
    exit 1
fi

# The new version starts, and still leaves the save, the state and the game alone.
"$adb" shell am start -W -n "$pkg/.MainActivity" > /dev/null
sleep 5
"$adb" shell am force-stop "$pkg"
kept="$(echo "$files" | grep -v 'library.json$')"
# shellcheck disable=SC2086
started="$(as_app sha256sum $kept | tr -d '\r')"
[ "$started" = "$(echo "$before" | grep -v 'library.json$')" ] || { echo "files changed after the new version started" >&2; exit 1; }
as_app find files -name library.json | grep -q . || { echo "library.json is gone after the new version started" >&2; exit 1; }

"$adb" uninstall "$pkg" > /dev/null
echo "saves survived the update (versionCode $old_version -> $new_version)"
