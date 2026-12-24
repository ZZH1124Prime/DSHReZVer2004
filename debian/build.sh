#!/bin/bash
# Build the apt package from the pinned stone staging tree. No install hooks.
set -euo pipefail
umask 022
cd "$(dirname "$0")/.."
revision=$(cat debian/revision)
[[ "$revision" =~ ^[1-9][0-9]*$ ]]
dest="$PWD/dist/ubuntu"
case "${1:-}" in
  --upgrade-check) revision=$((revision+1)); dest="$PWD/build/debian-upgrade";;
  --prepared|'') ;;
  *) exit 2;;
esac
DSHREZ_THEME=stone
export DSHREZ_THEME
source scripts/layout.sh
app=dshrezver2004
version="0.3.0~rc.4+z1.5-$revision"
release="0.3.0-rc.4-z1.5.$revision"
out="${app}_${version}_amd64.deb"
# Refuse an existing version before npm or staging can move an old tree.
if [[ -e "$dest/$out" || -L "$dest/$out" ]]; then
    echo "Package already exists: $out" >&2
    exit 1
fi
if [[ -z "${1:-}" ]]; then DSHREZ_PREPARE_DEB=1 bash scripts/build.sh; fi
test -f "$stage/manifest.sha256"
cmp "$stage/brand/application.png" src/brand/application.png
cmp "$stage/brand/tray-d.png" src/brand/tray-d.png
(cd "$stage" && sha256sum --quiet -c manifest.sha256)
mkdir -p "$dest"
tree=$(mktemp -d "$PWD/build/ubuntu-root.XXXXXX")
lib="$tree/usr/lib/$app"
runtime="$lib/payload"
mkdir -p "$lib" "$tree"/{DEBIAN,usr/bin,usr/share/applications,usr/lib/systemd/user,usr/share/doc}
cp -a --reflink=auto "$stage" "$runtime"
install -m 644 src/client/{main,preload,authorization,graphics,observer}.cjs "$runtime/client/"
python3 debian/account.py "$runtime"
install -m 755 src/client/{open,panel,dshrezver2004,session} "$runtime/client/"
install -m 644 src/client/{connections.py,appearance.cjs,control.py} "$runtime/client/"
install -m 755 src/runtime/host "$runtime/runtime/"
install -m 644 src/plugins/direct-outbound/{plugin.py,direct.mjs} "$runtime/plugins/direct-outbound/"
python3 debian/visuals.py "$runtime"
python3 debian/modes.py "$runtime"
bash scripts/iroh.sh "$runtime"
python3 debian/decorations.py "$runtime"
python3 -I debian/history.py "$runtime"
for component in sidebar conversation workspace;do
    "$runtime/bin/node" --check "$runtime/node_modules/@deepseek-ai/dsh-client-ui-$component/lib/client.js"
done
for entry in scope attachments posix-state relay link nearby iroh;do "$runtime/bin/node" --check "$runtime/plugins/private-entry/$entry.mjs";done
"$runtime/bin/node" --check "$runtime/client/preload.cjs"
"$runtime/bin/node" --check "$runtime/client/authorization.cjs"
"$runtime/bin/node" --check "$runtime/node_modules/@deepseek-ai/dsh-client-ui-settings-account/lib/client.js"
cp -a "$pkg/usr/share/doc/$app" "$tree/usr/share/doc/"
cp LICENSE "$tree/usr/share/doc/$app/copyright"
install -m 755 debian/launch "$lib/launch"
install -m 644 debian/*.desktop "$tree/usr/share/applications/"
install -m 644 debian/*.service "$tree/usr/lib/systemd/user/"
for name in "$app" "$app-desktop";do ln -s "../lib/$app/launch" "$tree/usr/bin/$name";done
for n in 16 24 32 48 128 256 512;do
    install -D -m644 "$runtime/brand/app-$n.png" "$tree/usr/share/icons/hicolor/${n}x${n}/apps/$app.png"
done
printf '%s\n' "$release" > "$runtime/VERSION"
cp "$runtime/VERSION" "$runtime/deb-managed"
install -m 644 debian/*.desktop "$runtime/packaging/"
# Eliminate the personal installer and its old entry points from the system package.
python3 - "$runtime" <<'PY'
from pathlib import Path
import sys,shutil
base=Path(sys.argv[1])
assert base.name=='payload' and base.parents[3].name.startswith('ubuntu-root.')
(base/'install-user').unlink()
# The amd64 runtime needs no foreign PTYs or their Windows debug databases.
pty=base/'node_modules/node-pty/prebuilds'
assert (pty/'linux-x64/pty.node').is_file()
for platform in ('win32-x64','win32-arm64','darwin-x64','darwin-arm64','linux-arm64'):
    if (pty/platform).is_dir():shutil.rmtree(pty/platform)
# Build-only source maps remain in the pinned build tree, alongside their source.
# Preserve inspector, editor and typescript tooling directories in the distribution.
for f in (base/'node_modules').rglob('*.map'):
    if f.name.endswith(('.js.map','.mjs.map','.cjs.map','.d.ts.map','.d.mts.map','.d.cts.map')) and not any(
        'inspector' in x or 'monaco' in x or 'typescript' in x for x in f.parts):
        f.unlink()
for name in ('dshrezver2004.desktop','dshrezver2004-cli.desktop','dshrezver2004.service'):
    (base/'packaging'/name).unlink()
f=base/'client/open'
s=f.read_text()
a=s.index("    if not (Path.home()/'.config/systemd/user'/SERVICE).is_file():")
b=s.index("    if call('systemctl'",a)
s=s[:a]+"""    if os.geteuid()==0:raise RuntimeError('User service only')
""" +s[b:]
f.write_text(s)
f=base/'client/main.cjs'
s=f.read_text()
assert s.count("app.setDesktopName?.(id+'.desktop')")==1
f.write_text(s.replace("app.setDesktopName?.(id+'.desktop')","app.setDesktopName?.('io.github.dshrezver2004.desktop')"))
PY
"$runtime/bin/node" --check "$runtime/client/main.cjs"
"$runtime/bin/node" tests/authorization/observer.cjs "$runtime"
desktop-file-validate "$tree"/usr/share/applications/*.desktop
python3 -I scripts/upstream.py --payload "$runtime"
(cd "$runtime" && LC_ALL=C find . -type f ! -name manifest.sha256 -print0 | LC_ALL=C sort -z | xargs -0 sha256sum > manifest.sha256)
# Keep each public pathname. Only identical non-executable static files inside
# this one staging tree share storage. No links to the user or another release.
python3 -I debian/static_files.py "$runtime"
sed -e "s/^Version:.*/Version: $version/" -e '/^Installed-Size:/d' \
    -e '/^Depends:/s/$/, python3-gi, gir1.2-gtk-3.0, coreutils, libglib2.0-bin, python3-dbus, openssl/' \
    -e 's/^Recommends: python3-gi, gir1.2-gtk-3.0, /Recommends: /' \
    "$pkg/DEBIAN/control" > "$tree/DEBIAN/control"
printf 'Installed-Size: %s\n' "$(du -sk "$tree/usr"|cut -f1)" >>"$tree/DEBIAN/control"
chmod -R a+rX,go-w "$tree"
test ! -e "$tree/DEBIAN/postinst"
if [[ "${DSHREZ_STAGE_ONLY:-0}" == 1 ]];then
    printf '%s\n' "$tree" >"$PWD/build/ubuntu-tree-$revision"
    exit 0
fi
SOURCE_DATE_EPOCH=$(git -C upstream show -s --format=%ct HEAD) dpkg-deb --root-owner-group -Zxz -z6 --build "$tree" "$dest/.$out.incomplete"
mv "$dest/.$out.incomplete" "$dest/$out"
(cd "$dest" && sha256sum "$out" >"$out.sha256" && sha256sum -c "$out.sha256")
dpkg-deb -f "$dest/$out" Package Version Architecture Installed-Size
printf '%s\n' "$tree" >"$PWD/build/ubuntu-tree-$revision"
