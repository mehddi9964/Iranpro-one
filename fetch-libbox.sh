#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p app/libs
URL=https://github.com/singbox-libbox/libbox-android/releases/download/1.14.11/libbox.aar
SHA=a2b8e49ed9d1ac456dad1f0351fb00b6d0c5fc7472a275838481f21c42c571d2
curl -fL --retry 3 "$URL" -o app/libs/libbox.aar.tmp
echo "$SHA  app/libs/libbox.aar.tmp" | sha256sum -c -
mv app/libs/libbox.aar.tmp app/libs/libbox.aar
