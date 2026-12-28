# IranPro Eco Bonding 0.2 — WSS / Cloudflare

Private pilot: stripes a single ordered TCP byte stream across two profile-specific TLS WebSocket connections in both directions. The app uses `wss://bot1.iranpro1.site/iranpro-bonding/v2` on public port 443; Cloudflare may proxy the HTTP Upgrade; existing Nginx terminates origin TLS and forwards this **exact** path to a WebSocket listener on 127.0.0.1:18443. Existing panel, bot, Hiddify and Elite stay unchanged. Cloudflare WebSockets must be enabled, SSL mode Full (strict), no challenge/auth page applied to this path. CDN edge terminates TLS when proxied, as for other HTTPS requests; the private token is never passed in URL or logged. Other HTTP paths are unchanged.

## Upgrade
Download install.sh, relay.py, ws_transport.py and nginx_patch.py together from the same commit, then run as root:
```bash
bash install.sh bot1.iranpro1.site 18443 185.179.154.166
```
The installer requires the original managed panel HTTPS vhost, existing trusted TLS certificate and healthy /healthz. It installs Ubuntu python3-websockets if needed, keeps token, backs up affected files, adds a dedicated Nginx include, verifies nginx -t, local TLS 101 upgrade and /healthz, and rolls back service/configuration on error. No public 18443 firewall opening is required. If the previous 8443 firewall allowance is exclusively for the old bonding server, it may be removed manually. Do not remove any unrelated rule.

```bash
systemctl status iranpro-bonding --no-pager
journalctl -u iranpro-bonding -n 40 --no-pager
cat /etc/iranpro-bonding/token
```
Keep token private. It is the same pilot credential as 0.1.

## Android 21.1
Upgrade with the same signature, select Eco, use the existing saved settings or enter hostname, public port 443 and token. Prior raw TLS setting automatically migrates to WSS port 443. Distinct proxy configurations may share the same CDN hostname; identical outbounds are not used twice. This does not imply independent network paths. Home shows separate status for each path and payload counts. If setup fails before traffic starts, a new eligible TCP flow falls back to the first chosen Eco profile; retries after ~20 seconds. Existing bonded flows can still fail if a lane disconnects; no seamless migration. Fallback exit IP may differ. Settings remain off by default for accounts not previously enabled.

Only TCP 80/443 is bonded; UDP, DNS, other ports and existing bypass rules are unchanged. Shared private credential; no public distribution, billing or quota enforcement. 12 client flows, 16 relay flows, bounded memory buffers and systemd limits. Public destination only, no private/reserved or configured relay own IP. Actual performance and Cloudflare reachability require a real deployment test; automated fixtures simulate TLS termination and HTTP Upgrade locally, not Cloudflare production.
