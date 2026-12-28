# IranPro Eco Bonding — 0.1 experimental

Independent, authenticated TLS TCP relay for **two separate Eco proxy hosts**. It stripes a single ordered TCP byte stream across two TLS lanes (in both directions), using offset-based reassembly. It does **not** stripe raw IP packets or UDP and does not sum speed automatically. Each lane uses the existing sing-box profile, with a single destination socket and a common exit IP at the relay. TCP 80/443 is routed via the relay; other traffic including DNS and UDP retains the normal profile and may have a different exit IP. Existing user-configured bypass and DNS rules take priority. No changes to Hiddify, 3X-UI, panel, bot or Nginx.

## Ubuntu install
Before installation verify the existing Let's Encrypt certificate, port availability, network transfer allowance and public reachability **from both Eco proxy servers**. Download both files beside each other from this repository and run:
```bash
sudo bash install.sh bot1.iranpro1.site 8443 185.179.154.166
```
Only if the host uses UFW and its firewall is blocking it: `sudo ufw allow 8443/tcp`. Also check provider firewall. No need to modify Nginx. Installer creates a separate systemd service (220 MB memory ceiling, 65% one CPU, max 16 active relayed flows, bounded buffers). Existing token stays unchanged on updates. Retrieve privately: `sudo cat /etc/iranpro-bonding/token`. Never paste the token into public chats. Rotate it by replacing the file with a new 32-byte random hex token and restarting the service; all old clients lose access.

## Android
1. Select the Eco account containing at least two profiles with different hostnames (different hosts do not guarantee independent network paths).
2. Disconnect VPN. Open connection settings > IranPro Bonding. Set host, port and 64-character private token and activate.
3. Connect normally. Two TLS paths are opened in parallel for each eligible TCP connection. Home shows actual counts of bytes sent and accepted from each lane, excluding headers; these are session payload counters, not billing totals.
4. Disable Bonding and reconnect to restore normal routing. Elite is unchanged.

**Limitations:** private pilot only, maximum 12 simultaneous TCP flows per client and 16 globally; not a full VPN aggregation product. TCP/SSL path failures abort that individual flow, no seamless failover or retransmission implemented. Receiver buffers capped at 2 MiB; extremely uneven paths can abort a flow. Do not promise speed or commercial availability. Relay permits only public TCP 80/443, rejects private/reserved destinations and the configured own IP, uses TLS with valid hostname verification and a shared pilot credential. No billing-level authentication or per-user quota yet. No user token in source. Disable the service if not in use.
```bash
systemctl status iranpro-bonding --no-pager
journalctl -u iranpro-bonding -n 30 --no-pager
systemctl disable --now iranpro-bonding
```
