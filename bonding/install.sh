#!/usr/bin/env bash
# Transactional upgrade from raw TLS 0.1 to WSS 0.2 behind the existing managed Nginx vhost.
set -euo pipefail
umask 077
[[ $EUID -eq 0 ]] || { echo "Run as root"; exit 1; }
domain="${1:-bot1.iranpro1.site}"
port="${2:-18443}"
public_ip="${3:-185.179.154.166}"
[[ "$domain" =~ ^[A-Za-z0-9][A-Za-z0-9.-]+$ && "$domain" != *..* && "$port" =~ ^[0-9]+$ && "$port" -ge 1024 && "$port" -le 65535 ]] || { echo "Invalid domain/port"; exit 1; }
python3 - "$public_ip" <<'PY'
import ipaddress,sys
ipaddress.ip_address(sys.argv[1])
PY
src="$(cd "$(dirname "$0")" && pwd)"
for f in relay.py ws_transport.py nginx_patch.py; do [[ -f "$src/$f" ]] || { echo "Missing $f";exit 1; };done
conf="/etc/nginx/sites-available/iranpro-panel-$domain.conf"
link="/etc/nginx/sites-enabled/iranpro-panel-$domain.conf"
snippet="/etc/nginx/snippets/iranpro-bonding-$domain.conf"
unit=/etc/systemd/system/iranpro-bonding.service
hook=/etc/letsencrypt/renewal-hooks/deploy/iranpro-bonding
[[ -f "$conf" && -e "$link" && "$(readlink -f "$link")" == "$conf" ]] || { echo "Managed HTTPS vhost not found; no changes made";exit 1; }
nginx -t
curl --noproxy '*' --resolve "$domain:443:127.0.0.1" -fsS --max-time 8 "https://$domain/healthz" >/dev/null || { echo "Existing panel TLS /healthz failed; no changes made";exit 1; }
if ss -H -ltn "sport = :$port" | grep -q .; then
  if ! systemctl is-active --quiet iranpro-bonding || ! grep -Fq -- "--port $port " "$unit"; then echo "Local port $port in use; no changes made";exit 1;fi
fi
if ! /usr/bin/python3 -c 'from websockets.legacy.server import serve' >/dev/null 2>&1; then
  apt-get update; apt-get install -y python3-websockets
fi
/usr/bin/python3 -c 'from websockets.legacy.server import serve'
backup="$(mktemp -d /var/tmp/iranpro-bonding-backup.XXXXXX)"
# Preserve existing file contents, or record that the path previously did not exist.
paths=("$conf" "$snippet" "$unit" "$hook" /opt/iranpro-bonding/relay.py /opt/iranpro-bonding/ws_transport.py)
for i in "${!paths[@]}"; do if [[ -f "${paths[$i]}" ]]; then cp -a "${paths[$i]}" "$backup/$i"; fi;done
was_active=0; was_enabled=0
systemctl is-active --quiet iranpro-bonding && was_active=1 || true
systemctl is-enabled --quiet iranpro-bonding && was_enabled=1 || true
mutated=0
rollback(){
 local rc=$?
 if [[ "$rc" != 0 && "$mutated" == 1 ]]; then
  set +e;echo "Upgrade failed; restoring previous service and Nginx configuration" >&2
  systemctl stop iranpro-bonding
  for i in "${!paths[@]}"; do if [[ -f "$backup/$i" ]];then cp -a "$backup/$i" "${paths[$i]}";else rm -f "${paths[$i]}";fi;done
  systemctl daemon-reload
  if [[ "$was_active" == 1 ]];then systemctl start iranpro-bonding;fi
  if [[ "$was_enabled" == 1 ]];then systemctl enable iranpro-bonding;else systemctl disable iranpro-bonding;fi
  nginx -t && systemctl reload nginx
 fi
 echo "Backup: $backup"
}
trap rollback EXIT
python3 "$src/nginx_patch.py" "$conf" "$domain" "$snippet" > "$backup/new.conf"
cat > "$backup/snippet.conf" <<EOF
# Managed by IranPro Bonding 0.2
location = /iranpro-bonding/v2 {
    proxy_pass http://127.0.0.1:$port;
    proxy_http_version 1.1;
    proxy_set_header Upgrade \$http_upgrade;
    proxy_set_header Connection "upgrade";
    proxy_set_header Host \$host;
    proxy_set_header X-Forwarded-Proto https;
    proxy_read_timeout 180s;
    proxy_send_timeout 180s;
    proxy_buffering off;
    proxy_request_buffering off;
    proxy_cache off;
}
EOF
if [[ -f "$snippet" ]] && ! grep -Fxq '# Managed by IranPro Bonding 0.2' "$snippet";then echo "Unmanaged snippet exists";exit 1;fi
mutated=1
install -d -m 0755 /opt/iranpro-bonding /etc/nginx/snippets
install -m 0644 "$src/relay.py" "$src/ws_transport.py" /opt/iranpro-bonding/
install -d -m 0700 /etc/iranpro-bonding
if [[ ! -s /etc/iranpro-bonding/token ]]; then (umask 077; python3 -c 'import secrets; print(secrets.token_hex(32))' > /etc/iranpro-bonding/token);fi
chmod 600 /etc/iranpro-bonding/token
python3 - /etc/iranpro-bonding/token <<'PY'
import sys
assert len(bytes.fromhex(open(sys.argv[1]).read().strip()))==32
PY
cat > "$unit" <<EOF
[Unit]
Description=IranPro Eco WSS bonding relay 0.2
After=network-online.target
Wants=network-online.target
[Service]
Type=simple
DynamicUser=yes
LoadCredential=token:/etc/iranpro-bonding/token
ExecStart=/usr/bin/python3 -s -B /opt/iranpro-bonding/relay.py --listen 127.0.0.1 --port $port --token-file %d/token --blocked $public_ip --max-flows 16
Restart=on-failure
RestartSec=3
NoNewPrivileges=yes
PrivateTmp=yes
ProtectSystem=strict
ProtectHome=yes
RestrictAddressFamilies=AF_INET AF_INET6 AF_UNIX
MemoryMax=220M
CPUQuota=65%
LimitNOFILE=256
TasksMax=48
UMask=0077
[Install]
WantedBy=multi-user.target
EOF
install -m 0644 "$backup/snippet.conf" "$snippet"
install -m 0644 "$backup/new.conf" "$conf"
nginx -t
systemctl daemon-reload
systemctl restart iranpro-bonding
for i in {1..10}; do if ss -H -ltn "sport = :$port" | grep -q "127.0.0.1:$port";then break;fi;sleep 1;done
systemctl is-active --quiet iranpro-bonding
systemctl reload nginx
# Verify the origin first and then wait for the Nginx reload to take effect.
# systemctl reload can return before the new workers are accepting requests.
check_upgrade(){
 local label="$1" url="$2";shift 2
 local n code header="$backup/$label.headers"
 for n in {1..10}; do
  : > "$header"
  curl --noproxy '*' "$@" -sS --http1.1 --connect-timeout 2 --max-time 3 -D "$header" -o /dev/null \
    -H 'Connection: Upgrade' -H 'Upgrade: websocket' -H 'Sec-WebSocket-Version: 13' \
    -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' "$url" 2>"$backup/$label.curl.log" || true
  if grep -Eq '^HTTP/1\.[01] 101([[:space:]]|$)' "$header"; then
   echo "$label: HTTP 101 OK";return 0
  fi
  code="$(awk '/^HTTP\// {print $2}' "$header" | tail -n 1)"
  echo "$label attempt $n/10: HTTP ${code:-no-response}; retrying" >&2
  sleep 1
 done
 echo "$label WebSocket upgrade failed; last response:" >&2
 cat "$header" "$backup/$label.curl.log" >&2
 return 1
}
check_upgrade origin "http://127.0.0.1:$port/iranpro-bonding/v2"
check_upgrade upgrade "https://$domain/iranpro-bonding/v2" --resolve "$domain:443:127.0.0.1"
curl --noproxy '*' --resolve "$domain:443:127.0.0.1" -fsS --max-time 8 "https://$domain/healthz" >/dev/null
systemctl enable iranpro-bonding
# TLS terminates in Nginx; existing panel cert renewal already reloads Nginx.
if [[ -f "$hook" ]] && grep -Fxq 'systemctl try-restart iranpro-bonding.service' "$hook";then rm -f "$hook";fi
echo "Bonding 0.2 installed: wss://$domain/iranpro-bonding/v2"
echo "Local upgrade 101 and panel /healthz verified; token preserved."
echo "Cloudflare: WebSockets enabled, SSL Full (strict); public port 443."
echo "Private token: sudo cat /etc/iranpro-bonding/token"
