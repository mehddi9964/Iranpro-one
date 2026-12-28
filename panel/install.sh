#!/usr/bin/env bash
set -euo pipefail
umask 077
if [[ $EUID -ne 0 ]]; then echo "Run with sudo bash install.sh"; exit 1; fi
DIR=/opt/iranpro-panel
SERVICE=iranpro-panel
SRC="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
apt-get update
apt-get install -y python3 python3-venv ca-certificates curl
if [[ ! -f "$SRC/app.py" || ! -f "$SRC/requirements.txt" ]]; then
  TMP="$(mktemp -d)"
  trap 'rm -rf "$TMP"' EXIT
  BASE=https://github.com/mehddi9964/Iranpro-one/releases/download/panel-v3.2.5
  curl --proto '=https' --tlsv1.2 -fsSL "$BASE/IranPro-One-Panel-v3.2.5.tar.gz" -o "$TMP/IranPro-One-Panel-v3.2.5.tar.gz"
  curl --proto '=https' --tlsv1.2 -fsSL "$BASE/IranPro-One-Panel-v3.2.5.tar.gz.sha256" -o "$TMP/IranPro-One-Panel-v3.2.5.tar.gz.sha256"
  (cd "$TMP" && sha256sum -c IranPro-One-Panel-v3.2.5.tar.gz.sha256)
  tar -xzf "$TMP/IranPro-One-Panel-v3.2.5.tar.gz" -C "$TMP"
  SRC="$TMP/iranpro-panel"
fi
id iranpro-panel >/dev/null 2>&1 || useradd --system --no-create-home --shell /usr/sbin/nologin iranpro-panel
install -d -m 755 "$DIR" "$DIR/templates" "$DIR/static"
install -d -o iranpro-panel -g iranpro-panel -m 700 "$DIR/data"
install -m 644 "$SRC/"{app.py,bot.py,store.py,connections.py,requirements.txt} "$DIR/"
install -m 644 "$SRC/templates/"*.html "$DIR/templates/"
install -m 644 "$SRC/static/"*.css "$DIR/static/"
(umask 022; python3 -m venv "$DIR/venv")
(umask 022; "$DIR/venv/bin/pip" install --disable-pip-version-check -r "$DIR/requirements.txt")
if [[ ! -f "$DIR/.env" ]]; then
  "$DIR/venv/bin/python" - "$DIR/.env" <<'PY'
import os,sys,getpass,secrets
from werkzeug.security import generate_password_hash
from cryptography.fernet import Fernet
with open('/dev/tty','r') as tty_in, open('/dev/tty','w') as tty:
    def ask(prompt,default=''):
        tty.write(prompt);tty.flush();return tty_in.readline().strip() or default
    while True:
        pw=getpass.getpass('Admin password (at least 6 characters (12+ recommended)): ',stream=tty)
        if len(pw)>=6:break
        tty.write('Password too short.\n')
    token=getpass.getpass('Telegram bot token (optional; empty disables bot): ',stream=tty).strip()
    ids=ask('Telegram admin numeric IDs, comma separated (optional): ')
    port=ask('Local web port [8081]: ','8081')
    if not port.isdecimal() or not 1024<=int(port)<=65535:raise SystemExit('Invalid port')
    if not token:ids=''
    if token and (not ids or not all(i.strip().isdigit() and int(i)>0 for i in ids.split(','))):raise SystemExit('Invalid Telegram IDs')
    if token and not __import__('re').fullmatch(r'[0-9]+:[A-Za-z0-9_-]+',token):raise SystemExit('Invalid bot token')
    values={'ADMIN_HASH':generate_password_hash(pw),'SESSION_KEY':secrets.token_hex(32),'DATA_KEY':Fernet.generate_key().decode(),'BOT_TOKEN':token,'BOT_ADMINS':ids,'PORT':port,'DB':'/opt/iranpro-panel/data/panel.db','SECURE_COOKIE':'0'}
    fd=os.open(sys.argv[1],os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600)
    with os.fdopen(fd,'w') as f:
        for k,v in values.items():f.write(k+'="'+v+'"\n')
PY
fi
chmod 600 "$DIR/.env"
cat > /etc/systemd/system/iranpro-panel.service <<'UNIT'
[Unit]
Description=IranPro One admin panel and Telegram admin bot
After=network-online.target
Wants=network-online.target
[Service]
Type=simple
User=iranpro-panel
Group=iranpro-panel
WorkingDirectory=/opt/iranpro-panel
EnvironmentFile=/opt/iranpro-panel/.env
ExecStart=/opt/iranpro-panel/venv/bin/python /opt/iranpro-panel/app.py
Restart=on-failure
RestartSec=5
UMask=0077
NoNewPrivileges=true
PrivateTmp=true
ProtectSystem=strict
ProtectHome=true
ReadWritePaths=/opt/iranpro-panel/data
[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload
systemctl enable "$SERVICE"
systemctl restart "$SERVICE"
PORT="$(sed -n 's/^PORT="\([0-9]*\)"$/\1/p' "$DIR/.env")"
for i in {1..15}; do
  if [[ "$(curl --noproxy '*' -fsS --max-time 2 "http://127.0.0.1:$PORT/healthz" 2>/dev/null || true)" == "iranpro-panel-v3.2.5" ]] && systemctl is-active --quiet "$SERVICE"; then
    echo "IranPro Panel installed. Web is private on 127.0.0.1:$PORT."
    echo "SSH tunnel: ssh -L $PORT:127.0.0.1:$PORT root@YOUR_SERVER_IP"
    echo "Then open http://127.0.0.1:$PORT"
    exit 0
  fi
  sleep 1
done
echo "Service health check failed. Run: journalctl -u $SERVICE -n 50 --no-pager" >&2
exit 1


