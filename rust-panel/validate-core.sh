#!/usr/bin/env bash
set -euo pipefail
[[ $# == 1 && -f "$1" ]] || { echo "Usage: $0 xray-staged.json"; exit 1; }
xray run -test -config "$1"
echo "Syntax validated only. No live service was changed."
