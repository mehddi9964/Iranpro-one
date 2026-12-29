#!/usr/bin/env bash
# Installs the independent staging service; never stops Hiddify or the legacy panel.
set -euo pipefail
cd "$(dirname "$0")"
[[ $EUID -eq 0 ]] || { echo "Run with sudo"; exit 1; }
[[ -x "${CARGO:-}" ]] && cargo_bin="$CARGO" || cargo_bin="$(command -v cargo || true)"
if [[ -z "$cargo_bin" && -n "${SUDO_USER:-}" ]]; then cargo_bin="$(getent passwd "$SUDO_USER" | cut -d: -f6)/.cargo/bin/cargo"; fi
[[ -x "$cargo_bin" ]] || { echo "Install Rust/Cargo and a C compiler first (rustup.rs)."; exit 1; }
command -v openssl >/dev/null
command -v cc >/dev/null
export PATH="$(dirname "$cargo_bin"):$PATH"
"$cargo_bin" build --locked --release
id iranpro-rust >/dev/null 2>&1 || useradd --system --no-create-home --shell /usr/sbin/nologin iranpro-rust
install -d -m 755 /opt/iranpro-rust
install -d -o iranpro-rust -g iranpro-rust -m 700 /var/lib/iranpro-rust
install -d -m 700 /etc/iranpro-rust
install -m 755 target/release/iranpro-panel /opt/iranpro-rust/iranpro-panel
if [[ ! -e /etc/iranpro-rust/panel.env ]]; then
  umask 077
  printf 'ADMIN_TOKEN=%s\nLISTEN=127.0.0.1:8082\nDB_PATH=/var/lib/iranpro-rust/panel.db\n' "$(openssl rand -hex 32)" > /etc/iranpro-rust/panel.env
fi
install -m 644 iranpro-rust.service /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now iranpro-rust
systemctl restart iranpro-rust
for _ in {1..20}; do curl -fsS http://127.0.0.1:8082/healthz && break; sleep 1; done
curl -fsS http://127.0.0.1:8082/healthz >/dev/null
echo "Ready (staging): ssh -L 8082:127.0.0.1:8082 root@SERVER"
echo "Read your admin token locally with: sudo grep '^ADMIN_TOKEN=' /etc/iranpro-rust/panel.env"
