#!/usr/bin/env bash
# Runs on Actions: dialog fixtures ensure a launcher ANR cannot turn a tap into a false success.
set -euo pipefail
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
SHOTS=$WORK/shots
mkdir -p "$SHOTS"
. "$(dirname "$0")/ui.sh"

sleep() { :; }
launcher='<hierarchy><node text="Pixel Launcher isn&apos;t responding"/><node text="Close app" bounds="[0,0][100,100]"/><node text="Wait" bounds="[0,100][100,200]"/><node text="Join tailnet" bounds="[0,200][100,300]"/></hierarchy>'
app='<hierarchy><node text="RexPocket isn&apos;t responding"/><node text="Close app" bounds="[0,0][100,100]"/><node text="Wait" bounds="[0,100][100,200]"/><node text="Join tailnet" bounds="[0,200][100,300]"/></hierarchy>'
ready='<hierarchy><node text="Join tailnet" bounds="[0,200][100,300]"/></hierarchy>'
mode=launcher
closed=0
taps=0
ash() {
	case "$1" in
	uiautomator) return 0 ;;
	cat)
		if [ "$mode" = app ]; then printf '%s\n' "$app"
		elif [ "$closed" = 1 ]; then printf '%s\n' "$ready"
		else printf '%s\n' "$launcher"; fi ;;
	*) echo "unexpected adb call: $*" >&2; return 1 ;;
	esac
}
tap_xy() {
	taps=$((taps + 1))
	if [ "$1 $2" = '50 50' ] && [ "$mode" = launcher ]; then closed=1; fi
}

tap 'Join tailnet'
[ "$closed" = 1 ] && [ "$taps" = 2 ] || { echo 'launcher was not closed before the requested tap'; exit 1; }
[ -s "$SHOTS/system-dialog.xml" ] || { echo 'missing dialog evidence'; exit 1; }
mode=app
taps=0
if tap 'Join tailnet'; then echo 'an app ANR incorrectly allowed a tap'; exit 1; fi
[ "$taps" = 0 ] || { echo 'an app ANR was dismissed or obscured content was tapped'; exit 1; }
mode=launcher
closed=0
taps=0
tap_xy() { taps=$((taps + 1)); }
if tap 'Join tailnet'; then echo 'a persistent launcher ANR incorrectly allowed a tap'; exit 1; fi
[ "$taps" = 5 ] || { echo 'unexpected launcher retry bound'; exit 1; }
echo 'PASS: launcher ANRs close, app ANRs and persistent obscuring dialogs fail'
