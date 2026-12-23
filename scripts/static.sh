#!/bin/bash
# Static validation only: no DSH process, desktop, network or service calls.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/layout.sh
for file in scripts/*.sh; do bash -n "$file"; done
desktop-file-validate src/packaging/*.desktop
python3 - "$stage" <<'PY'
from pathlib import Path
import ast,json,sys,hashlib
stage=Path(sys.argv[1]);mods=stage/'node_modules/@deepseek-ai'
files=[p for d in ('src','scripts','tests') for p in Path(d).rglob('*') if p.is_file() and (p.suffix=='.py' or p.read_bytes().startswith(b'#!/usr/bin/python3'))]
for p in files:
    compile(p.read_bytes(),str(p),'exec')
for p in Path('src/plugins').glob('*/plugin.json'):
    spec=json.loads(p.read_text())
    assert spec['api']==1 and not spec['defaultEnabled'] and spec['upstream']=='0.3.0-rc.4' and p.parent.name==spec['id']
for file,entries in json.loads((stage/'changes.json').read_text()).items():
    assert hashlib.sha256((mods/file).read_bytes()).hexdigest()==entries['sha256'],file
for package,ops in [('api-session-controller','session/list session/state session/prompt session/create session/projections session/page session/cancel'),('api-settings-controller','credentials/describe credentials/set'),('api-workspace-controller','workspace/initializeDefault workspace/create'),('device-hub','deviceHub/list deviceHub/requestLogout'),('client-remote-connection','remoteConnection/status remoteConnection/pairingRequests remoteConnection/decidePairing')]:
    schema=(mods/('dsh-'+package)/'lib/typert.host.js').read_text()
    for op in ops.split():assert ("'"+op+"': {") in schema,op
assert (stage/'node_modules/ws/package.json').is_file()
from struct import unpack
for artwork in ['app-16','app-24','app-32','app-48','app-68','app-128','app-180','app-192','app-256','app-512',
                'tray-16','tray-22','tray-24','tray-32','tray-48']:
    n=int(artwork.split('-')[1])
    data=(stage/'brand'/(artwork+'.png')).read_bytes()
    assert unpack('>II',data[16:24])==(n,n) and data[25]==6
for name,n in [('sidebar',48),('welcome',232)]:
    assert unpack('>II',(stage/'brand'/(name+'.png')).read_bytes()[16:24])==(n,n)
assert (stage/'client/app.png').read_bytes()==(stage/'brand/app-256.png').read_bytes()
assert all('Icon=/opt/dshrezver2004/client/app.png' in p.read_text() for p in (stage/'packaging').glob('*.desktop'))
assert json.loads((mods/'dsh-web-frontend/dist/manifest.webmanifest').read_text())['icons'][0]['src']=='icon-192.png'
assert 'STALE_OR_BUSY' in (mods/'dsh-api-session-controller/lib/index.js').read_text()
assert '127.0.0.1' in Path('src/runtime/host').read_text()
assert not list(Path('src').rglob('*.pyc'))
print('Static checks: Python sources',len(files),'RPC schema, patch hashes, plugin API, desktop entries OK')
PY
for file in src/client/*.cjs src/plugins/*/*.mjs tests/*.mjs tests/*.cjs "$stage/node_modules/@deepseek-ai/dsh-api-session-controller/lib/index.js"; do "$stage/bin/node" --check "$file"; done
if test -f "$stage/ui-theme/theme.css"; then
  for file in dsh-client-ui-{primitives,conversation,sidebar}/lib/client.js dsh-client-remote-connection/lib/index.js; do
    "$stage/bin/node" --check "$stage/node_modules/@deepseek-ai/$file"
  done
fi
