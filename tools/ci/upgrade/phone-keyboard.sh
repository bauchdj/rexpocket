#!/usr/bin/env bash
# Makes the emulator a phone with no keyboard on the desk, before it starts (upgrade-test.yml's
# pre-emulator-launch-script): the AVD android-emulator-runner made reports a hardware keyboard,
# and with one Android hides the screen keyboard and the app treats the key bar as a desk
# keyboard's (key_bar_desk_hides). The key bar check is about a phone, so the AVD has none.
#
# Usage: phone-keyboard.sh [avd name, default test]
set -euo pipefail
config="${ANDROID_AVD_HOME:-$HOME/.android/avd}/${1:-test}.avd/config.ini"
[ -f "$config" ] || { echo "no AVD config at $config" >&2; exit 1; }
sed -i '/^hw\.keyboard *=/d' "$config"
echo 'hw.keyboard = no' >>"$config"
grep '^hw\.keyboard' "$config"
