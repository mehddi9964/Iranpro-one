#!/usr/bin/env bash
# Upgrade only an existing managed WSS 0.2/0.3 relay; preserve token and nginx.
set -euo pipefail
umask 077
[[ $EUID -eq 0 ]] || { echo 'Run as root';exit 1; }
root=/opt/iranpro-bonding
src=$(cd "$(dirname "$0")" && pwd)
[[ -f "$root/relay.py" && -f "$root/ws_transport.py" && -s /etc/iranpro-bonding/token ]] || { echo 'Existing 0.2/0.3 relay required';exit 1; }
systemctl is-active --quiet iranpro-bonding
execstart=$(systemctl show -p ExecStart --value iranpro-bonding)
[[ "$execstart" == *'--listen 127.0.0.1'* && "$execstart" == *'--port 18443'* && "$execstart" == *'/opt/iranpro-bonding/relay.py'* ]] || { echo 'Unsupported service configuration; no changes';exit 1; }
for f in relay.py ws_transport.py; do [[ -f "$src/$f" ]] || exit 1;done
/usr/bin/python3 -m py_compile "$src/relay.py" "$src/ws_transport.py"
backup=$(mktemp -d /var/tmp/iranpro-bond04.XXXXXX)
cp -a "$root/relay.py" "$root/ws_transport.py" "$backup/"
dropdir=/etc/systemd/system/iranpro-bonding.service.d
drop="$dropdir/90-iranpro-speed.conf"
[[ ! -e "$drop" ]] || cp -a "$drop" "$backup/speed.conf"
rollback(){ rc=$?;if [[ $rc != 0 ]];then cp -a "$backup/relay.py" "$backup/ws_transport.py" "$root/";if [[ -f "$backup/speed.conf" ]];then cp -a "$backup/speed.conf" "$drop";else rm -f "$drop";fi;systemctl daemon-reload || true;systemctl restart iranpro-bonding || true;echo "Rollback: $backup";fi; }
trap rollback EXIT
install -m 0644 "$src/relay.py" "$src/ws_transport.py" "$root/"
mkdir -p "$dropdir"
printf '[Service]\nCPUQuota=100%%\n' > "$drop"
systemctl daemon-reload
systemctl restart iranpro-bonding
for i in {1..10}; do
 curl --noproxy '*' -sS --http1.1 --max-time 2 -D "$backup/headers" -o /dev/null -H 'Connection: Upgrade' -H 'Upgrade: websocket' -H 'Sec-WebSocket-Version: 13' -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' http://127.0.0.1:18443/iranpro-bonding/v2 2>/dev/null || true
 if grep -Eq '^HTTP/1\.[01] 101' "$backup/headers" && grep -iq '^X-IranPro-Bonding: 3' "$backup/headers" && grep -iq '^X-IranPro-Fast: 4' "$backup/headers"; then systemctl is-active --quiet iranpro-bonding; echo "Relay 0.4 ready; old clients supported; backup: $backup";exit 0;fi
 sleep 1
done
exit 1
