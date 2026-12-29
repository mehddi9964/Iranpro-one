#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
token="$(openssl rand -hex 32)"
port="${TEST_PORT:-18082}"
base="http://127.0.0.1:$port"
ADMIN_TOKEN="$token" DB_PATH="$tmp/panel.db" LISTEN="127.0.0.1:$port" TELEGRAM_TOKEN= target/debug/iranpro-panel >"$tmp/server.log" 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true; wait "$pid" 2>/dev/null || true; rm -rf "$tmp"' EXIT
for _ in {1..30}; do curl -fsS "$base/healthz" >/dev/null 2>&1 && break; sleep .2; done
curl -fsS "$base/healthz" | grep -q staging
[[ $(curl -s -o /dev/null -w '%{http_code}' "$base/api/users") != 200 ]]
auth=(-H "Authorization: Bearer $token")
json=(-H "Content-Type: application/json")
curl -fsS "${auth[@]}" "$base/api/users" | grep -qx '\[\]'
cat >"$tmp/import.json" <<'JSON'
{"users":[{"uuid":"cbd78516-d92e-40f3-b3f5-9d9990fbc591","name":"migration demo","usage_limit_GB":50,"current_usage_GB":12.5,"package_days":30,"enable":false,"mode":"no_reset","start_date":"2026-02-01"}]}
JSON
curl -fsS "${auth[@]}" "${json[@]}" -d @"$tmp/import.json" "$base/api/import/hiddify" | grep -q '"applied":false'
curl -fsS "${auth[@]}" "$base/api/users" | grep -qx '\[\]'
curl -fsS "${auth[@]}" "${json[@]}" -d @"$tmp/import.json" "$base/api/import/hiddify?apply=true" | grep -q '"new":1'
curl -fsS "${auth[@]}" "${json[@]}" -d @"$tmp/import.json" "$base/api/import/hiddify?apply=true" | grep -q '"duplicates_skipped":1'
curl -fsS "${auth[@]}" "$base/api/users" | grep -q '"used_bytes":13421772800'
curl -fsS "${auth[@]}" "${json[@]}" -d '{"name":"Test","tier":"Elite","gb":10,"days":30,"price":100}' "$base/api/plans" | grep -q '"id":1'
printf '%%PDF-test' >"$tmp/receipt.pdf"
curl -fsS "${auth[@]}" -F customer=Buyer -F plan_id=1 -F "receipt=@$tmp/receipt.pdf;type=application/pdf" "$base/api/orders" | grep -q '"id":1'
curl -fsS "${auth[@]}" "${json[@]}" -d '{"approve":true}' "$base/api/orders/1" | grep -q approved_staged
curl -fsS "${auth[@]}" "${json[@]}" -d '{"approve":true}' "$base/api/orders/1" | grep -q '"unchanged":true'
curl -fsS "${auth[@]}" "$base/api/orders/1/receipt" | cmp "$tmp/receipt.pdf" -
curl -fsS "$base/" | grep -q 'IranPro'
echo "HTTP smoke test passed"
