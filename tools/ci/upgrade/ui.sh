# Driving a release build on the emulator through its screen, for upgrade-test.sh (sourced). A
# release build is not debuggable: no run-as, no test hooks, so everything goes through adb input
# and the accessibility tree uiautomator dumps.
#
# Needs: PKG, SHOTS, WORK (a scratch directory). DUMPLOG, when set, collects every dump taken, so a
# phase can be checked afterwards for something that must never have been on screen.
#
# A "label" below is matched exactly against a node's text or content-desc: Compose puts a Text's
# words in text=, an icon button's and a Field's name (Common.kt sets the hint as contentDescription)
# in content-desc=.

UI="$WORK/ui.xml"
shot_n=0

# adb shell, never reading this script's stdin (a loop reading a file would lose its lines to it).
ash() { adb shell "$@" </dev/null; }

shot() { # a numbered screenshot in $SHOTS
	shot_n=$((shot_n + 1))
	adb exec-out screencap -p >"$SHOTS/$(printf %02d "$shot_n")-$1.png" </dev/null 2>/dev/null || true
}

fail() {
	echo "FAIL: $*"
	shot fail
	if dump; then cp "$UI" "$SHOTS/fail-ui.xml"; fi
	# What the app said last, and any crash: kept with the screenshots.
	adb logcat -d -b crash >"$SHOTS/fail-crash.txt" 2>&1
	adb logcat -d -t 3000 >"$SHOTS/fail-logcat.txt" 2>&1
	if [ -s "$SHOTS/fail-crash.txt" ]; then head -60 "$SHOTS/fail-crash.txt"; fi
	exit 1
}

dump() { # the screen's accessibility tree into $UI; false when uiautomator gave none
	local i c
	for i in 1 2 3 4 5; do
		if ash uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 &&
			ash cat /sdcard/ui.xml >"$UI" 2>/dev/null && grep -q '<hierarchy' "$UI"; then
			if [ -n "${DUMPLOG:-}" ]; then { cat "$UI"; echo; } >>"$DUMPLOG"; fi
			# Wait leaves a hung Pixel Launcher able to steal focus again. Only that unrelated
			# launcher may be closed; an app ANR stays a failure, never an app restart.
			if grep -qE "isn(&apos;|')t responding" "$UI"; then
				cp "$UI" "$SHOTS/system-dialog.xml"
				if grep -qE "text=\"Pixel Launcher isn(&apos;|')t responding\"" "$UI" &&
					c=$(find_label 'Close app') && [ -n "$c" ]; then
					echo "closing the unresponsive Pixel Launcher"
					# shellcheck disable=SC2086
					tap_xy $c
					sleep 2
					continue
				fi
				echo "unresolved ANR: refusing to interact with the obscured app"
				return 1
			fi
			return 0
		fi
		sleep 1
	done
	return 1
}

has() { # whether the screen has the literal string $1 anywhere in its tree (fresh dump)
	dump && grep -qF -- "$1" "$UI"
}

nodes() { tr '>' '\n' <"$UI"; }

centre_of() { # the centre "x y" of a node line's bounds on stdin
	sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p' |
		head -1 | awk '{ print int(($1 + $3) / 2), int(($2 + $4) / 2) }'
}

find_label() { # centre of the first node labelled exactly $1, in the last dump
	nodes | grep -F -m1 -e " text=\"$1\"" -e " content-desc=\"$1\"" | centre_of
}

tap_xy() { ash input tap "$1" "$2"; }

tap() { # taps the node labelled exactly $1 on the screen now; false when there is none
	local c
	dump || return 1
	c=$(find_label "$1")
	[ -n "$c" ] || return 1
	# shellcheck disable=SC2086
	tap_xy $c
}

tap_after() { # taps the first node labelled exactly $2 that comes after a node whose text has $1
	local c
	dump || return 1
	c=$(nodes | awk -v a="$1" -v b=" text=\"$2\"" 'index($0, "text=\"") && index($0, a) { seen = 1 } seen && index($0, b) { print; exit }' | centre_of)
	[ -n "$c" ] || return 1
	# shellcheck disable=SC2086
	tap_xy $c
}

tap_text_with() { # taps the first node whose text contains $1 (a host's name in a merged row)
	local c
	dump || return 1
	c=$(nodes | grep -F -m1 -e " text=\"$1\"" | centre_of)
	[ -n "$c" ] || c=$(nodes | grep -m1 " text=\"[^\"]*$1" | centre_of)
	[ -n "$c" ] || return 1
	# shellcheck disable=SC2086
	tap_xy $c
}

scroll_once() { # one swipe up inside the first scrollable node of the last dump; false when none
	local b
	b=$(nodes | grep -m1 'scrollable="true"' | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p')
	[ -n "$b" ] || return 1
	# shellcheck disable=SC2086
	set -- $b
	local x=$((($1 + $3) / 2)) from=$(($4 - ($4 - $2) / 5)) to=$(($2 + ($4 - $2) / 5))
	ash input swipe "$x" "$from" "$x" "$to" 400
	sleep 1
}

scroll_to() { # brings the node labelled $1 on screen, swiping up to 6 times; false when it never shows
	local i
	for i in 0 1 2 3 4 5 6; do
		dump || return 1
		[ -n "$(find_label "$1")" ] && return 0
		scroll_once || return 1
	done
	return 1
}

wait_for() { # waits up to $2 seconds for the literal string $1 in the tree; false on timeout
	local end=$(($(date +%s) + $2))
	while [ "$(date +%s)" -lt "$end" ]; do
		has "$1" && return 0
		sleep 2
	done
	return 1
}

ime_shown() { ash dumpsys input_method | grep -q 'mInputShown=true'; }

hide_ime() { # Back only while the keyboard is up: on a dialog without it, Back would close the dialog
	if ime_shown; then
		ash input keyevent 4
		sleep 1
	fi
}

type_text() { # types $1 into the focused field; no single quotes in $1, spaces become %s
	# In short pieces with a pause: on the translated emulator a long `input text` loses characters.
	local s=$1 piece
	while [ -n "$s" ]; do
		piece=${s:0:12}
		s=${s:12}
		ash "input text '$(printf %s "$piece" | sed 's/ /%s/g')'"
		sleep 0.2
	done
}

clear_field() { # empties the focused single-line field: to its end, then 64 Deletes
	ash input keyevent 123
	ash input keyevent $(printf '67 %.0s' $(seq 64))
}

fill() { # $1 field label, $2 text: taps the field, empties it and types $2
	scroll_to "$1" || return 1
	tap "$1" || return 1
	sleep 1
	clear_field
	type_text "$2"
	sleep 1
}

skip_tour() { # the guided tour a build may start with: Skip tour, when it is up
	if dump && [ -n "$(find_label 'Skip tour')" ]; then
		tap 'Skip tour'
		sleep 2
	fi
}

# A Settings row is one clickable node: Compose may merge its label and detail into one text,
# "Autocorrect, On", or keep the detail as the next text node after the label. Both are read.
find_row() { # centre of the row labelled $1, in the last dump
	nodes | grep -F -m1 -e " text=\"$1\"" -e " content-desc=\"$1\"" -e " text=\"$1, " | centre_of
}

tap_row() { # brings the row labelled $1 on screen (up to 6 swipes) and taps it; false when there is none
	local i c
	for i in 0 1 2 3 4 5 6; do
		dump || return 1
		c=$(find_row "$1")
		if [ -n "$c" ]; then
			# shellcheck disable=SC2086
			tap_xy $c
			return 0
		fi
		scroll_once || return 1
	done
	return 1
}

row_detail() { # what the row labelled $1 shows beside or under its label, in a fresh dump
	dump || return 1
	nodes | awk -v l="$1" '
		!match($0, / text="[^"]*"/) { next }
		{ t = substr($0, RSTART + 7, RLENGTH - 8) }
		index(t, l ", ") == 1 { print substr(t, length(l) + 3); exit }
		seen && t != "" { print t; exit }
		t == l { seen = 1 }'
}

open_link() { # $1 address, $2 name: a rexpocket://add link, which opens Add host filled in
	local addr
	addr=$(jq -rn --arg s "$1" '$s|@uri')
	ash am start -W -a android.intent.action.VIEW -d "'rexpocket://add?addr=$addr&name=$2'" "$PKG" >/dev/null
}
