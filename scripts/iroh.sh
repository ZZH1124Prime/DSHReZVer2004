#!/bin/bash
# Reproducible native boundary. No host npm, toolchain changes or prebuilt
# glibc >=2.33 binary. Use the local toolchain if present, or a supplied 1.93.
set -euo pipefail
dir=$PWD/build/p2p
dest=$1/plugins/private-entry
mkdir -p "$dir"
if [[ -x "$dir/cargo/bin/cargo" ]];then
  export PATH="$dir/cargo/bin:$PATH" CARGO_HOME="$dir/cargo" RUSTUP_HOME="$dir/rustup"
fi
src="$dir/iroh-ffi"
if [[ ! -e "$src" ]];then
  git clone --depth 1 --branch v2.0.0 https://github.com/n0-computer/iroh-ffi.git "$src"
fi
test "$(git -C "$src" rev-parse HEAD)" = ea9c213ac66d898a4c650c8ae6194ad2a6ed8ccb
test -z "$(git -C "$src" status --porcelain)"
cmp android/Iroh-MIT.txt "$src/LICENSE-MIT"
rustc --version | grep '^rustc 1[.]93[.]0 '
# A minimal Iroh endpoint with a relay would otherwise also request a
# router port mapping. Use only QUIC address discovery and UDP hole punching.
work=$(mktemp -d "$dir/source.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
git -C "$src" archive HEAD | tar -x -C "$work"
if [[ "$1" == --jvm ]];then
  rust_source="$work/src/endpoint.rs"
  package=iroh-ffi
else
  rust_source="$work/iroh-js/src/endpoint.rs"
  package=number0_iroh
fi
python3 -I - "$rust_source" <<'PYCODE'
from pathlib import Path
import sys
path=Path(sys.argv[1])
s=path.read_text()
needle="self.map(|b| presets::Minimal.apply(b));"
assert s.count(needle)==1
path.write_text(s.replace(needle,"self.map(|b| presets::Minimal.apply(b).portmapper_config(iroh::endpoint::PortmapperConfig::Disabled));"))
PYCODE
(
  cd "$work"
  export CARGO_TARGET_DIR="$src/target"
  nice -n 15 cargo build --locked --profile ci -p "$package" --lib -j 3
)
if [[ "$1" == --jvm ]];then exit 0;fi
install -m 644 "$src/target/ci/libnumber0_iroh.so" "$dest/iroh.node"
strip --strip-unneeded "$dest/iroh.node"
max=$(objdump -T "$dest/iroh.node" | grep -oE 'GLIBC_[0-9.]+' | sort -Vu | tail -1)
dpkg --compare-versions "$(echo "$max" | cut -d_ -f2)" le 2.31
"$1/bin/node" -e "if(!require(process.argv[1]).Endpoint)process.exit(1)" "$dest/iroh.node"
install -m 644 "$src/LICENSE-MIT" "$dest/Iroh-MIT.txt"
printf 'Iroh 2.0.0 N-API, max %s\n' "$max"
