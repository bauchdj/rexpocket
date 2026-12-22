#!/usr/bin/env bash
# The crashes of one app in a logcat (threadtime format): a Java crash (FATAL EXCEPTION) or a
# native one (Fatal signal, and the tombstone crash_dump writes for it) of a process the app ran as.
# Prints each, with the lines of its process that follow, and exits 1 when there is one. The app's
# processes are the ones ActivityManager started for it ("Start proc <pid>:<package>/" or
# "<package>:<name>/"), the ones a crash names ("Process: <package>, PID: <pid>", or "pid <pid>
# (<last 15 characters of the package>)" on a Fatal signal) and any pids given. Another app's crash
# on the same emulator is not the app's: device-test run 51162420429 failed RexPocket's optimized
# launch on com.google.android.googlequicksearchbox's SIGILL.
# Usage: app-crashes.sh <logcat file> <package> [pid ...]
set -euo pipefail
log=$1
pkg=$2
shift 2
name=$(printf '%s' "$pkg" | sed 's/\./\\./g')
short=$(printf '%s' "$pkg" | tail -c 15 | sed 's/\./\\./g')
pids=$({
	sed -n "s#.* Start proc \([0-9][0-9]*\):$name[/:].*#\1#p" "$log"
	sed -n "s#.* Process: $name, PID: \([0-9][0-9]*\).*#\1#p" "$log"
	sed -n "s#.*Fatal signal .* pid \([0-9][0-9]*\) ($short).*#\1#p" "$log"
	printf '%s\n' "$@"
} | sort -u | tr '\n' ' ')
crashes=$(awk -v pids=" $pids " -v pkg="$pkg" '
	{ mine = index(pids, " " $3 " ") > 0 }
	# crash_dump writes a native crash out under its own pid; its tombstone names the process.
	($6 == "DEBUG" || $6 == "DEBUG:") && (index($0, ">>> " pkg " <<<") || index($0, ">>> " pkg ":")) { dumper[$3] = 1; crashed[$3] = 1 }
	dumper[$3] { mine = 1 }
	mine && /FATAL EXCEPTION|Fatal signal/ { crashed[$3] = 1 }
	mine && crashed[$3] && shown < 160 { print; shown++ }
' "$log")
[ -z "$crashes" ] && exit 0
printf '%s\n' "$crashes"
exit 1
