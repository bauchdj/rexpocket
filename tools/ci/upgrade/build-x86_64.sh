#!/usr/bin/env bash
# Builds rexpocket-netbird.apk (Netbird embedded, the `optimized` build type, as the release makes
# it) for x86_64 from the source tree <src>, signed with this machine's debug key, for the upgrade
# test's Netbird identity check. The released APKs carry arm64 code only, and the x86_64 emulator's
# ARM translation stops the Go Netbird node with SIGILL (`mrs midr_el1`; see device-test.yml, and
# upgrade-test run 50567915713), so the identity check builds the old release and the new tree for
# x86_64 the way device-test does: the same build scripts with the target swapped, run on the runner
# only, and -Prexpocket.abi=x86_64. Both APKs are built in one job, so they share the debug key.
#
# Usage: build-x86_64.sh <src> <versionCode> <versionName> <out.apk>
set -euo pipefail

src=${1:?usage: build-x86_64.sh <src> <versionCode> <versionName> <out.apk>}
code=${2:?versionCode}
name=${3:?versionName}
out=${4:?out.apk}
mkdir -p "$(dirname "$out")"
out=$(cd "$(dirname "$out")" && pwd)/$(basename "$out")
cd "$src"

sed 's#-target android/arm64#-target android/amd64#' tools/build-tailnet.sh >tools/build-tailnet-x86_64.sh
grep -q 'android/amd64' tools/build-tailnet-x86_64.sh
REXPOCKET_NETBIRD=1 sh tools/build-tailnet-x86_64.sh

sed -e 's#aarch64-linux-android#x86_64-linux-android#g' -e 's#prefix-arm64#prefix-x86_64#' \
	-e 's#jniLibs/arm64-v8a/#jniLibs/x86_64/#' tools/build-ghostty.py >tools/build-ghostty-x86_64.py
grep -q 'x86_64-linux-android' tools/build-ghostty-x86_64.py
python3 tools/build-ghostty-x86_64.py

# The Gradle tasks that build the arm64 libraries are skipped; v0.1.4-preview.172 has no buildTailnet.
skip=(-x :app:buildGhostty)
if grep -q 'val buildTailnet by tasks' app/build.gradle.kts; then skip+=(-x :app:buildTailnet); fi
./gradlew --no-daemon "${skip[@]}" \
	-Prexpocket.netbird=true -Prexpocket.abi=x86_64 \
	-Prexpocket.versionCode="$code" -Prexpocket.versionName="$name" :app:assembleOptimized
cp app/build/outputs/apk/optimized/app-optimized.apk "$out"
unzip -l "$out" | grep 'lib/'
