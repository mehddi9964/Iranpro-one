# IranPro One Rust Panel 0.1 — migration staging
Independent native Rust management service (Axum/Tokio/SQLite), responsive Persian RTL administration and Telegram management in one process. No Python service or Hiddify API is needed to store migrated accounts.
**This is a staging version, not a production VPN replacement yet.** Do not remove Hiddify or point customer DNS here. The data plane remains external (Xray). Live accounting, periodic reset execution, connection enforcement, old subscription URL compatibility, multi-node routing, Shadowsocks, WireGuard, 3x-ui and the old Android order API are not implemented. Existing Hiddify and IranPro services are left unchanged.

## Ubuntu 22.04/24.04
Install a stable Rust toolchain from rustup and a C compiler/build-essential, then run `sudo bash install.sh` (or install the prebuilt binary separately). The installer binds 127.0.0.1:8082; it does not open firewall ports. Use `ssh -L 8082:127.0.0.1:8082 root@SERVER` and open http://127.0.0.1:8082 locally. Retrieve the admin token from `/etc/iranpro-rust/panel.env` on your server. Do not send it in Telegram. For public access use HTTPS reverse proxy, never expose cleartext.
Optional Telegram: put `TELEGRAM_TOKEN=...` and `TELEGRAM_ADMINS=123,456` into the private environment file and restart iranpro-rust. Start the bot in private chat. Disable any existing webhook/polling process for the same bot only after planning migration. Bot commands: /help, /users, /plans, /pending, /receipt ID, /approve ID, /reject ID, /create Eco 50 30 Name, /addplan Eco 50 30 100000 Name. Only allowed private-chat IDs can execute commands. Approval is atomic/idempotent and creates a staged local account, not a working VPN subscription.

## Migration
1. Keep the old panel running. Export its Hiddify JSON backup locally. It contains live credentials; keep it private. Do not upload a full backup to untrusted services.
2. Select the file in Migration and preview. The importer validates all rows, keeps UUID, display name, comment, quota/usage (GiB or legacy raw bytes), start date, package days, reset mode, last reset, enabled/deleted flags, Telegram ID and max_ips. It reports duplicate UUIDs, inactive, unstarted and reset-mode rows. Invalid rows abort the whole import. Existing UUIDs are skipped rather than overwritten. API accepts a users array or the full backup object.
3. **Account records only**: proxy/domain/TLS/Reality keys and admin credentials, WireGuard keys, tags/routing/custom proxy settings are not imported. Keep the original backup. Preserve existing domain/path/core keys during a later controlled cutover; UUID alone cannot preserve subscriptions. No actual customer data was supplied for testing.
4. User list and CRUD/renewal, plans (Eco/Elite), receipt approval/rejection and audit are available. Upload receipts PDF/PNG/JPEG max 8 MiB. Receipt data remains private in SQLite backed by directory mode 0700. Use SQLite online backup for a consistent backup.
5. The Core page generates isolated Xray JSON for explicitly selected VLESS/VMess/Trojan inbounds from an operator-supplied template. It replaces only selected inbound client lists and retains all other fields. It is not deployed; validate with `./validate-core.sh xray-staged.json`. Mixed flows and unsupported protocols are rejected. Accounts with periodic reset are not supported for automated core generation. Inspect output before running any isolated test core. Use non-conflicting test ports.
6. Before replacing Hiddify, implement/test per-user usage accounting and lifecycle enforcement, subscription URL/path and transports, first-use activation, TLS/domain/Reality and exact client compatibility with an export from your installed version. Test a new customer and several migrated accounts. Keep the original server as rollback. Do not serve existing traffic using staging output.

## Build and tests
```bash
cargo test --locked
cargo build --locked --release
ADMIN_TOKEN="$(openssl rand -hex 32)" cargo run --locked
```
API: authenticated Bearer token for /api/users, /api/plans, /api/orders, /api/import/hiddify?apply=true, /api/core/render and /api/audit. This is intentionally not an Android-compatible public sales API yet. All browser data remains in memory (no localStorage token).
