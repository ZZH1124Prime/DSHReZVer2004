#!/bin/bash
set -euo pipefail
umask 077
if [ "$(id -u)" = 0 ]; then echo '请使用桌面用户安装，不要加 sudo。' >&2; exit 1; fi
[ "$(dpkg --print-architecture)" = amd64 ]
here=$(cd "$(dirname "$0")" && pwd)
if test -d "$here/../dist" && test -f "$here/../dist/SHA256SUMS"; then here=$(cd "$here/../dist" && pwd); fi
cd "$here"
pkg=$(awk '/dshrezver2004_.*_amd64.deb$/ {print $2}' SHA256SUMS)
[[ "$pkg" =~ ^dshrezver2004_[0-9a-z.+~-]+_amd64.deb$ ]]
sha256sum --check --quiet SHA256SUMS
tmp=$(mktemp -d)
trap 'python3 -c "import shutil,sys; shutil.rmtree(sys.argv[1])" "$tmp"' EXIT
dpkg-deb -x "$pkg" "$tmp"
"$tmp/opt/dshrezver2004/install-user"
