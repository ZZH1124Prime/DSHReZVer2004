#!/bin/bash
set -euo pipefail
umask 022
cd "$(dirname "$0")/.."
p=$PWD
source scripts/layout.sh
node="$p/build/node-v24.22.3-linux-x64"
python3 -I scripts/upstream.py
test "$("$node/bin/node" --version)" = v24.22.3
printf '%s  %s\n' 4f2b175a6d53a5c617a80dba2676238a0688cef28c6da4eba35c7d844e66fcfb build/node-v24.22.3-linux-x64.tar.xz | sha256sum -c -
cmp "$node/bin/node" <(tar -xJOf build/node-v24.22.3-linux-x64.tar.xz node-v24.22.3-linux-x64/bin/node)
python3 - <<'PY'
import json,os,hashlib,base64
installed=json.load(open('build/clean/node_modules/.package-lock.json'))['packages']
locked=json.load(open('package-lock.json'))['packages']
assert 'node_modules/@deepseek-ai/dsh' in installed
for path,meta in installed.items():
 assert meta['integrity']==locked[path]['integrity'] and meta['version']==locked[path]['version']
 assert json.load(open('build/clean/'+path+'/package.json'))['version']==meta['version'],path
print('Install manifest and lock checked:',len(installed))
PY
mkdir -p "$stage"/{bin,licenses}
test ! -e "$stage/node_modules"
cp -a build/clean/node_modules "$stage/"
cp -a src/. "$stage/"
printf '%s  %s\n' 765b846228245704d7796aaa8621b753cc5bbb9aec8d7ccd32c5fc268aa0348a build/electron-v44.11.5-linux-x64.zip | sha256sum -c -
mkdir "$stage/electron"
unzip -q build/electron-v44.11.5-linux-x64.zip -d "$stage/electron"
test "$(cat "$stage/electron/version")" = '44.11.5'
bash scripts/brand.sh "$stage"
cp package*.json "$stage/"
cp "$node/bin/node" "$stage/bin/"
cp "$node/LICENSE" "$stage/licenses/Node-LICENSE"
cp upstream/{LICENSE,THIRD_PARTY_NOTICES.md,BRAND_GUIDELINES.md,SAFETY.md} "$stage/licenses/"
cc -O2 -Wall -Wextra -Werror -fPIC -shared -I"$node/include/node" src/plugins/direct-outbound/socket.c -o "$stage/plugins/direct-outbound/socket.node"
"$node/bin/node" "$stage/node_modules/@deepseek-ai/dsh-subprocess-local/scripts/ensure-spawn-helper.mjs"
python3 scripts/customize.py "$stage"
printf '%s\n' "$release" > "$stage/VERSION"
for file in "$stage/node_modules/@deepseek-ai/"{dsh-web-deepseek-api,dsh-llm-deepseek,dsh-session-log-deepseek,dsh-plugin-package-inventory-deepseek,dsh-session-telemetry-otel}/lib/index.js; do
 "$stage/bin/node" --check "$file"
done
case "$(printenv DSHREZ_THEME || true)" in
  stone) python3 scripts/theme.py "$stage";;
  ''|upstream) ;;
  *) echo 'Unknown DSHREZ_THEME' >&2;exit 1;;
esac
