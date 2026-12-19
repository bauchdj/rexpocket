#!/bin/sh
# Builds app/libs/tailnet.aar, which is not tracked: Gradle runs this script before every build
# (see buildTailnet in app/build.gradle.kts). The official tailscale.com tsnet library, wrapped by tailnet/ for the
# app, arm64-v8a only.
#
# The app runs its own Tailscale node through it, so it can reach tailnet names such as
# host.tailnet-xxxx.ts.net without the Tailscale app and without taking the phone's VPN slot.
# The versions are pinned by tailnet/go.mod and tailnet/go.sum, so the same checkout builds the
# same library.
#
# With REXPOCKET_NETBIRD=1 the library also holds the app's Netbird node (Netbird's embedded client,
# the tailnet/netbird package) and goes to app/libs/tailnet-netbird.aar instead, so the default
# library stays as it is. The Netbird client adds about 30 MB to the APK; the Gradle property
# -Prexpocket.netbird=true builds and links it.
#
# With REXPOCKET_NETBIRD=addon it builds Netbird's node alone, without Tailscale, into
# netbirdaddon/libs/tailnet-netbird-addon.aar, for the Netbird add-on (:netbirdaddon), a separate
# app that runs the node for the default build.
#
# Requires: Go (go.mod's toolchain is fetched when GOTOOLCHAIN allows it), JDK 17, an Android NDK
# and the Android SDK. gomobile is installed into GOBIN by this script. ANDROID_NDK_HOME defaults
# to the newest NDK in the SDK.
#
#   ANDROID_HOME=/path/to/sdk JAVA_HOME=/path/to/jdk17 tools/build-tailnet.sh
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)

: "${ANDROID_HOME:?set ANDROID_HOME}"
if [ -z "${ANDROID_NDK_HOME:-}" ]; then
    ANDROID_NDK_HOME=$(ls -d "$ANDROID_HOME"/ndk/*/ 2>/dev/null | sort -V | tail -n 1)
    : "${ANDROID_NDK_HOME:?no NDK in \$ANDROID_HOME/ndk; install one or set ANDROID_NDK_HOME}"
    export ANDROID_NDK_HOME
fi
: "${JAVA_HOME:?set JAVA_HOME to a JDK 17}"

cd "$ROOT/tailnet"
export GOTOOLCHAIN="${GOTOOLCHAIN:-auto}"
export GOBIN="${GOBIN:-$(go env GOPATH)/bin}"
# The gomobile that matches golang.org/x/mobile in go.mod, so bind and its runtime agree.
MOBILE=$(go list -m -f '{{.Version}}' golang.org/x/mobile)
go install "golang.org/x/mobile/cmd/gomobile@$MOBILE"
go install "golang.org/x/mobile/cmd/gobind@$MOBILE"

PATH="$JAVA_HOME/bin:$GOBIN:$PATH"

# The app is a client that dials through the node and nothing else: the features a server, a CLI
# or a desktop would use are left out. Leaving out logtail also means the node never uploads its
# log to Tailscale.
TAGS="ts_omit_logtail,ts_omit_ssh,ts_omit_taildrop,ts_omit_drive,ts_omit_webclient,ts_omit_doctor"
TAGS="$TAGS,ts_omit_capture,ts_omit_kube,ts_omit_aws,ts_omit_synology,ts_omit_bird,ts_omit_tap"
TAGS="$TAGS,ts_omit_tpm,ts_omit_appconnectors,ts_omit_clientupdate,ts_omit_relayserver"
TAGS="$TAGS,ts_omit_portlist,ts_omit_wakeonlan,ts_omit_advertiseexitnode,ts_omit_advertiseroutes"
TAGS="$TAGS,ts_omit_flashappliance,ts_omit_systray,ts_omit_dbus,ts_omit_networkmanager"
TAGS="$TAGS,ts_omit_resolved,ts_omit_iptables,ts_omit_sdnotify,ts_omit_syslog,ts_omit_completion"
TAGS="$TAGS,ts_omit_qrcodes,ts_omit_cli"

OUT="$ROOT/app/libs/tailnet.aar"
PACKAGES="."
LDFLAGS="-s -w -buildid="
case "${REXPOCKET_NETBIRD:-0}" in
    1)
        TAGS="$TAGS,netbird"
        OUT="$ROOT/app/libs/tailnet-netbird.aar"
        PACKAGES=". ./netbird"
        # Netbird reaches net's own interface list through go:linkname (github.com/wlynxg/anet), which
        # Go 1.23 and later refuse to link unless the check is off.
        LDFLAGS="$LDFLAGS -checklinkname=0"
        ;;
    addon)
        TAGS="$TAGS,netbird"
        OUT="$ROOT/netbirdaddon/libs/tailnet-netbird-addon.aar"
        PACKAGES="./netbird"
        LDFLAGS="$LDFLAGS -checklinkname=0"
        ;;
esac

mkdir -p "$(dirname "$OUT")"
# One ABI: a phone that runs this app is arm64. Android 15 devices can use 16 KB pages, and a
# library whose LOAD segments are aligned to 4 KB does not load there, so the linker is told to
# align to 16 KB; tools/check-16kb.sh checks it.
gomobile bind \
    -o "$OUT" \
    -target android/arm64 \
    -androidapi 28 \
    -javapkg me.leaver.rexpocket.go \
    -trimpath \
    -ldflags "$LDFLAGS -extldflags=-Wl,-z,max-page-size=16384" \
    -tags "$TAGS" \
    $PACKAGES

rm -f "${OUT%.aar}-sources.jar"
"$ROOT/tools/check-16kb.sh" "$OUT"
echo "wrote $OUT"
