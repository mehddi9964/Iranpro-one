#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
dest="$(realpath -m "${1:?destination required}")"
archive="$root/third_party/sing-box-dd41fd8.tar.gz"
echo "1d28fdc10a4145876fb20f10f95b9294aaaa76ba17bec76d419731286f4f8f64  $archive" | sha256sum -c -
mkdir -p "$dest"
tar -xzf "$archive" -C "$dest" --strip-components=1
mkdir -p "$dest/protocol/iranprobond"
cp "$root/native-bonding/"*.go "$dest/protocol/iranprobond/"
cp "$root/native-bonding/libbox_status.go.txt" "$dest/experimental/libbox/iranpro_bond.go"
python3 - "$dest" <<'PY'
import pathlib,sys
p=pathlib.Path(sys.argv[1])/'include/registry.go'
s=p.read_text()
a='"github.com/sagernet/sing-box/protocol/group"'
b='group.RegisterURLTest(registry)'
assert s.count(a)==s.count(b)==1
p.write_text(s.replace(a,a+'\n\t"github.com/sagernet/sing-box/protocol/iranprobond"').replace(b,b+'\n\tiranprobond.RegisterOutbound(registry)'))
p=pathlib.Path(sys.argv[1])/'cmd/internal/build_libbox/main.go'
s=p.read_text()
a='func buildAndroidVariant(config AndroidBuildConfig, bindTarget string) {'
assert s.count(a)==1
p.write_text(s.replace(a,a+'\n\tif strings.Contains(config.OutputName, "legacy") { return }'))
PY
