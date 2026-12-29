#!/usr/bin/env bash
# Upgrade only the existing relay with rollback; preserve credentials and panel.
set -euo pipefail
umask 077
[[ $EUID -eq 0 && $(uname -m) == x86_64 ]] || { echo 'Run as root, Linux x86_64'; exit 1; }
src=$(cd "$(dirname "$0")" && pwd)
root=/opt/iranpro-bonding
name=iranpro-bond-rust-linux-x86_64
(cd "$src"; sha256sum --check "$name.sha256")
systemctl is-active --quiet iranpro-bonding
execstart=$(systemctl show -p ExecStart --value iranpro-bonding)
[[ "$execstart" == *'--listen 127.0.0.1'* && "$execstart" == *'--port 18443'* && "$execstart" == *'--token-file /run/credentials/iranpro-bonding.service/token'* && "$execstart" != *'--cert'* && "$execstart" != *'--key'* ]] || { echo 'Unsupported relay settings; no changes'; exit 1; }
[[ "$execstart" == *'/opt/iranpro-bonding/relay.py'* || "$execstart" == *'/opt/iranpro-bonding/iranpro-bond-rust '* ]] || { echo 'Expected Python relay or Rust 0.5; no changes'; exit 1; }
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
backup=$(mktemp -d /var/tmp/iranpro-rust06.XXXXXX)
dropdir=/etc/systemd/system/iranpro-bonding.service.d
drop="$dropdir/95-rust-relay.conf"
mkdir -p "$dropdir"
if [[ -f "$drop" ]]; then cp -a "$drop" "$backup/original.conf";fi
if [[ "$execstart" == *'/opt/iranpro-bonding/iranpro-bond-rust '* && ! -f "$backup/original.conf" ]];then echo "Unknown Rust service configuration; no changes";exit 1;fi
cat > "$backup/rollback.sh" <<ROLLBACK
#!/bin/bash
set -e
if [[ -f '$backup/original.conf' ]];then cp -a '$backup/original.conf' '$drop';else rm -f '$drop';fi
systemctl daemon-reload
systemctl restart iranpro-bonding
ROLLBACK
chmod 700 "$backup/rollback.sh"
rollback(){ rc=$?;if [[ $rc != 0 ]];then bash "$backup/rollback.sh" || true;echo "Rolled back original relay: $backup";fi; }
trap rollback EXIT
install -m 0755 "$src/$name" "$root/iranpro-bond-rust06"
printf '[Service]\nExecStart=\nExecStart=/opt/iranpro-bonding/iranpro-bond-rust06 --listen 127.0.0.1 --port 18443 --token-file /run/credentials/iranpro-bonding.service/token %s\n' "$args" > "$drop"
systemctl daemon-reload
systemctl restart iranpro-bonding
for i in {1..10}; do
  curl --noproxy '*' -sS --http1.1 --max-time 2 -D "$backup/headers" -o /dev/null -H 'Connection: Upgrade' -H 'Upgrade: websocket' -H 'Sec-WebSocket-Version: 13' -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' http://127.0.0.1:18443/iranpro-bonding/v2 2>/dev/null || true
  if grep -Eq '^HTTP/1\.[01] 101' "$backup/headers" && grep -iq '^X-IranPro-Relay: 0.6' "$backup/headers" && grep -iq '^X-IranPro-Fast: 4' "$backup/headers";then
    systemctl is-active --quiet iranpro-bonding
    echo "Rust relay 0.6 active. Rollback: bash $backup/rollback.sh"
    exit 0
  fi
  sleep 1
done
exit 1
