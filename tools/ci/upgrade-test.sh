#!/bin/sh
# In-place upgrade on a running emulator: install the released APK, start it, save a host through a
# rexpocket://add link, then install the new APK over it (adb install -r keeps the data) and check
# that the host is still there and that nothing crashed. Fails on any of those.
# Usage: upgrade-test.sh <old.apk> <new.apk> <shots-dir>
set -u
OLD=$1 NEW=$2 SHOTS=$3
PKG=me.leaver.rexpocket
mkdir -p "$SHOTS"
fail() { echo "FAIL: $*"; exit 1; }

ui_has() { # whether the screen's accessibility tree has text $1
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb shell cat /sdcard/ui.xml | grep -q "$1"
}
tap_text() { # tap the centre of the first node whose text is $1
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  b=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -m1 "text=\"$1\"" | grep -o 'bounds="[^"]*"' | grep -oE '[0-9]+' | tr '\n' ' ')
  set -- $b
  [ $# -eq 4 ] || return 1
  adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
}
version() { adb shell dumpsys package $PKG | grep -E "versionCode|versionName|firstInstallTime|lastUpdateTime" | sed 's/^ */  /'; }
first_install() { adb shell dumpsys package $PKG | grep -m1 firstInstallTime | tr -d ' \r'; }

adb uninstall $PKG >/dev/null 2>&1
echo "== install old"
adb install "$OLD" || fail "the old APK did not install"
version
adb shell am start -W -n $PKG/.MainActivity
sleep 10
adb shell am start -W -a android.intent.action.VIEW -d "'rexpocket://add?addr=10.0.2.2:7297&name=UpgradeProbe'" $PKG
sleep 5
tap_text Save || fail "no Save button on the add-host dialog"
sleep 3
ui_has UpgradeProbe || fail "the old build did not show the saved host"
adb exec-out screencap -p > "$SHOTS/old.png"
before=$(first_install)
adb shell am force-stop $PKG
adb logcat -c

echo "== install new over it"
adb install -r "$NEW" || fail "the new APK did not install over the old one (signer or versionCode)"
version
[ "$(first_install)" = "$before" ] || fail "the app was reinstalled, not updated"
adb shell am start -W -n $PKG/.MainActivity
sleep 20
adb exec-out screencap -p > "$SHOTS/new-first.png"
# A fresh install that gained a host gets the guided tour at its next start, as the old build does.
tap_text "Skip tour" && sleep 2
adb exec-out screencap -p > "$SHOTS/new.png"
[ -n "$(adb shell pidof $PKG | tr -d '\r')" ] || fail "the new build is not running"
ui_has UpgradeProbe || fail "the host saved before the upgrade is gone"
if adb logcat -d -b crash | grep -q "$PKG"; then
  adb logcat -d -b crash | grep -A20 "$PKG" | head -40
  fail "the new build crashed"
fi
echo "PASS: updated in place, the saved host is there, no crash"
