#!/bin/bash
set -euo pipefail
umask 077
cd "$(dirname "$0")/../.."
test "$(id -u)" -ne 0
root=$(mktemp -d "$PWD/build/dpkg-proof.XXXXXX")
printf '%s\n' "$root" > build/dpkg-run.path
db="$root/var/lib/dpkg"
mkdir -p "$db"/{info,updates,parts,triggers} "$root"/{var/log,home/fixture}
export HOME="$root/home/fixture" XDG_CONFIG_HOME="$root/home/fixture/.config" XDG_RUNTIME_DIR="$root/home/fixture/run" LC_ALL=C
mkdir -p "$XDG_RUNTIME_DIR"
unset DBUS_SESSION_BUS_ADDRESS DISPLAY WAYLAND_DISPLAY
touch "$db/available"
revision=$(cat debian/revision)
[[ "$revision" =~ ^[1-9][0-9]*$ ]]
next_dir=build/debian-upgrade
if [[ "$#" -gt 0 ]];then
    [[ "$1" == --from-previous && "$revision" -gt 1 ]]
    export DSHREZ_QA_NEXT="$revision"
    revision=${DSHREZ_QA_FROM:-$((revision-1))}
    [[ "$revision" =~ ^[1-9][0-9]*$ && "$revision" -lt "$DSHREZ_QA_NEXT" ]]
    next_dir=dist/ubuntu
fi
export DSHREZ_QA_REVISION="$revision"
first=$(realpath dist/ubuntu/*-"$revision"_amd64.deb)
export DSHREZ_QA_NEXT=${DSHREZ_QA_NEXT:-$((revision+1))}
second=$(realpath "$next_dir"/*-"$DSHREZ_QA_NEXT"_amd64.deb)
for pkg in "$first" "$second";do
    (cd "$(dirname "$pkg")" && sha256sum -c "$(basename "$pkg").sha256")
done
deps=$(for pkg in "$first" "$second";do dpkg-deb -f "$pkg" Depends;done | sed -e 's/ ([^)]*)//g' -e 's/,/ /g'|tr ' ' '\n'|sort -u)
# Seed only dependency status records from the running Ubuntu release, not packages or scripts.
dpkg-query -W -f='Package: ${Package}\nStatus: ${Status}\nArchitecture: ${Architecture}\nVersion: ${Version}\nMaintainer: QA <qa@example.invalid>\nDescription: Local dependency metadata\n\n' $deps | awk -v RS='' '/Architecture: (amd64|all)/ { print $0; print "" }' >"$db/status"
awk '/^Package: / {print $2}' "$db/status" | while read -r dep;do
    touch "$db/info/$dep.list"
done
dpkg_local() { /usr/bin/dpkg --root="$root" --admindir="$db" --log="$root/var/log/dpkg.log" --force-not-root --no-triggers "$@"; }
install_check() {
    file="$1"
    test "$(dpkg-deb --ctrl-tarfile "$file" | tar -tf - | sort | tr '\n' '|')" = './|./control|'
    dpkg_local -i "$file"
    test "$(dpkg-query --admindir="$db" -W -f='${Status}' dshrezver2004)" = 'install ok installed'
    cmp "$root/usr/share/applications/io.github.dshrezver2004.desktop" debian/io.github.dshrezver2004.desktop
    desktop-file-validate "$root/usr/share/applications/io.github.dshrezver2004.desktop"
    test -x "$root/usr/bin/dshrezver2004-desktop"
    test -x "$root/usr/bin/dshrezver2004"
    "$root/usr/bin/dshrezver2004" --version
    cmp "$root/usr/lib/systemd/user/dshrezver2004.service" debian/dshrezver2004.service
    for n in 16 24 32 48 128 256 512;do cmp "$root/usr/lib/dshrezver2004/payload/brand/app-$n.png" "$root/usr/share/icons/hicolor/${n}x${n}/apps/dshrezver2004.png";done
}
install_check "$first"
echo 'first dpkg install OK'
/usr/bin/python3 -I tests/debian/adopt.py "$root" first
install_check "$second"
/usr/bin/python3 -I tests/debian/adopt.py "$root" upgrade
dpkg_local --purge dshrezver2004
test ! -e "$root/usr/bin/dshrezver2004"
test ! -e "$root/usr/share/applications/io.github.dshrezver2004.desktop"
/usr/bin/python3 -I tests/debian/adopt.py "$root" purge
echo 'isolated dpkg install, upgrade and purge passed'
