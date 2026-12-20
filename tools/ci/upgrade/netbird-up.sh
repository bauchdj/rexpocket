#!/usr/bin/env bash
# The NetBird control plane for the upgrade test's tailnet identity: the self-hosted server of
# tools/ci/netbird-e2e (its compose file and config, server only - no peer container), an admin
# token and a reusable setup key, and a DNS server the emulator can use to find it.
#
# The emulator does not read the runner's /etc/hosts: it forwards DNS to the resolvers it is given.
# So a dnsmasq on the runner answers netbird.e2e (and its subdomains) with the server's fixed
# address and forwards every other name to systemd-resolved; the emulator is started with
# `-dns-server <its address>`. It listens on the compose network's gateway - an address of the
# runner itself, which the emulator's NAT reaches like any other - rather than on 127.0.0.1:53,
# so nothing depends on how the emulator treats a loopback resolver, and nothing competes with
# systemd-resolved's 127.0.0.53.
#
# Leaves in $GITHUB_ENV (and prints, secrets masked): NB_URL, NB_PAT, NB_SETUP_KEY, EMU_DNS.
# Usage: netbird-up.sh <dir>   (dir gets the dnsmasq log)
set -euo pipefail

dir=${1:?usage: netbird-up.sh <dir>}
mkdir -p "$dir"
dir=$(cd "$dir" && pwd)
here="$(cd "$(dirname "$0")" && pwd)"
compose_file="$here/../netbird-e2e/compose.yaml"
name=netbird.e2e
addr=172.29.83.10
base="http://$name:8080"

log() { echo "netbird-up.sh: $*" >&2; }
mask() { if [ -n "${GITHUB_ACTIONS:-}" ]; then echo "::add-mask::$1"; fi; }
compose() { docker compose -f "$compose_file" "$@"; }

# The runner reaches the server by name too (the API calls below and the test's checks).
if ! grep -qE "^$addr[[:space:]]+$name\$" /etc/hosts; then
	echo "$addr $name" | sudo tee -a /etc/hosts >/dev/null
fi
export NO_PROXY="${NO_PROXY:+$NO_PROXY,}$name,172.29.83.0/24"

log "starting the server"
compose up -d server

log "waiting for the management API"
for i in $(seq 1 120); do
	if curl -fsS --noproxy '*' -o /dev/null "$base/api/instance" 2>/dev/null; then break; fi
	if [ "$i" = 120 ] || [ -z "$(compose ps -q --status running server)" ]; then
		log "management did not come up"
		compose logs server >&2
		exit 1
	fi
	sleep 1
done

log "bootstrapping the owner and an admin token"
pat=$(curl -fsS --noproxy '*' -X POST "$base/api/setup" -H 'Content-Type: application/json' \
	-d '{"email":"admin@rexpocket.test","password":"rexpocket-upgrade-password","name":"Upgrade Admin","create_pat":true,"pat_expire_in":1}' |
	jq -er .personal_access_token)
mask "$pat"

log "creating a reusable setup key"
key=$(curl -fsS --noproxy '*' -H "Authorization: Token $pat" -H 'Content-Type: application/json' \
	-X POST "$base/api/setup-keys" \
	-d '{"name":"upgrade","type":"reusable","expires_in":86400,"auto_groups":[],"usage_limit":0}' |
	jq -er .key)
mask "$key"

gw=$(docker network inspect netbird-e2e_nb -f '{{range .IPAM.Config}}{{.Gateway}}{{end}}' 2>/dev/null || true)
gw=${gw:-172.29.83.1}

log "DNS for the emulator on $gw:53"
if ! command -v dnsmasq >/dev/null || ! command -v dig >/dev/null; then
	# dnsmasq-base: the binary alone; the dnsmasq package would also start a system service.
	sudo apt-get update -qq
	sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq dnsmasq-base dnsutils >/dev/null
fi
: >"$dir/dnsmasq.log"
chmod 0666 "$dir/dnsmasq.log"
sudo dnsmasq \
	--listen-address="$gw" --bind-interfaces --port=53 \
	--no-resolv --no-hosts --server=127.0.0.53 \
	--address="/$name/$addr" \
	--user=nobody --group=nogroup \
	--pid-file="$dir/dnsmasq.pid" \
	--log-queries --log-facility="$dir/dnsmasq.log"

for i in $(seq 1 10); do
	got=$(dig +short +time=2 +tries=1 "@$gw" "$name" 2>/dev/null || true)
	[ "$got" = "$addr" ] && break
	if [ "$i" = 10 ]; then log "dnsmasq does not answer $name (got '$got')"; cat "$dir/dnsmasq.log" >&2; exit 1; fi
	sleep 1
done
dig +short +time=2 +tries=1 "@$gw" github.com >/dev/null || log "warning: dnsmasq does not forward other names"

{
	echo "NB_URL=$base"
	echo "NB_PAT=$pat"
	echo "NB_SETUP_KEY=$key"
	echo "EMU_DNS=-dns-server $gw"
	echo "NO_PROXY=$NO_PROXY"
} >>"${GITHUB_ENV:-/dev/null}"
log "ready: $base, DNS $gw"
