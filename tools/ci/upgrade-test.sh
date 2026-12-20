#!/usr/bin/env bash
# In-place upgrade on a running emulator. The released APK is installed and given, through its own
# screens:
#   - a host (UpgradeProbe), from a rexpocket://add link;
#   - an SSH host (KeyProbe, ssh://probe@10.0.2.2:2222) that signs in with a private key, connected
#     once so its host key is trusted and pinned, and the key seen accepted by the runner's sshd;
#   - with NB_URL set (upgrade-test.yml's netbird-x86_64 job): a Netbird identity - the node joined
#     with a setup key and seen connected on the management server.
# Then the new APK is installed over it (adb install -r keeps the data) and must still have all of
# it, working: the hosts are listed, the saved key signs in again without a new trust prompt, the
# same Netbird peer comes back without a setup key, and nothing crashed. Fails on the first loss,
# with a `FAIL: ...` line and a screenshot.
#
# Usage: upgrade-test.sh <old.apk> <new.apk> <shots-dir>
# Env:   SSHD_DIR (from upgrade/sshd-up.sh); NB_URL, NB_PAT, NB_SETUP_KEY (from upgrade/netbird-up.sh).
#
# The APKs are release builds - not debuggable, no run-as - so everything is done and read through
# the UI (uiautomator), adb, and the servers on the runner (sshd's log, Netbird's management API).
set -u
OLD=$1 NEW=$2 SHOTS=$3
PKG=me.leaver.rexpocket
SSHD_DIR=${SSHD_DIR:?SSHD_DIR: run tools/ci/upgrade/sshd-up.sh first}
NB_URL=${NB_URL:-}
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

# What the app's own screens may put in the way: the guided tour, Android's permission prompts.
clear_popups() {
	local i
	for i in 1 2 3; do
		dump || return 0
		if [ -n "$(find_label 'Skip tour')" ]; then
			tap 'Skip tour'
		elif grep -q 'package="com\.\(google\.\)\?android\.permissioncontroller"' "$UI" && [ -n "$(find_label Allow)" ]; then
			tap Allow
		else
			return 0
		fi
		sleep 2
	done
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
	tap 'Home actions' || fail "no Home actions button on the old home screen"
	sleep 2
	tap Tailnet || fail "no Tailnet item in the old build's Home actions"
	wait_for 'content-desc="Node name for this phone"' 15 || fail "the old build's Tailnet dialog did not open"
	# A choice only when the build has more than one backend.
	if dump && [ -n "$(find_label Netbird)" ]; then tap Netbird; sleep 1; fi
	fill 'Node name for this phone' "$NB_HOST" || fail "no Node name field in the old Tailnet dialog"
	fill 'Management server' "$NB_URL" || fail "no Management server field: Netbird is not the chosen backend"
	fill 'Setup key (first join only)' "$NB_SETUP_KEY" || fail "no Setup key field in the old Tailnet dialog"
	hide_ime
	shot old-netbird-filled
	{ scroll_to 'Join tailnet' && tap 'Join tailnet'; } || fail "no Join tailnet button in the old Tailnet dialog"
	sleep 5
	clear_popups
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
# fd1db16 HostLink.parse takes an ssh:// address with its account; the dialog fills Username from it.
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
# The old home's host row has Connect in its action slot (fd1db16 HomeList.kt:912).
tap_after KeyProbe Connect || fail "no Connect for KeyProbe on the old home screen"
# The first connection shows the machine's key (Trust KeyProbe? / Trust and connect); trusting pins it
# and connects again, which reaches sign-in: sshd then logs the key accepted. Rex is not on that
# machine, so the connection itself fails afterwards - expected, only the sign-in counts.
wait_ssh "$ssh_before" 150 old || fail "the old build's saved key never signed in to the test sshd (no Accepted publickey)"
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

if adb logcat -d -b crash | grep -q "$PKG"; then
	adb logcat -d -b crash | grep -A20 "$PKG" | head -40
	fail "the new build crashed"
fi
echo "PASS: updated in place; the host, the SSH key${NB_URL:+ and the Netbird identity} are there and work; no crash"
