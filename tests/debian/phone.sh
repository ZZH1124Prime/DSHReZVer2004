#!/bin/bash
set -euo pipefail
base="$(realpath "$1")"
out="$(realpath "$2")"
test -e "$out"
export HOME="$(mktemp -d "$out/private.XXXXXX")" GDK_BACKEND=broadway BROADWAY_DISPLAY=:118
unset DISPLAY WAYLAND_DISPLAY DBUS_SESSION_BUS_ADDRESS
export XDG_RUNTIME_DIR="$HOME" XDG_CONFIG_HOME="$HOME/.config"
broadwayd --unixsocket="$HOME/screen.socket" "$BROADWAY_DISPLAY" >"$HOME/server.log" 2>&1 &
daemon=$!
trap 'kill "$daemon" 2>/dev/null || true' EXIT
sleep .4
for style in light dark; do
  for mode in direct phone cli; do
    dbus-run-session -- /usr/bin/python3 -I tests/debian/phone.py "$base" "$out" "$style" "$mode"
  done
done
