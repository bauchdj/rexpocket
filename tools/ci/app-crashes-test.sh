#!/usr/bin/env bash
# Runs on Actions: app-crashes.sh counts the app's own crashes, Java or native, and no other app's.
set -euo pipefail
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
check="bash $(dirname "$0")/app-crashes.sh"
PKG=me.leaver.rexpocket

start='12-22 20:47:47.250   547   579 I ActivityManager: Start proc 3038:me.leaver.rexpocket/u0a192 for next-top-activity {me.leaver.rexpocket/me.leaver.rexpocket.MainActivity}'
other='12-22 20:47:50.295  1940  2475 F libc    : Fatal signal 4 (SIGILL), code 2 (ILL_ILLOPN), fault addr 0x789fab7a3573 in tid 2475 (BG Thread #2), pid 1940 (earchbox:search)'
native='12-22 20:47:51.100  3038  3061 F libc    : Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0 in tid 3061 (DefaultDispatch), pid 3038 (eaver.rexpocket)'
java='12-22 20:47:51.100  3038  3038 E AndroidRuntime: FATAL EXCEPTION: main'
after='12-22 20:47:51.101  3038  3038 E AndroidRuntime: Process: me.leaver.rexpocket, PID: 3038'
alive='12-22 20:47:51.200  3038  3038 I RexPocketConn: phase Idle'
# What crash_dump writes for a native crash, under its own pid: the other app's, then RexPocket's.
otherdump1='12-22 20:47:50.400  4000  4000 F DEBUG   : pid: 1940, tid: 2475, name: BG Thread #2  >>> com.google.android.googlequicksearchbox:search <<<'
otherdump2='12-22 20:47:50.401  4000  4000 F DEBUG   :       #00 pc 00000000001a2b3c  /data/app/com.google.android.googlequicksearchbox/lib/x86_64/libgsa.so'
dump1='12-22 20:47:51.301  4100  4100 F DEBUG   : pid: 3038, tid: 3061, name: DefaultDispatch  >>> me.leaver.rexpocket <<<'
dump2='12-22 20:47:51.302  4100  4100 F DEBUG   :       #00 pc 000000000004b2c0  /data/app/me.leaver.rexpocket/lib/x86_64/libghostty.so'

log() { printf '%s\n' "$@" > "$WORK/logcat.txt"; }

# Another app's crash, and its tombstone, beside a RexPocket that stays up (run 51162420429's launch).
log "$start" "$other" "$otherdump1" "$otherdump2" "$alive"
$check "$WORK/logcat.txt" $PKG 3038 > "$WORK/out" || { echo "another app's crash was counted as RexPocket's:"; cat "$WORK/out"; exit 1; }

# RexPocket's own native crash, found by the process ActivityManager started, with its tombstone.
log "$start" "$other" "$otherdump1" "$otherdump2" "$native" "$dump1" "$dump2"
if $check "$WORK/logcat.txt" $PKG > "$WORK/out"; then echo "RexPocket's native crash was missed"; exit 1; fi
grep -q 'SIGSEGV' "$WORK/out" || { echo 'the native crash was not shown'; exit 1; }
grep -q 'libghostty' "$WORK/out" || { echo "the native crash's backtrace was not shown"; exit 1; }
if grep -q 'SIGILL\|libgsa' "$WORK/out"; then echo "another app's crash was shown as RexPocket's"; exit 1; fi

# RexPocket's own Java crash, with the line that follows it.
log "$start" "$java" "$after"
if $check "$WORK/logcat.txt" $PKG > "$WORK/out"; then echo "RexPocket's Java crash was missed"; exit 1; fi
grep -q 'PID: 3038' "$WORK/out" || { echo "the crash's process lines were not shown"; exit 1; }

# A process named only by the pid given, with no start in the log.
log "$other" "$java"
if $check "$WORK/logcat.txt" $PKG 3038 > "$WORK/out"; then echo 'the crash of the pid given was missed'; exit 1; fi

# Crashes that name RexPocket's process themselves, with no start in the log and no pid given.
log "$other" "$native"
if $check "$WORK/logcat.txt" $PKG > "$WORK/out"; then echo 'a native crash that names RexPocket was missed'; exit 1; fi
log "$other" "$java" "$after"
if $check "$WORK/logcat.txt" $PKG > "$WORK/out"; then echo 'a Java crash that names RexPocket was missed'; exit 1; fi
log "$other" "$dump1" "$dump2"
if $check "$WORK/logcat.txt" $PKG > "$WORK/out"; then echo "a tombstone of RexPocket's process was missed"; exit 1; fi

# Another package whose name starts with the app's is not the app.
log '12-22 20:47:47.250   547   579 I ActivityManager: Start proc 1940:me.leaver.rexpocket.test/u0a193 for instrumentation' "$other"
$check "$WORK/logcat.txt" $PKG > "$WORK/out" || { echo "the test package's crash was counted as the app's"; exit 1; }

echo 'app-crashes: ok'
