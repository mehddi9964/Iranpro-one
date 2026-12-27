#!/usr/bin/env bash
# Deploy existing IranPro Panel behind a dedicated HTTPS virtual host.
set -euo pipefail
umask 077
[[ $EUID -eq 0 ]] || { echo "Run as root."; exit 1; }
DOMAIN="${1:-}"
EXPECTED_IP="${2:-}"
[[ "$DOMAIN" =~ ^[a-zA-Z0-9]([a-zA-Z0-9.-]*[a-zA-Z0-9])?\.[a-zA-Z]{2,}$ && "$DOMAIN" != *..* ]] || { echo "Usage: bash setup-domain.sh domain expected_ipv4"; exit 1; }
[[ "$EXPECTED_IP" =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "Provide the expected public IPv4."; exit 1; }
DIR=/opt/iranpro-panel
ENV="$DIR/.env"
[[ -f "$ENV" && -x "$DIR/venv/bin/python" ]] || { echo "IranPro Panel V3 is not installed."; exit 1; }
systemctl is-active --quiet iranpro-panel || { echo "Panel is not running. Check: journalctl -u iranpro-panel -n 50"; exit 1; }
PORT="$(sed -n 's/^PORT="\([0-9]*\)"$/\1/p' "$ENV")"
[[ "$PORT" =~ ^[0-9]+$ && "$PORT" -ge 1024 && "$PORT" -le 65535 ]] || { echo "Invalid local panel port."; exit 1; }
curl --noproxy '*' -fsS --max-time 5 "http://127.0.0.1:$PORT/login" >/dev/null || { echo "Local panel did not respond."; exit 1; }
apt-get update
apt-get install -y nginx certbot dnsutils ca-certificates curl
A="$(dig +short A "$DOMAIN" | grep -E '^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$' | sort -u || true)"
if [[ "$A" != "$EXPECTED_IP" ]]; then
  printf 'DNS A record must resolve only to %s. Currently: %s\n' "$EXPECTED_IP" "${A:-not found}"
  echo "If using Cloudflare, temporarily set DNS Only (gray cloud)."
  exit 1
fi
AAAA="$(dig +short AAAA "$DOMAIN" | grep ':' || true)"
if [[ -n "$AAAA" ]]; then
  echo "An AAAA record exists. Remove it unless IPv6 is intentionally configured for this VPS, then rerun."
  exit 1
fi
CONF="/etc/nginx/sites-available/iranpro-panel-$DOMAIN.conf"
LINK="/etc/nginx/sites-enabled/iranpro-panel-$DOMAIN.conf"
WEBROOT=/var/www/iranpro-panel-acme
CERT="/etc/letsencrypt/live/$DOMAIN"
if [[ -e "$CONF" ]] && ! grep -Fxq '# Managed by IranPro Panel SSL setup' "$CONF"; then
  echo "Existing unmanaged configuration at $CONF; stopping without overwriting."; exit 1
fi
if [[ -e "$LINK" || -L "$LINK" ]] && [[ "$(readlink -f "$LINK")" != "$CONF" ]]; then
  echo "Existing unexpected symlink $LINK; stopping.";exit 1
fi
if [[ ! -e "$CONF" ]]; then
  if nginx -T 2>/dev/null | awk -v domain="$DOMAIN" '/^[[:space:]]*server_name[[:space:]]/ {for(i=2;i<=NF;i++){v=$i;sub(/;$/,"",v);if(v==domain)found=1}} END{exit !found}'; then
    echo "This domain is already configured in Nginx. Resolve that conflict first."; exit 1
  fi
fi
install -d -m 755 "$WEBROOT/.well-known/acme-challenge"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
write_config() {
  local file="$1"
  local old=0
  if [[ -f "$CONF" ]]; then cp "$CONF" "$TMP/previous.conf";old=1;fi
  install -m 644 "$file" "$CONF"
  ln -sfn "$CONF" "$LINK"
  if ! nginx -t; then
    if [[ "$old" == 1 ]]; then cp "$TMP/previous.conf" "$CONF";else rm -f "$LINK" "$CONF";fi
    echo "Nginx rejected the configuration; previous configuration restored.";exit 1
  fi
  systemctl reload nginx
}
cat > "$TMP/http.conf" <<EOF
# Managed by IranPro Panel SSL setup
server {
    listen 80;
    server_name $DOMAIN;
    location ^~ /.well-known/acme-challenge/ { root $WEBROOT; try_files \$uri =404; }
    location / { return 404; }
}
EOF
if [[ ! -s "$CERT/fullchain.pem" || ! -s "$CERT/privkey.pem" ]]; then
  write_config "$TMP/http.conf"
fi
# If UFW is active, permit only the two required web ports; do not touch SSH.
if command -v ufw >/dev/null && LC_ALL=C ufw status | grep -q '^Status: active'; then
  ufw allow 80/tcp
  ufw allow 443/tcp
fi
if [[ ! -s "$CERT/fullchain.pem" || ! -s "$CERT/privkey.pem" ]]; then
  read -rp "Email for Let's Encrypt certificate notices: " EMAIL </dev/tty
  [[ "$EMAIL" == *@*.* ]] || { echo "Valid email required.";exit 1; }
  certbot certonly --webroot -w "$WEBROOT" --cert-name "$DOMAIN" -d "$DOMAIN" --non-interactive --agree-tos -m "$EMAIL"
fi
[[ -s "$CERT/fullchain.pem" && -s "$CERT/privkey.pem" ]] || { echo "Certificate not issued.";exit 1; }
cat > "$TMP/https.conf" <<EOF
# Managed by IranPro Panel SSL setup
limit_req_zone \$binary_remote_addr zone=iranpro_panel_login:10m rate=5r/m;
server {
    listen 80;
    server_name $DOMAIN;
    location ^~ /.well-known/acme-challenge/ { root $WEBROOT; try_files \$uri =404; }
    location / { return 301 https://$DOMAIN\$request_uri; }
}
server {
    listen 443 ssl;
    server_name $DOMAIN;
    ssl_certificate $CERT/fullchain.pem;
    ssl_certificate_key $CERT/privkey.pem;
    ssl_protocols TLSv1.2 TLSv1.3;
    ssl_session_timeout 1d;
    add_header Strict-Transport-Security "max-age=31536000" always;
    client_max_body_size 9m;
    proxy_connect_timeout 10s;
    proxy_read_timeout 65s;
    proxy_set_header Host \$host;
    proxy_set_header X-Forwarded-Proto https;
    proxy_set_header X-Real-IP \$remote_addr;
    proxy_set_header X-Forwarded-For \$remote_addr;
    location = /login {
        limit_req zone=iranpro_panel_login burst=5 nodelay;
        limit_req_status 429;
        proxy_pass http://127.0.0.1:$PORT;
    }
    location / {
        proxy_pass http://127.0.0.1:$PORT;
    }
}
EOF
write_config "$TMP/https.conf"
# Certbot renewals must reload Nginx only after a successful renewal.
install -d -m 755 /etc/letsencrypt/renewal-hooks/deploy
HOOK=/etc/letsencrypt/renewal-hooks/deploy/iranpro-panel-reload-nginx
printf '#!/bin/sh\nnginx -t && systemctl reload nginx\n' > "$HOOK"
chmod 755 "$HOOK"
systemctl enable --now certbot.timer
# Enable secure cookies and optionally update only the password. Preserve database/encryption credentials.
"$DIR/venv/bin/python" - "$ENV" <<'PY'
import os,sys,getpass,secrets,tempfile
from werkzeug.security import generate_password_hash
path=sys.argv[1]
with open(path) as f: lines=f.readlines()
def replace(key,value):
    global lines
    lines=[line for line in lines if not line.startswith(key+'=')]
    lines.append(key+'="'+value+'"\n')
replace('SECURE_COOKIE','1')
with open('/dev/tty','r') as src,open('/dev/tty','w') as out:
    out.write('Change admin password now? [y/N]: ');out.flush()
    if src.readline().strip().lower() in ('y','yes'):
        while True:
            pw=getpass.getpass('New admin password (minimum 6; 12+ recommended): ',stream=out)
            if len(pw)<6:out.write('Password too short.\n');continue
            if pw!=getpass.getpass('Repeat password: ',stream=out):out.write('Passwords do not match.\n');continue
            replace('ADMIN_HASH',generate_password_hash(pw));break
# Invalidate earlier cookies after public HTTPS setup.
replace('SESSION_KEY',secrets.token_hex(32))
fd,tmp=tempfile.mkstemp(prefix='.env.',dir=os.path.dirname(path))
try:
    with os.fdopen(fd,'w') as f:f.writelines(lines);f.flush();os.fsync(f.fileno())
    os.chmod(tmp,0o600);os.replace(tmp,path)
finally:
    if os.path.exists(tmp):os.unlink(tmp)
PY
systemctl restart iranpro-panel
for i in {1..15}; do
  if curl --noproxy '*' --resolve "$DOMAIN:443:127.0.0.1" -fsS --max-time 5 "https://$DOMAIN/login" >/dev/null; then
    echo "Ready: https://$DOMAIN"
    echo "SSL certificate and local proxy verified; automatic renewal timer enabled."
    exit 0
  fi
  sleep 1
done
echo "HTTPS health check failed. Check nginx and iranpro-panel logs." >&2
exit 1
