#!/usr/bin/env bash
# An SSH server on the runner for the upgrade test's key-auth host: a separate sshd instance on
# 127.0.0.1:2222 (the emulator reaches the runner's loopback as 10.0.2.2), one account, "probe",
# that signs in only with the ed25519 key made here, and a log whose "Accepted publickey" lines the
# test counts as proof that the app's saved key signed in.
#
# The runner's own sshd binary rather than a container: nothing to pull, the whole configuration is
# below (no image defaults or init scripts in between), the log is a plain file written directly by
# sshd -E, and the instance is independent of the system sshd (its own port, host key, pid file).
#
# Usage: sshd-up.sh <dir>. Leaves in <dir>: probe_key (+ .pub, the key the app is given), sshd.log,
# sshd_config, and the key's fingerprint in probe_key.fp.
set -euo pipefail

dir=${1:?usage: sshd-up.sh <dir>}
port=2222
user=probe
mkdir -p "$dir"
dir=$(cd "$dir" && pwd)
log() { echo "sshd-up.sh: $*" >&2; }

sshd=/usr/sbin/sshd
if [ ! -x "$sshd" ]; then
	log "installing openssh-server"
	sudo apt-get update -qq
	sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq openssh-server >/dev/null
fi

rm -f "$dir/probe_key" "$dir/probe_key.pub" "$dir/host_ed25519" "$dir/host_ed25519.pub"
ssh-keygen -q -t ed25519 -N '' -C upgrade-probe -f "$dir/probe_key"
ssh-keygen -q -t ed25519 -N '' -C upgrade-host -f "$dir/host_ed25519"
ssh-keygen -lf "$dir/probe_key.pub" | awk '{ print $2 }' >"$dir/probe_key.fp"

# Readable by the account itself (sshd reads authorized keys as the user), wherever the workspace is.
keys=/etc/ssh/upgrade-probe.authorized_keys
sudo install -m 0644 "$dir/probe_key.pub" "$keys"

if ! id "$user" >/dev/null 2>&1; then sudo useradd -m -s /bin/sh "$user"; fi
# '*': no password, and not a locked account, which sshd without PAM would refuse.
sudo usermod -p '*' "$user"
sudo mkdir -p /run/sshd

cat >"$dir/sshd_config" <<EOF
Port $port
ListenAddress 127.0.0.1
HostKey $dir/host_ed25519
PidFile $dir/sshd.pid
AuthorizedKeysFile $keys
AllowUsers $user
PubkeyAuthentication yes
PasswordAuthentication no
KbdInteractiveAuthentication no
UsePAM no
StrictModes no
LogLevel VERBOSE
EOF

# Created by this user first, so the log stays readable without sudo; sshd -E appends to it.
: >"$dir/sshd.log"
chmod 0644 "$dir/sshd.log"
sudo "$sshd" -t -f "$dir/sshd_config"
sudo "$sshd" -f "$dir/sshd_config" -E "$dir/sshd.log"

log "self-test: signing in with the key"
for i in $(seq 1 10); do
	if ssh -i "$dir/probe_key" -p "$port" -o BatchMode=yes -o IdentitiesOnly=yes \
		-o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null -o LogLevel=ERROR \
		"$user@127.0.0.1" true; then
		break
	fi
	if [ "$i" = 10 ]; then log "the key does not sign in"; cat "$dir/sshd.log" >&2; exit 1; fi
	sleep 1
done
grep -q "Accepted publickey for $user" "$dir/sshd.log" || { log "no Accepted publickey in the log"; cat "$dir/sshd.log" >&2; exit 1; }
log "ready on 127.0.0.1:$port, key $(cat "$dir/probe_key.fp"), host key $(ssh-keygen -lf "$dir/host_ed25519.pub" | awk '{ print $2 }')"
