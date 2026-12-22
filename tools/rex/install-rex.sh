#!/usr/bin/env bash
# Installs a Rex server on a Debian or Ubuntu amd64 machine (a GitHub runner), as root or with sudo.
#
#   install-rex.sh [stable|preview]
#
# stable (the default) is the Rex pinned in tools/rex/pin.env, from Superlogical's apt repository:
# the one the required checks hold the app to.
#   - the archive key is fetched and its primary key's fingerprint checked before apt trusts it;
#   - apt is pinned to Superlogical's origin, because Debian and Ubuntu have an unrelated package
#     that is also named rex;
#   - the pinned .deb is downloaded, checked against its SHA256, installed and held;
#   - `rex version` must print the pinned version and API revision.
#
# preview is the newest build on Rex's preview channel, from Superlogical's release manifest
# ($REX_RELEASES_URL/preview), for rex-preview.yml only: nothing required runs on it.
#   - the manifest must be Rex's, for the preview channel, with exactly one $REX_RELEASE_ARTIFACT;
#   - that artifact must come from $REX_RELEASES_DOWNLOAD/preview/ and match the manifest's SHA256;
#   - its programs go to /usr/local/bin, and `rex version` must print the manifest's version.
#
# Nothing is kept anywhere: what is downloaded lands in a temporary directory that is removed.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
# shellcheck source=pin.env
. "$here/pin.env"

channel="${1:-stable}"
sudo=""
[ "$(id -u)" -eq 0 ] || sudo="sudo"
arch="$(dpkg --print-architecture)"
[ "$arch" = amd64 ] || { echo "install-rex: only amd64 is installed here (this is $arch)" >&2; exit 1; }

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

install_pinned() {
    echo "install-rex: fetching the archive key"
    curl -fsSL --retry 3 -o "$work/rex-archive-keyring.gpg" "$REX_KEYRING_URL"
    fingerprint="$(gpg --show-keys --with-colons "$work/rex-archive-keyring.gpg" 2>/dev/null | awk -F: '$1 == "pub" { want = 1; next } want && $1 == "fpr" { print $10; exit }')"
    if [ "$fingerprint" != "$REX_KEY_FINGERPRINT" ]; then
        echo "install-rex: the archive key's fingerprint is '$fingerprint', not $REX_KEY_FINGERPRINT; not trusting it" >&2
        exit 1
    fi
    echo "install-rex: archive key $fingerprint (as pinned)"
    $sudo install -m 0644 "$work/rex-archive-keyring.gpg" /usr/share/keyrings/rex-archive-keyring.gpg

    $sudo tee /etc/apt/sources.list.d/rex.sources > /dev/null <<EOF
Types: deb
URIs: $REX_APT_URL
Suites: $REX_APT_SUITE
Components: main
Architectures: amd64
Signed-By: /usr/share/keyrings/rex-archive-keyring.gpg
EOF
    host="$(echo "$REX_APT_URL" | sed -E 's#^https?://([^/]+).*#\1#')"
    $sudo tee /etc/apt/preferences.d/rex > /dev/null <<EOF
Package: rex
Pin: origin $host
Pin-Priority: 1001

Package: rex
Pin: release *
Pin-Priority: -1
EOF

    $sudo apt-get update -o Dir::Etc::sourcelist=/etc/apt/sources.list.d/rex.sources -o Dir::Etc::sourceparts=- -o APT::Get::List-Cleanup=0 -qq
    (cd "$work" && $sudo apt-get download -qq "rex=$REX_VERSION")
    deb="$(ls "$work"/rex_*_amd64.deb)"
    echo "$REX_SHA256_AMD64  $deb" | sha256sum -c -
    $sudo apt-get install -y -qq "$deb"
    $sudo apt-mark hold rex > /dev/null

    version="$(rex version)"
    echo "$version"
    echo "$version" | grep -qx "$REX_VERSION_OUTPUT" || { echo "install-rex: expected '$REX_VERSION_OUTPUT'" >&2; exit 1; }
    echo "$version" | grep -q "^api: revision $REX_API_REVISION " || { echo "install-rex: expected API revision $REX_API_REVISION" >&2; exit 1; }
}

install_preview() {
    echo "install-rex: fetching the manifest $REX_RELEASES_URL/preview"
    curl -fsSL --retry 3 -o "$work/manifest.json" "$REX_RELEASES_URL/preview"
    if ! fields="$(jq -er --arg file "$REX_RELEASE_ARTIFACT" '
        select(.product == "rex" and .channel == "preview") | . as $m
        | [.artifacts[] | select(.filename == $file)]
        | if length == 1 then .[0] else error("the manifest has \(length) \($file)") end
        | [$m.version, $m.commit, .downloadUrl, .sha256] | @tsv' "$work/manifest.json")"; then
        echo "install-rex: the manifest is not Rex's preview with one $REX_RELEASE_ARTIFACT:" >&2
        cat "$work/manifest.json" >&2
        exit 1
    fi
    IFS=$'\t' read -r version commit url sha <<< "$fields"
    case "$url" in
        "$REX_RELEASES_DOWNLOAD/preview/"*) ;;
        *) echo "install-rex: $REX_RELEASE_ARTIFACT is at '$url', not under $REX_RELEASES_DOWNLOAD/preview/" >&2; exit 1 ;;
    esac
    [[ "$sha" =~ ^[0-9a-f]{64}$ ]] || { echo "install-rex: the manifest's SHA256 '$sha' is not one" >&2; exit 1; }
    echo "install-rex: preview $version (commit $commit), $url"

    curl -fsSL --retry 3 -o "$work/$REX_RELEASE_ARTIFACT" "$url"
    echo "$sha  $work/$REX_RELEASE_ARTIFACT" | sha256sum -c -
    mkdir "$work/unpacked"
    tar -xzf "$work/$REX_RELEASE_ARTIFACT" -C "$work/unpacked"
    [ -f "$work/unpacked/rex" ] || { echo "install-rex: $REX_RELEASE_ARTIFACT has no rex at its top" >&2; exit 1; }
    # rex and its network plugins (rex-net-*), side by side as the archive has them.
    for program in "$work/unpacked"/rex "$work/unpacked"/rex-net-*; do
        if [ -f "$program" ]; then $sudo install -m 0755 "$program" /usr/local/bin/; fi
    done

    installed="$(rex version)"
    echo "$installed"
    echo "$installed" | head -1 | grep -qxF "rex $version" || { echo "install-rex: expected 'rex $version' from the manifest" >&2; exit 1; }
    echo "$installed" | grep -q "^api: revision " || { echo "install-rex: rex version names no API revision" >&2; exit 1; }
}

case "$channel" in
    stable) install_pinned ;;
    preview) install_preview ;;
    *) echo "install-rex: the channel is stable or preview, not '$channel'" >&2; exit 1 ;;
esac
