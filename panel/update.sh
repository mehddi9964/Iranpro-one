#!/usr/bin/env bash
set -euo pipefail
umask 077
[[ $EUID -eq 0 ]] || { echo "Run as root";exit 1; }
DIR=/opt/iranpro-panel
[[ -f "$DIR/.env" && -x "$DIR/venv/bin/python" ]] || { echo "Panel V3 not installed";exit 1; }
PORT="$(sed -n 's/^PORT="\([0-9]*\)"$/\1/p' "$DIR/.env")"
[[ "$PORT" =~ ^[0-9]+$ ]] || exit 1
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
BASE=https://github.com/mehddi9964/Iranpro-one/releases/download/panel-v3.2.4
curl --proto '=https' -fsSL "$BASE/IranPro-One-Panel-v3.2.4.tar.gz" -o "$TMP/IranPro-One-Panel-v3.2.4.tar.gz"
curl --proto '=https' -fsSL "$BASE/IranPro-One-Panel-v3.2.4.tar.gz.sha256" -o "$TMP/IranPro-One-Panel-v3.2.4.tar.gz.sha256"
(cd "$TMP" && sha256sum -c IranPro-One-Panel-v3.2.4.tar.gz.sha256)
tar -xzf "$TMP/IranPro-One-Panel-v3.2.4.tar.gz" -C "$TMP"
SRC="$TMP/iranpro-panel"
"$DIR/venv/bin/python" -m py_compile "$SRC/"*.py
# V3.1 uses the existing requirements. Verify imports before stopping the service.
"$DIR/venv/bin/python" -c 'import flask,requests,cryptography,waitress'
BACKUP="/root/iranpro-panel-backup-$(date -u +%Y%m%d-%H%M%S)"
install -d -m 700 "$BACKUP"
systemctl stop iranpro-panel
if ! cp -a "$DIR/"{app.py,bot.py,store.py,connections.py,requirements.txt,templates,static,.env,data} "$BACKUP/"; then
  systemctl start iranpro-panel
  echo "Backup failed; update cancelled." >&2
  exit 1
fi
rollback() {
  set +e
  echo "Update failed; restoring previous application files. Database backup: $BACKUP"
  systemctl stop iranpro-panel
  cp -a "$BACKUP/"{app.py,bot.py,store.py,connections.py,requirements.txt,templates,static} "$DIR/"
  systemctl start iranpro-panel
  exit 1
}
trap rollback ERR
install -m 644 "$SRC/"{app.py,bot.py,store.py,connections.py,requirements.txt} "$DIR/"
install -m 644 "$SRC/templates/"*.html "$DIR/templates/"
install -m 644 "$SRC/static/"*.css "$DIR/static/"
systemctl start iranpro-panel
for i in {1..20}; do
  if [[ "$(curl --noproxy '*' -fsS --max-time 2 "http://127.0.0.1:$PORT/healthz" 2>/dev/null || true)" == "iranpro-panel-v3.2.4" ]] && systemctl is-active --quiet iranpro-panel; then
    trap - ERR
    echo "IranPro Panel V3.2.4 installed. Existing HTTPS, domain, bot token and password preserved."
    echo "Private backup: $BACKUP"
    exit 0
  fi
  sleep 1
done
rollback


