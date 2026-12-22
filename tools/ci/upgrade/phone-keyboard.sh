#!/usr/bin/env bash
# Makes the emulator a phone with no keyboard on the desk, before it starts (upgrade-test.yml's
# pre-emulator-launch-script). The x86_64 emulator is a PC underneath: its PS/2 controller gives
# Android an "AT Translated Set 2 keyboard", an alphabetic keyboard on the desk, whatever
# hw.keyboard says. With one, Android hides the screen keyboard and the app treats the key bar as
# a desk keyboard's (key_bar_desk_hides). The key bar check is about a phone, so the AVD has none:
# no emulated keyboard (hw.keyboard) and the kernel leaves the PS/2 keyboard alone (i8042.nokbd).
#
# Usage: phone-keyboard.sh [avd name, default test]
set -euo pipefail
config="${ANDROID_AVD_HOME:-$HOME/.android/avd}/${1:-test}.avd/config.ini"
[ -f "$config" ] || { echo "no AVD config at $config" >&2; exit 1; }
sed -i '/^hw\.keyboard *=/d; /^kernel\.parameters *=/d' "$config"
echo 'hw.keyboard = no' >>"$config"
echo 'kernel.parameters = i8042.nokbd=1' >>"$config"
grep '^hw\.keyboard\|^kernel\.parameters' "$config"
