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

# Settings rows: the detail merged into the row's text, or as the next text node.
screen=''
ash() {
	case "$1" in
	uiautomator) return 0 ;;
	cat) printf '%s\n' "$screen" ;;
	*) echo "unexpected adb call: $*" >&2; return 1 ;;
	esac
}
tapped=''
tap_xy() { tapped="$1 $2"; }
screen='<hierarchy><node text="Voice typing, Off" bounds="[0,0][100,100]"/><node text="Autocorrect, On" bounds="[0,100][100,200]"/><node text="C-c key, Hold unless busy" bounds="[0,200][100,300]"/></hierarchy>'
[ "$(row_detail Autocorrect)" = On ] || { echo "merged row: got '$(row_detail Autocorrect)'"; exit 1; }
[ "$(row_detail 'C-c key')" = 'Hold unless busy' ] || { echo 'merged C-c row misread'; exit 1; }
tap_row Autocorrect && [ "$tapped" = '50 150' ] || { echo "tap_row tapped '$tapped'"; exit 1; }
screen='<hierarchy><node text="Autocorrect" bounds="[0,100][80,200]"/><node text="Off" bounds="[80,100][100,200]"/><node text="Ask the keyboard to autocorrect" bounds="[0,200][100,300]"/></hierarchy>'
[ "$(row_detail Autocorrect)" = Off ] || { echo "separate row: got '$(row_detail Autocorrect)'"; exit 1; }
tap_row Autocorrect && [ "$tapped" = '40 150' ] || { echo "tap_row tapped '$tapped'"; exit 1; }
[ -z "$(row_detail 'Arrange keys')" ] || { echo 'a missing row has a detail'; exit 1; }
echo 'PASS: Settings rows read merged or separate'
