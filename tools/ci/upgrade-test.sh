#!/usr/bin/env bash
# In-place upgrade on a running emulator. The released APK is installed and given, through its own
# screens:
#   - a host (UpgradeProbe), from a rexpocket://add link;
#   - an SSH host (KeyProbe, ssh://probe@10.0.2.2:2222) that signs in with a private key, connected
#     once so its host key is trusted and pinned, and the key seen accepted by the runner's sshd;
#   - with NB_URL set (upgrade-test.yml's netbird-x86_64 job): a Netbird identity - the node joined
#     with a setup key and seen connected on the management server;
#   - with REX_SESSION set (the release jobs, with a Rex on the runner that UpgradeProbe reaches):
#     Settings › Keyboard's Autocorrect turned off and on again, so On is stored and not merely the
#     old default; the C-c key at Hold; and Tab taken off the key bar in Arrange keys.
# Then the new APK is installed over it (adb install -r keeps the data) and must still have all of
# it, working: the hosts are listed, the saved key signs in again without a new trust prompt, the
# same Netbird peer comes back without a setup key, Autocorrect is still On and the C-c key still
# Hold, Tab is still off the bar, the key bar is on screen in UpgradeProbe's terminal with the
# screen keyboard down (the old build left the key bar at its default), and nothing crashed. Fails
# on the first loss, with a `FAIL: ...` line and a screenshot.
#
# Usage: upgrade-test.sh <old.apk> <new.apk> <shots-dir>
# Env:   SSHD_DIR (from upgrade/sshd-up.sh); NB_URL, NB_PAT, NB_SETUP_KEY (from upgrade/netbird-up.sh);
#        REX_SESSION, the name of a session on the Rex at 10.0.2.2:7297.
#
# The APKs are release builds - not debuggable, no run-as - so everything is done and read through
# the UI (uiautomator), adb, and the servers on the runner (sshd's log, Netbird's management API).
set -u
OLD=$1 NEW=$2 SHOTS=$3
PKG=me.leaver.rexpocket
SSHD_DIR=${SSHD_DIR:?SSHD_DIR: run tools/ci/upgrade/sshd-up.sh first}
NB_URL=${NB_URL:-}
REX_SESSION=${REX_SESSION:-}
WORK=$(mktemp -d)
mkdir -p "$SHOTS"
# shellcheck source=upgrade/ui.sh
. "$(dirname "$0")/upgrade/ui.sh"

SSH_ADDR=ssh://probe@10.0.2.2:2222
KEY_FP=$(cat "$SSHD_DIR/probe_key.fp")
NB_HOST=upgrade-probe
OLD_PINNED=0

version() { ash dumpsys package $PKG | grep -E "versionCode|versionName|firstInstallTime|lastUpdateTime" | sed 's/^ */  /'; }
first_install() { ash dumpsys package $PKG | grep -m1 firstInstallTime | tr -d ' \r'; }

# What the app's own screens may put in the way: the guided tour, Android's permission prompts, and
# the offer of a newer release that an old build older than the newest one makes once a run.
clear_popups() {
	local i
	for i in 1 2 3; do
		dump || return 0
		if [ -n "$(find_label 'Skip tour')" ]; then
			tap 'Skip tour'
		elif grep -q 'package="com\.\(google\.\)\?android\.permissioncontroller"' "$UI" && [ -n "$(find_label Allow)" ]; then
			tap Allow
		elif grep -qE ' text="RexPocket [^"]+ is available"' "$UI" && [ -n "$(find_label Later)" ]; then
			tap Later
		else
			return 0
		fi
		sleep 2
	done
}

# --- Keyboard settings and the key bar ------------------------------------------------------------

# Home, with no sheet over it: Back until the home's own buttons are all there is, never past it
# (Back on the home screen would leave the app).
back_home() {
	local i
	for i in 1 2 3 4 5; do
		dump || return 1
		if [ -n "$(find_label 'Home actions')" ] &&
			! grep -qE -e ' text="(Settings|Arrange keys)"' -e ' text="Keyboard(, [^"]*)?"' "$UI"; then
			return 0
		fi
		ash input keyevent 4
		sleep 1
	done
	return 1
}

open_keyboard_settings() { # $1 old|new: Settings › Keyboard, from the home screen
	tap Settings || fail "no Settings button on the $1 home screen"
	sleep 2
	tap_row Keyboard || fail "no Keyboard row in the $1 build's Settings"
	sleep 1
	[ -n "$(row_detail Autocorrect)" ] || fail "no Autocorrect row with a detail on the $1 build's Settings › Keyboard"
}

# The key pill's Tab: on the bar it is the key named Tab; in Arrange keys its row has Remove Tab.
tab_on_bar() { nodes | grep -qF -e ' content-desc="Tab"' -e ' text="Tab"'; }

seed_keyboard() {
	echo "== old: Autocorrect stored On, the C-c key at Hold, Tab off the key bar"
	open_keyboard_settings old
	echo "old: Autocorrect $(row_detail Autocorrect), C-c key $(row_detail 'C-c key')"
	# On by default up to pocket.212, Off from pocket.217 (and in the new build): to Off if the old
	# build starts On, then On, so On is stored whichever release is the old one.
	local i
	if [ "$(row_detail Autocorrect)" != Off ]; then
		tap_row Autocorrect || fail "no Autocorrect row in the old build's Settings › Keyboard"
		sleep 1
	fi
	[ "$(row_detail Autocorrect)" = Off ] || fail "Autocorrect did not turn off in the old build (it says $(row_detail Autocorrect))"
	tap_row Autocorrect
	sleep 1
	[ "$(row_detail Autocorrect)" = On ] || fail "Autocorrect did not turn on in the old build (it says $(row_detail Autocorrect))"
	# Up to pocket.217 the row steps Tap > Hold > Tap on a tap; from pocket.222 it opens a chooser of
	# both (each with its line, and Cancel), which closes on a pick. Either old release may be tested.
	for i in 1 2; do
		[ "$(row_detail 'C-c key')" = 'Hold unless busy' ] && break
		tap_row 'C-c key' || fail "no C-c key row in the old build's Settings › Keyboard"
		sleep 1
		if has ' text="Cancel"'; then
			echo "old: the C-c key row opened a chooser"
			tap 'Hold unless busy' || fail "no Hold unless busy in the old build's C-c key chooser"
			sleep 1
		fi
	done
	[ "$(row_detail 'C-c key')" = 'Hold unless busy' ] || fail "the C-c key did not go to Hold in the old build (it says $(row_detail 'C-c key'))"
	shot old-keyboard-settings
	tap_row 'Arrange keys' || fail "no Arrange keys row in the old build's Settings › Keyboard"
	wait_for 'content-desc="Remove Esc"' 15 || fail "the old build's Arrange keys did not open (no Remove Esc)"
	scroll_to 'Remove Tab' || fail "no Remove Tab in the old build's Arrange keys: Tab is not on its key bar"
	tap 'Remove Tab'
	sleep 1
	if has 'content-desc="Remove Tab"'; then fail "Remove Tab left Tab on the old build's key bar"; fi
	shot old-arranged
	back_home || fail "could not get back to the old home screen from Settings"
}

check_keyboard() {
	echo "== new: Autocorrect still On, the C-c key still Hold, Tab still off the key bar"
	open_keyboard_settings new
	echo "new: Autocorrect $(row_detail Autocorrect), C-c key $(row_detail 'C-c key')"
	shot new-keyboard-settings
	[ "$(row_detail Autocorrect)" = On ] || fail "Autocorrect is $(row_detail Autocorrect) after the upgrade: the On the old build stored was lost (Off is the new default)"
	[ "$(row_detail 'C-c key')" = 'Hold unless busy' ] || fail "the C-c key is '$(row_detail 'C-c key')' after the upgrade: the old build's Hold was lost"
	tap_row 'Arrange keys' || fail "no Arrange keys row in the new build's Settings › Keyboard"
	wait_for 'content-desc="Remove Esc"' 15 || fail "the new build's Arrange keys did not open (no Remove Esc)"
	shot new-arranged
	if scroll_to 'Remove Tab'; then fail "Tab is back on the key bar after the upgrade: the old build's arrangement was lost"; fi
	back_home || fail "could not get back to the new home screen from Settings"

	echo "== new: the key bar is on screen in UpgradeProbe's terminal, the screen keyboard down"
	# Connected to the runner's Rex, the host lists its sessions, each with its tabs ("bash ~");
	# a tab's row opens its terminal.
	if ! wait_for "$REX_SESSION" 20; then
		tap_text_with UpgradeProbe || fail "no UpgradeProbe row on the new home screen"
		wait_for "$REX_SESSION" 60 || fail "UpgradeProbe does not list the Rex session $REX_SESSION: the new build did not reach the runner's Rex"
	fi
	local tab
	tab=$(nodes | awk -v s="$REX_SESSION" '
		index($0, " text=\"") && index($0, s) { seen = 1; next }
		seen && / text="[^"]/ && !/ text="[0-9]+ tabs?"/ { print; exit }' | centre_of)
	[ -n "$tab" ] || fail "no tab row under the Rex session $REX_SESSION"
	# shellcheck disable=SC2086
	tap_xy $tab
	wait_for 'content-desc="Back"' 30 || fail "UpgradeProbe's terminal did not open"
	sleep 3
	hide_ime
	sleep 2
	ime_shown && fail "the screen keyboard is still up; the key bar cannot be judged with it down"
	dump || fail "no screen to read in UpgradeProbe's terminal"
	shot new-terminal-keyboard-down
	[ -n "$(find_label Esc)" ] || fail "the key bar is not on screen in the terminal with the screen keyboard down (no Esc key): the old build's default key bar did not become the new build's always-shown bar"
	if tab_on_bar; then fail "Tab is on the terminal's key bar again after the upgrade"; fi
	echo "new: Autocorrect On, C-c key Hold, Tab off the bar, the key bar on screen with the keyboard down"
}

# --- SSH ------------------------------------------------------------------------------------------

accepted() { # how many times sshd let the probe key in
	grep -c "Accepted publickey for probe .*$KEY_FP" "$SSHD_DIR/sshd.log" || true
}

# wait_ssh <count before> <seconds> <old|new>: true once sshd logs a new key sign-in. A host-key
# prompt on the way is answered in the old build (that is the pin being made) and, in the new
# build, is a failure when the old build had pinned the key.
wait_ssh() {
	local before=$1 end=$(($(date +%s) + $2)) phase=$3
	while [ "$(date +%s)" -lt "$end" ]; do
		[ "$(accepted)" -gt "$before" ] && return 0
		if dump && [ -n "$(find_label 'Trust and connect')" ]; then
			if [ "$phase" = new ] && [ "$OLD_PINNED" = 1 ]; then
				fail "the new build asked to trust KeyProbe's host key again: the host key the old build pinned was lost"
			fi
			shot "$phase-ssh-trust"
			tap 'Trust and connect'
			if [ "$phase" = old ]; then OLD_PINNED=1; fi
			sleep 3
			continue
		fi
		sleep 3
	done
	return 1
}

type_key_once() { # types the private key into the focused multi-line field, a line at a time
	local line lead rest first=1
	while IFS= read -r line; do
		if [ "$first" = 0 ]; then ash input keyevent 66; fi # KEYCODE_ENTER: the newline
		first=0
		# `input text -----BEGIN...` would read the dashes as an option: they go as KEYCODE_MINUS.
		lead=${line%%[!-]*}
		rest=${line#"$lead"}
		if [ -n "$lead" ]; then
			# shellcheck disable=SC2046
			ash input keyevent $(printf '69 %.0s' $(seq ${#lead}))
		fi
		if [ -n "$rest" ]; then type_text "$rest"; fi
	done <"$SSHD_DIR/probe_key"
}

key_field_length() { # characters in the masked key field: its accessibility text has one bullet each
	dump || { echo 0; return; }
	tr '>' '\n' <"$UI" | grep 'password="true"' | sed -n 's/.* text="\([^"]*\)".*/\1/p' | head -1 | tr -d '\n' | LC_ALL=C.UTF-8 wc -m
}

type_key() { # types the private key into the key field until it arrives whole (3 tries)
	local want got attempt
	want=$(($(wc -c <"$SSHD_DIR/probe_key") - 1))
	for attempt in 1 2 3; do
		type_key_once
		# A key that lost characters on the way in is caught here, not as a sign-in that fails
		# later. Run 50569879341 lost 29 of 398 while the launcher kept raising "isn't responding".
		got=$(key_field_length)
		echo "old: the key field holds $got characters, the key has $want (try $attempt)"
		if [ "$got" -eq 0 ] || [ "$got" -eq "$want" ]; then return 0; fi
		# Emptied (focus back on the field, Ctrl+A, Delete) and typed again.
		tap 'Private key (OpenSSH or PEM)' || true
		sleep 1
		ash input keycombination 113 29
		ash input keyevent 67
		local left
		left=$(key_field_length)
		if [ "$left" -gt 0 ]; then # no select-all here: to the end (Ctrl+End), then a Delete each
			ash input keycombination 113 123
			# shellcheck disable=SC2046
			ash input keyevent $(printf '67 %.0s' $(seq $((left + 8))))
			left=$(key_field_length)
		fi
		echo "old: the key field holds $left characters after emptying it"
	done
	fail "the private key did not arrive whole in the key field ($got of $want characters, 3 tries)"
}

# --- Netbird --------------------------------------------------------------------------------------

nb_peers() { curl -fsS --noproxy '*' -H "Authorization: Token $NB_PAT" "$NB_URL/api/peers"; }
nb_dump() { # the peers as the log may show them: no keys in there, only names, ids and states
	nb_peers | jq -c '[.[] | {id, name, hostname, dns_label, ip, connected, last_seen}]' || true
}

# ================================================================================================
if [ -n "$REX_SESSION" ]; then
	# The key bar's default is checked as on a phone: a keyboard on the desk takes the bar away by
	# design (Hide with a desk keyboard). phone-keyboard.sh made the AVD one; the configuration
	# reads keyboard/keysHidden/hardKeysHidden, "-keyb/v/h" for none, "qwerty/v/v" for one.
	echo "== the emulator is a phone: no keyboard on the desk"
	desk=$(ash dumpsys activity | grep -m1 -oE '(qwerty|12key|-keyb|\?keyb)/[vh?]/[vh?]')
	echo "configuration keyboard: $desk"
	case $desk in
	qwerty/?/v | 12key/?/v)
		ash dumpsys input | grep -B1 ALPHAKEY
		fail "the emulator reports a keyboard on the desk ($desk): the key bar's phone default cannot be seen"
		;;
	esac
fi
adb uninstall $PKG >/dev/null 2>&1
echo "== install old"
adb install "$OLD" || fail "the old APK did not install"
version
# Pixel Launcher is not under test. Stop its first-boot work before it can steal text-field
# focus with an ANR; ui.sh still handles a launcher that Android starts again.
ash am force-stop com.google.android.apps.nexuslauncher
ash am start -W -n $PKG/.MainActivity
sleep 10
clear_popups
shot old-start

echo "== old: a host from a rexpocket://add link"
open_link 10.0.2.2:7297 UpgradeProbe
sleep 5
tap Save || fail "no Save button on the add-host dialog"
sleep 3
clear_popups
has UpgradeProbe || fail "the old build did not show the saved host"
shot old-host
if [ -n "$REX_SESSION" ]; then seed_keyboard; fi

# The Netbird identity before the SSH host: the SSH connection ends in a failure (no Rex there),
# and the tailnet steps start from the home screen. The SSH host's link brings the home back anyway.
if [ -n "$NB_URL" ]; then
	echo "== old: a Netbird identity"
	# The node resolves the management server through the emulator's DNS (-dns-server: dnsmasq).
	out=$(ash ping -c 1 -W 3 netbird.e2e 2>&1)
	case $out in
	*172.29.83.10*) ;;
	*nknown\ host*) fail "the emulator does not resolve netbird.e2e: $out" ;;
	*) echo "::warning::could not check the emulator's DNS for netbird.e2e: $out" ;;
	esac
	hide_ime
	# pocket.212 (queue 9cc932a7) has the tailnet under Settings › General: its first row, named for
	# the backend ("Netbird"), says "Not joined" until it is (SettingsSheet.kt SettingsPage.General).
	tap Settings || fail "no Settings button on the old home screen"
	sleep 2
	tap_row General || fail "no General row in the old build's Settings"
	sleep 1
	tap_text_with 'Not joined' || fail "no tailnet row saying Not joined in the old build's Settings › General"
	wait_for 'content-desc="Node name for this phone"' 15 || fail "the old build's Tailnet dialog did not open"
	# A choice only when the build has more than one backend.
	if dump && [ -n "$(find_label Netbird)" ]; then tap Netbird; sleep 1; fi
	fill 'Node name for this phone' "$NB_HOST" || fail "no Node name field in the old Tailnet dialog"
	fill 'Management server' "$NB_URL" || fail "no Management server field: Netbird is not the chosen backend"
	fill 'Setup key (first join only)' "$NB_SETUP_KEY" || fail "no Setup key field in the old Tailnet dialog"
	hide_ime
	shot old-netbird-filled
	# 9cc932a7's dialog confirms with "Sign in" (TailscaleDialog.kt: tailscale_join) for a node not joined yet.
	{ scroll_to 'Sign in' && tap 'Sign in'; } || fail "no Sign in button in the old Tailnet dialog"
	sleep 5
	clear_popups
	back_home || fail "could not get back to the old home screen after joining the tailnet"
	# The node joined: one peer on this throwaway server, connected. Its id is the registration.
	end=$(($(date +%s) + 240))
	NB_ID=""
	while [ "$(date +%s)" -lt "$end" ]; do
		peers=$(nb_peers 2>/dev/null) || { sleep 3; continue; }
		if [ "$(jq length <<<"$peers")" = 1 ] && [ "$(jq -r '.[0].connected' <<<"$peers")" = true ]; then
			NB_ID=$(jq -r '.[0].id' <<<"$peers")
			NB_IP=$(jq -r '.[0].ip' <<<"$peers")
			break
		fi
		sleep 3
	done
	shot old-netbird-joined
	[ -n "$NB_ID" ] || { nb_dump; fail "the old build's Netbird node did not join and connect"; }
	echo "old: Netbird peer $NB_ID ($NB_IP) connected"
	nb_dump
fi

echo "== old: an SSH host that signs in with a private key"
# 9cc932a7 HostLink.parse takes an ssh:// address with its account; the dialog fills Username from it.
open_link "$SSH_ADDR" KeyProbe
wait_for 'content-desc="Address"' 20 || fail "the ssh:// rexpocket://add link did not open Add host"
has 'text="probe"' || fail "Add host did not take the account from ssh://probe@... (no Username probe)"
tap 'Private key' || fail "no Private key choice in Add host: the address was not read as ssh://"
sleep 1
scroll_to 'Private key (OpenSSH or PEM)' || fail "no Private key (OpenSSH or PEM) field after choosing Private key"
tap 'Private key (OpenSSH or PEM)'
sleep 1
type_key
hide_ime
shot old-ssh-filled
scroll_to Save && tap Save || fail "no Save button on Add host for the SSH host"
sleep 3
if has 'content-desc="Private key (OpenSSH or PEM)"'; then
	fail "Save did not close Add host for the SSH host (the key did not reach the field?)"
fi
has KeyProbe || fail "the old build did not show the saved SSH host"
shot old-ssh-saved
ssh_before=$(accepted)
# The first connection shows the machine's key (Trust KeyProbe? / Trust and connect); trusting pins it
# and connects again, which reaches sign-in: sshd then logs the key accepted. Rex is not on that
# machine, so the connection itself fails afterwards - expected, only the sign-in counts.
# pocket.212 (queue 9cc932a7) connects a host saved while another is online by itself; otherwise a
# tap on its row connects it (HomeScreen.kt HostHeader: onConnect for a host not connected), then
# the row's Connect / Retry now / Retry after a failure, as the new build's steps below do.
if ! wait_ssh "$ssh_before" 15 old; then
	tap_text_with KeyProbe || fail "no KeyProbe row on the old home screen"
	if ! wait_ssh "$ssh_before" 60 old; then
		shot old-ssh-retry
		tap_after KeyProbe Connect || tap_after KeyProbe 'Retry now' || tap_after KeyProbe Retry || true
		wait_ssh "$ssh_before" 90 old || fail "the old build's saved key never signed in to the test sshd (no Accepted publickey)"
	fi
fi
[ "$OLD_PINNED" = 1 ] || echo "note: the old build connected without a host-key prompt; nothing pinned to check"
echo "old: key accepted, host key pinned=$OLD_PINNED"
shot old-ssh-connected

before=$(first_install)
ash am force-stop $PKG
ssh_before=$(accepted)
if [ -n "$NB_URL" ]; then
	# The old node going offline, so that "connected" later can only be the new build's node.
	end=$(($(date +%s) + 120))
	nb_off=0
	while [ "$(date +%s)" -lt "$end" ]; do
		[ "$(nb_peers 2>/dev/null | jq -r --arg id "$NB_ID" '.[] | select(.id == $id) | .connected')" = false ] && { nb_off=1; break; }
		sleep 3
	done
	[ "$nb_off" = 1 ] || fail "the old build's Netbird peer stayed connected after the app was stopped; a reconnect could not be told apart"
fi
adb logcat -c

echo "== install new over it"
adb install -r "$NEW" || fail "the new APK did not install over the old one (signer or versionCode)"
version
[ "$(first_install)" = "$before" ] || fail "the app was reinstalled, not updated"
# Everything the new build shows from here on, to check afterwards for a setup-key prompt.
DUMPLOG=$WORK/new-dumps.xml
: >"$DUMPLOG"
ash am start -W -n $PKG/.MainActivity
sleep 20
shot new-first
# A fresh install that gained a host gets the guided tour at its next start, as the old build does.
clear_popups
shot new
[ -n "$(ash pidof $PKG | tr -d '\r')" ] || fail "the new build is not running"
has UpgradeProbe || fail "the host saved before the upgrade is gone"
has KeyProbe || fail "the SSH host saved before the upgrade is gone"

echo "== new: the saved private key signs in"
# A new "Accepted publickey" for the probe key, after the old build was stopped, can only come from
# the new build: the private key the old build sealed (Keystore) still opens and signs. With the
# host key pinned by the old build, a Trust prompt on the way fails the test (wait_ssh): the pin
# was lost. The new build may connect by itself at start; otherwise a tap on the host's row
# connects it (HomeScreen.kt HostHeader: onConnect for a host not connected), then the row's
# Connect / Retry now / Retry, whichever it has.
if ! wait_ssh "$ssh_before" 20 new; then
	tap_text_with KeyProbe || fail "no KeyProbe row on the new home screen"
	if ! wait_ssh "$ssh_before" 60 new; then
		shot new-ssh-retry
		tap_after KeyProbe Connect || tap_after KeyProbe 'Retry now' || tap_after KeyProbe Retry || true
		wait_ssh "$ssh_before" 90 new || fail "the new build did not sign in with the private key saved by the old build (no new Accepted publickey)"
	fi
fi
echo "new: key accepted again"
shot new-ssh

if [ -n "$NB_URL" ]; then
	echo "== new: the same Netbird node comes back"
	# The new build reads the old settings (backend, node name, management URL - no setup key is
	# ever stored) and finds the registration where the old one left it (files/netbird, the first
	# account's directory); with the default run policy (up while the app is open) it starts the
	# node by itself. Should it wait instead, the tailnet line's Connect starts it (TailnetUi.kt).
	#  - same peer id, connected again: the node logged in with the old registration (its WireGuard
	#    key), after the old node had gone offline;
	#  - one peer on the server (the only one there, so also the only one named upgrade-probe): no
	#    new registration was made;
	#  - same tunnel IP: the management server sees the same node;
	#  - no setup-key field or note on any screen the new build showed (below): it never asked.
	end=$(($(date +%s) + 240))
	tapped=0
	t0=$(date +%s)
	nb_ok=0
	while [ "$(date +%s)" -lt "$end" ]; do
		if peers=$(nb_peers 2>/dev/null); then
			n=$(jq length <<<"$peers")
			[ "$n" -le 1 ] || { nb_dump; fail "the new build registered a new Netbird peer ($n peers): the old node's identity was lost"; }
			[ "$n" = 1 ] || fail "the old build's Netbird peer is gone from the management server"
			[ "$(jq -r '.[0].id' <<<"$peers")" = "$NB_ID" ] || { nb_dump; fail "the Netbird peer changed id: the old node's identity was lost"; }
			if [ "$(jq -r '.[0].connected' <<<"$peers")" = true ]; then nb_ok=1; break; fi
		fi
		if [ "$tapped" = 0 ] && [ $(($(date +%s) - t0)) -gt 90 ]; then
			tapped=1
			shot new-netbird-waiting
			clear_popups
			tap_after 'Netbird · ' Connect && echo "new: tapped the tailnet line's Connect"
		fi
		sleep 3
	done
	shot new-netbird
	nb_dump
	[ "$nb_ok" = 1 ] || fail "the new build's Netbird node did not connect with the old identity (peer $NB_ID stays offline)"
	[ "$(nb_peers | jq -r '.[0].ip')" = "$NB_IP" ] || fail "the Netbird peer's IP changed"
	sleep 5
	[ "$(nb_peers | jq length)" = 1 ] || { nb_dump; fail "a second Netbird peer appeared after the reconnect: the old node's identity was lost"; }
	dump || true
	if grep -qF -e 'Setup key (first join only)' -e 'joins with a setup key' "$DUMPLOG"; then
		fail "the new build asked for a Netbird setup key: the old node's registration was not found"
	fi
	echo "new: Netbird peer $NB_ID connected again, no new peer, no setup key asked"
fi

if [ -n "$REX_SESSION" ]; then
	back_home || fail "could not get back to the new home screen"
	check_keyboard
fi

if adb logcat -d -b crash | grep -q "$PKG"; then
	adb logcat -d -b crash | grep -A20 "$PKG" | head -40
	fail "the new build crashed"
fi
echo "PASS: updated in place; the host, the SSH key${NB_URL:+ and the Netbird identity}${REX_SESSION:+, the keyboard settings and the key bar} are there and work; no crash"
