"""One pinned source and npm boundary for Android, desktop and offline repacks."""
import base64
import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
VERSION = '0.3.0-rc.4'
TAG = 'dsh-v' + VERSION
COMMIT = '22a53e17f6b4c38096bfa655da76c46f2f9887b3'
SRI = 'sha512-oFCpk2UMNSwwVECCq7HIbOD7zwg7z9CXkaDKXhUd00AdsE7fG6WFd4P32AN+qmO+uwvloK5QqHMReu1823p37Q=='
# Recompute with --reference on a reviewed, fresh npm ci for Linux x64.
BASELINE = '37fbcfde353b52aae68afea1b459a0c8b9f94d66e0d934fa3fad5868a2c2da67'
WEB = '@deepseek-ai/dsh-web-frontend/dist/'
ICONS = {'apple-touch-icon.png':180, 'icon-192.png':192, 'icon-512.png':512,
         'icon-maskable-512.png':512, 'favicon.svg':32, 'favicon-dark.svg':32}
JS = 'api-gateway api-session-controller client-connection client-remote-connection host-authentication-token llm-deepseek plugin-package-inventory-deepseek session-log-deepseek session-telemetry-otel web-deepseek-api'
UI = 'client-remote-connection client-ui-conversation client-ui-layout client-ui-primitives client-ui-settings-account client-ui-sidebar client-ui-workspace'
PATCHES = {'dsh-'+name+'/lib/index.js' for name in JS.split()} | {
    'dsh-'+name+'/lib/client.js' for name in UI.split()} | {'dsh-web-frontend/dist/index.html'}

def read(file):
    return json.loads(file.read_text(encoding='utf-8'))

def sha(file):
    h=hashlib.sha256()
    with file.open('rb') as f:
        for chunk in iter(lambda:f.read(1024*1024), b''):
            h.update(chunk)
    return h.hexdigest()

def source():
    def git(*args):
        return subprocess.check_output(['git','-C',str(ROOT/'upstream'),*args],text=True).strip()
    assert git('rev-parse','HEAD') == COMMIT == git('rev-parse','refs/tags/'+TAG+'^{commit}'), 'Review upstream commit'
    assert not git('status','--porcelain'), 'Dirty upstream checkout'
    assert read(ROOT/'package.json')['dependencies']['@deepseek-ai/dsh']==VERSION
    metadata=read(ROOT/'package-lock.json')['packages']['node_modules/@deepseek-ai/dsh']
    assert metadata['integrity']==SRI and metadata['version']==VERSION, 'Review npm version and digest'

def pruned(name):
    parts=Path(name).parts
    if parts[:2]==('node-pty','prebuilds') and parts[2] in ('win32-x64','win32-arm64','darwin-x64','darwin-arm64','linux-arm64'):
        return True
    return name.endswith(('.js.map','.mjs.map','.cjs.map','.d.ts.map','.d.mts.map','.d.cts.map')) and not any(
        x in part for x in ('inspector','monaco','typescript') for part in parts)

def check_brand(payload):
    brand=payload/'brand'
    web=payload/'node_modules'/WEB
    for name,size in ICONS.items():
        data=(brand/('app-%d.png'%size)).read_bytes()
        if name.endswith('.svg'):
            data=(b'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 32 32"><image width="32" height="32" href="data:image/png;base64,'
                  +base64.b64encode(data)+b'"/></svg>\n')
        assert not (web/name).is_symlink() and (web/name).read_bytes()==data, name
    assert sha(web/'manifest.webmanifest')=='afeb82c7b8feae926cd11e792db13df56a3b6e919bf04cd9bae4bb3423e16bf4'

def check_host(payload):
    # Debian overlays are applied after scripts/static.sh. Check their final targets.
    modules=payload/'node_modules/@deepseek-ai'
    private=payload/'plugins/private-entry'
    for pid in ('private-entry','direct-outbound'):
        folder=payload/'plugins'/pid
        spec=read(folder/'plugin.json')
        assert spec['id']==pid and spec['api']==1 and spec['upstream']==VERSION and spec['defaultEnabled'] is False,pid
        for f in (ROOT/'src/plugins'/pid).iterdir():
            if f.is_file() and not f.name.endswith('.pyc'):
                assert sha(f)==sha(folder/f.name), 'Stale plugin file: '+f.name
    local=payload/'runtime/local.patch.yml'
    assert sha(local)==sha(ROOT/'src/runtime/local.patch.yml'), 'Stale privacy configuration'
    definitions='\n'.join((modules/('dsh-'+m)/'cordis.patch.yml').read_text()
                           for m in ('base','web-app','session-auto-resume'))
    targets=local.read_text()+'\n'+(private/'off.yml').read_text()
    for name in re.findall(r'^- id: (\S+)$',targets,re.M):
        assert re.search(r'^ *- id: '+re.escape(name)+'$',definitions,re.M), 'Missing upstream plugin: '+name
    for pid in ('session-log-deepseek','session-title-llm','plugin-package-inventory-deepseek',
                'desktop-product-telemetry','product-analytics','remote-connection'):
        assert '- id: '+pid+'\n  disabled: true\n' in targets,pid
    assert '- id: session-telemetry-otel\n  config:\n    mode: DISABLED\n' in targets
    contract=read(private/'transport.json')
    assert contract['version']==1 and contract['subscriptions']==['session/follow','$events']
    schema='\n'.join((modules/('dsh-'+m)/'lib/typert.host.js').read_text()
                       for m in ('api-session-controller','device-hub','api-settings-controller','api-workspace-files'))
    for op in set(contract['routes']+['session/follow','session/selectModel','session/rename',
                      'models/catalog','workspaceFiles/stat','workspaceFiles/read'])-{'rez/mode','$events/result'}:
        assert "'"+op+"': {" in schema, 'Review upstream RPC: '+op
    print('PASS final plugin declarations, privacy slots, phone routes and upstream RPCs')

def tree(base,reference=False):
    mods=base/'node_modules'
    locked=read(ROOT/'package-lock.json')['packages']
    installed=read(mods/'.package-lock.json')['packages']
    for name,meta in installed.items():
        assert all(meta[k]==locked[name][k] for k in ('integrity','version')),name
    if not reference:
        assert sha(base/'package-lock.json')==sha(ROOT/'package-lock.json'), 'Stale staged lockfile'
        assert sha(base/'package.json')==sha(ROOT/'package.json'), 'Stale staged package'
        check_host(base)
        check_brand(base)
        edits=read(base/'changes.json')
        assert set(edits)==PATCHES, 'Review patched modules: '+str(sorted(set(edits)^PATCHES))
        for name,entry in edits.items():
            assert sha(mods/'@deepseek-ai'/name)==entry['sha256'],name
    # Aggregate the original npm files, including all link targets and executable bits.
    # Substitute recorded original digests only in the exact reviewed patch set.
    h=hashlib.sha256()
    assets={WEB+k for k in [*ICONS,'manifest.webmanifest']}
    count=pruned_count=0
    for f in sorted(mods.rglob('*')):
        if not f.is_symlink() and f.is_dir():continue
        name=str(f.relative_to(mods))
        if reference and pruned(name):
            pruned_count+=1
            continue
        if name=='.package-lock.json' or name in assets:continue
        if f.is_symlink():
            digest='link '+os.readlink(f)
        elif not reference and name.startswith('@deepseek-ai/') and name[len("@deepseek-ai/"):] in edits:
            digest=edits[name[len("@deepseek-ai/"):]]['upstream_sha256']
        else:
            digest=sha(f)
        h.update(('%s\0%d\0%s\n'%(name, bool(f.lstat().st_mode&0o111), digest)).encode())
        count+=1
    print('npm packages',len(installed),'normalized paths',count,'reference exclusions',pruned_count,'sha256',h.hexdigest())
    if not reference:
        assert h.hexdigest()==BASELINE, 'Unexpected dependency additions, removals, or changes'
        print('PASS',len(edits),'verified module edits,',len(ICONS)+1,'web assets, Linux amd64 dependency tree')

if __name__=='__main__':
    if not __debug__:
        raise SystemExit('Checks require Python assertions')
    args=sys.argv[1:]
    if args==['--tag']:
        print(TAG)
    else:
        source()
        if args==['--reference']:
            tree(ROOT/'build/clean',True)
        elif len(args)==2 and args[0]=='--payload':
            tree(Path(args[1]).resolve(strict=True))
        elif args:
            raise SystemExit('Usage: upstream.py [--tag | --reference | --payload PATH]')
