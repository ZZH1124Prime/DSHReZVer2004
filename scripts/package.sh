#!/bin/bash
set -euo pipefail
umask 022
cd "$(dirname "$0")/.."
p=$PWD
source scripts/layout.sh
test "$(cat "$stage/VERSION")" = "$release"
test -f "$stage/changes.json"
mkdir -p "$pkg"/{DEBIAN,usr/share/applications,usr/share/doc/dshrezver2004} "$stage/pnpm" "$dist"
cp -a src/. "$stage/"
cp src/packaging/*.desktop "$pkg/usr/share/applications/"
cp LICENSE NOTICE "$pkg/usr/share/doc/dshrezver2004/"
cp NOTICE "$stage/licenses/"
cp upstream/THIRD_PARTY_NOTICES.md "$pkg/usr/share/doc/dshrezver2004/"
python3 - <<'PY'
import hashlib,base64,pathlib
assert base64.b64encode(hashlib.sha512(pathlib.Path('build/pnpm.tgz').read_bytes()).digest()).decode()=='SEVj0wtMKtJ8tIqpT/KzAtvOvI/2vyiBbCWJiG4UbOf3bzVPO8GkOOb16XaMMCqgpvet2CMpA81M+BQmy8FNng=='
PY
tar -xzf build/pnpm.tgz --strip-components=1 -C "$stage/pnpm"
ln -sfn ../pnpm/bin/pnpm.mjs "$stage/bin/pnpm"
chmod 755 "$stage/pnpm/bin/pnpm.mjs"
cat > "$pkg/DEBIAN/control" <<DEB
Package: dshrezver2004
Version: $debver
Architecture: amd64
Maintainer: DSHReZVer2004 contributors <180728849+ZZH1124Prime@users.noreply.github.com>
Depends: libc6 (>= 2.31), libstdc++6, python3 (>= 3.8), systemd, iproute2, xdg-utils, ca-certificates, libgtk-3-0, libnss3, libasound2, libxss1, libgbm1, libx11-xcb1, libxkbcommon0, libatk-bridge2.0-0, libdrm2, libxcomposite1, libxdamage1, libxfixes3, libxrandr2, libcups2
Recommends: python3-gi, gir1.2-gtk-3.0, google-chrome-stable | chromium-browser | firefox
Section: devel
Priority: optional
Description: DSHReZVer2004 desktop client and per-user local host
 Unofficial Ubuntu 20.04 package based on DeepSeek Harness.
 Runs with an isolated profile and a bundled Node.js executable.
DEB
desktop-file-validate "$pkg"/usr/share/applications/*.desktop
echo "Installed-Size: $(du -sk "$pkg/opt" | cut -f1)" >> "$pkg/DEBIAN/control"
chmod -R a+rX,go-w "$pkg"
chmod 755 "$pkg/DEBIAN"
(cd "$stage" && LC_ALL=C find . -type f ! -name manifest.sha256 -print0 | LC_ALL=C sort -z | xargs -0 sha256sum > manifest.sha256)
# The system builder uses this verified tree and the control template.
# Only the standalone preview path needs a second archive and installer.
if [[ "${DSHREZ_PREPARE_DEB:-0}" == 1 ]]; then exit 0; fi
out="dshrezver2004_${debver}_amd64.deb"
SOURCE_DATE_EPOCH=$(git -C upstream show -s --format=%ct HEAD) dpkg-deb --root-owner-group -Zgzip -z3 --build "$pkg" "$dist/$out"
cp scripts/install.sh "$dist/"
cd "$dist"
sha256sum "$out" > .SHA256SUMS.$$
mv .SHA256SUMS.$$ SHA256SUMS
dpkg-deb -f "$out" Package Version Architecture Installed-Size
ls -lh "$out"
