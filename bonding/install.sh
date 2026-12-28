#!/usr/bin/env bash
set -euo pipefail
[[ $EUID -eq 0 ]] || { echo "Run as root"; exit 1; }
domain="${1:-bot1.iranpro1.site}"
port="${2:-8443}"
public_ip="${3:-185.179.154.166}"
[[ "$domain" =~ ^[A-Za-z0-9][A-Za-z0-9.-]+$ && "$port" =~ ^[0-9]+$ && "$port" -ge 1024 && "$port" -le 65535 ]] || { echo "Invalid domain or port"; exit 1; }
python3 - "$public_ip" <<'PY'
import ipaddress,sys
ipaddress.ip_address(sys.argv[1])
PY
cert="/etc/letsencrypt/live/$domain/fullchain.pem"
key="/etc/letsencrypt/live/$domain/privkey.pem"
[[ -r "$cert" && -r "$key" ]] || { echo "Existing valid Let's Encrypt certificate required: $cert"; exit 1; }
openssl x509 -in "$cert" -noout -checkend 3600 -checkhost "$domain" || { echo "Check certificate"; exit 1; }
if ! systemctl is-active --quiet iranpro-bonding && ss -H -ltn "sport = :$port" | grep -q .; then echo "Port $port already occupied; choose another"; exit 1; fi
src="$(cd "$(dirname "$0")" && pwd)"
[[ -f "$src/relay.py" ]] || { echo "relay.py must be beside install.sh"; exit 1; }
install -d -m 0755 /opt/iranpro-bonding
install -m 0644 "$src/relay.py" /opt/iranpro-bonding/relay.py
install -d -m 0700 /etc/iranpro-bonding
if [[ ! -s /etc/iranpro-bonding/token ]]; then
 (umask 077; python3 -c 'import secrets; print(secrets.token_hex(32))' > /etc/iranpro-bonding/token)
fi
chmod 600 /etc/iranpro-bonding/token
python3 - /etc/iranpro-bonding/token <<'PY'
import sys
assert len(bytes.fromhex(open(sys.argv[1]).read().strip()))==32
PY
cat > /etc/systemd/system/iranpro-bonding.service <<EOF
[Unit]
Description=IranPro Eco experimental two-path TCP relay
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
DynamicUser=yes
LoadCredential=tls.crt:$cert
LoadCredential=tls.key:$key
LoadCredential=token:/etc/iranpro-bonding/token
ExecStart=/usr/bin/python3 -I /opt/iranpro-bonding/relay.py --listen 0.0.0.0 --port $port --cert %d/tls.crt --key %d/tls.key --token-file %d/token --blocked $public_ip --max-flows 16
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
install -d -m 0755 /etc/letsencrypt/renewal-hooks/deploy
cat > /etc/letsencrypt/renewal-hooks/deploy/iranpro-bonding <<'EOF'
#!/bin/sh
systemctl try-restart iranpro-bonding.service
EOF
chmod 0755 /etc/letsencrypt/renewal-hooks/deploy/iranpro-bonding
systemctl daemon-reload
systemctl enable iranpro-bonding
systemctl restart iranpro-bonding
sleep 1
systemctl is-active --quiet iranpro-bonding || { journalctl -u iranpro-bonding -n 25 --no-pager; exit 1; }
echo "IranPro Bonding is active on $domain:$port (TCP). Nginx/panel/firewall unchanged."
echo "If your firewall blocks it, allow TCP $port explicitly."
echo "Pilot token (keep private): sudo cat /etc/iranpro-bonding/token"
