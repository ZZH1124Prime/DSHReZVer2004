#!/bin/bash
# Generate static desktop and web icon sizes from the owner's approved masters.
set -euo pipefail
cd "$(dirname "$0")/.."
stage="$1"
test -f "$stage/node_modules/@deepseek-ai/dsh/package.json"
printf '%s  %s\n' c5605529a1e15ec0327ad6430725e93dd7caaafd5752d4e4dd364cf7c84e3ad5 src/brand/application.png ab7dac8d061e421a21939ca54625acff41f25803bf71816610f3f99637e8babc src/brand/main-welcome.png 54147d5ced6eb5739b9411a38de59d99440afa1bbca51b3aded5aaaddced014e src/brand/main-sidebar.png 55a276d6d2a86971a20bc2c52807db8de4e6a3efe58c4292f26fbb1bf519d1fc src/brand/tray-d.png | sha256sum -c -
for n in 16 24 32 48 68 128 180 192 256 512; do
  gdk-pixbuf-thumbnailer -s "$n" src/brand/application.png "$stage/brand/app-$n.png"
done
for n in 16 22 24 32 48; do
  gdk-pixbuf-thumbnailer -s "$n" src/brand/tray-d.png "$stage/brand/tray-$n.png"
done
cp "$stage/brand/app-256.png" "$stage/client/app.png"
gdk-pixbuf-thumbnailer -s 48 src/brand/main-sidebar.png "$stage/brand/sidebar.png"
gdk-pixbuf-thumbnailer -s 232 src/brand/main-welcome.png "$stage/brand/welcome.png"
web="$stage/node_modules/@deepseek-ai/dsh-web-frontend/dist"
cp "$stage/brand/app-180.png" "$web/apple-touch-icon.png"
cp "$stage/brand/app-192.png" "$web/icon-192.png"
cp "$stage/brand/app-512.png" "$web/icon-512.png"
cp "$stage/brand/app-512.png" "$web/icon-maskable-512.png"
for file in favicon.svg favicon-dark.svg; do
  {
    printf '%s' '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32"><image width="32" height="32" href="data:image/png;base64,'
    base64 -w0 "$stage/brand/app-32.png"
    printf '%s\n' '"/></svg>'
  } > "$web/$file"
done
