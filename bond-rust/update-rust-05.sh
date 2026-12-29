#!/usr/bin/env bash
# Replace only the managed loopback relay; preserve token, nginx, panel, and resource limits.
set -euo pipefail
umask 077
[[ $EUID -eq 0 ]] || { echo 'Run as root'; exit 1; }
[[ $(uname -m) == x86_64 ]] || { echo 'This release supports x86_64'; exit 1; }
src=$(cd "$(dirname "$0")" && pwd)
root=/opt/iranpro-bonding
name=iranpro-bond-rust-linux-x86_64
[[ -s "$src/$name" && -s "$src/$name.sha256" ]] || { echo 'Missing release binary or checksum'; exit 1; }
(cd "$src"; sha256sum --check "$name.sha256")
systemctl is-active --quiet iranpro-bonding
execstart=$(systemctl show -p ExecStart --value iranpro-bonding)
# Deliberately refuse unknown or TLS-origin configurations instead of guessing.
[[ "$execstart" == *'--listen 127.0.0.1'* && "$execstart" == *'--port 18443'* && "$execstart" == *'/opt/iranpro-bonding/relay.py'* && "$execstart" == *'--token-file /run/credentials/iranpro-bonding.service/token'* && "$execstart" != *'--cert'* && "$execstart" != *'--key'* ]] || { echo 'Unsupported existing relay configuration; no changes'; exit 1; }
# Extract and validate exactly the supported arguments; preserve every blocked IP and max-flows.
args=$(python3 - "$execstart" <<'PY'
import re,sys,ipaddress
s=sys.argv[1]
blocked=re.findall(r'--blocked ([0-9a-fA-F:.]+)',s)
if len(blocked)!=s.count('--blocked '):raise SystemExit('invalid blocked IP')
for ip in blocked:ipaddress.ip_address(ip)
m=re.search(r'--max-flows (\d+)',s); n=int(m.group(1)) if m else 16
if not 1<=n<=32:raise SystemExit('invalid flow limit')
print(' '.join(['--max-flows',str(n)]+[v for ip in blocked for v in ['--blocked',ip]]))
PY
)
backup=$(mktemp -d /var/tmp/iranpro-rust05.XXXXXX)
dropdir=/etc/systemd/system/iranpro-bonding.service.d
drop="$dropdir/95-rust-relay.conf"
[[ ! -e "$drop" ]] || { echo 'Rust override already exists; refusing to replace'; exit 1; }
rollback(){ rc=$?;if [[ $rc != 0 ]];then rm -f "$drop";systemctl daemon-reload || true;systemctl restart iranpro-bonding || true;echo "Rolled back original Python relay: $backup";fi; }
trap rollback EXIT
install -m 0755 "$src/$name" "$root/iranpro-bond-rust"
mkdir -p "$dropdir"
printf '[Service]\nExecStart=\nExecStart=/opt/iranpro-bonding/iranpro-bond-rust --listen 127.0.0.1 --port 18443 --token-file /run/credentials/iranpro-bonding.service/token %s\n' "$args" > "$drop"
systemctl daemon-reload
systemctl restart iranpro-bonding
for i in {1..10}; do
  curl --noproxy '*' -sS --http1.1 --max-time 2 -D "$backup/headers" -o /dev/null -H 'Connection: Upgrade' -H 'Upgrade: websocket' -H 'Sec-WebSocket-Version: 13' -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' http://127.0.0.1:18443/iranpro-bonding/v2 2>/dev/null || true
  if grep -Eq '^HTTP/1\.[01] 101' "$backup/headers" && grep -iq '^X-IranPro-Bonding: 3' "$backup/headers" && grep -iq '^X-IranPro-Fast: 4' "$backup/headers";then
   systemctl is-active --quiet iranpro-bonding
   echo "Rust relay 0.5 active; original Python relay retained."
   echo "Rollback: rm -f $drop && systemctl daemon-reload && systemctl restart iranpro-bonding"
   exit 0
  fi
  sleep 1
done
exit 1
