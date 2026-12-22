#!/usr/bin/env bash
# The crashes of one app in a logcat (threadtime format): a Java crash (FATAL EXCEPTION) or a
# native one (Fatal signal) logged by a process the app ran as. Prints each, with the lines of its
# process that follow, and exits 1 when there is one. The app's processes are the ones ActivityManager
# started for it ("Start proc <pid>:<package>/" or "<package>:<name>/") and any pids given. Another
# app's crash on the same emulator is not the app's: device-test run 51162420429 failed RexPocket's
# optimized launch on com.google.android.googlequicksearchbox's SIGILL.
# Usage: app-crashes.sh <logcat file> <package> [pid ...]
set -euo pipefail
log=$1
pkg=$2
shift 2
name=$(printf '%s' "$pkg" | sed 's/\./\\./g')
pids=$({ sed -n "s#.* Start proc \([0-9][0-9]*\):$name[/:].*#\1#p" "$log"; printf '%s\n' "$@"; } | sort -u | tr '\n' ' ')
crashes=$(awk -v pids=" $pids " '
	!index(pids, " " $3 " ") { next }
	/FATAL EXCEPTION|Fatal signal/ { crashed[$3] = 1 }
	crashed[$3] && shown < 80 { print; shown++ }
' "$log")
[ -z "$crashes" ] && exit 0
printf '%s\n' "$crashes"
exit 1
