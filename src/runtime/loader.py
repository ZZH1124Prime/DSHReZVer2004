"""Application plug-in contract v1. Operator-supplied JSON contains data only."""
import json,os,re,hashlib
from pathlib import Path
import runpy

def selected_plugin(pid,release):
    if not re.fullmatch('[0-9][a-zA-Z0-9._+-]{1,80}',release):raise ValueError('Invalid source release')
    base=Path.home()/'.local/opt/dshrezver2004'/release
    directory=base/'plugins'/pid
    if base.is_symlink() or directory.resolve()!=directory or base.stat().st_uid!=os.getuid():
        raise ValueError('No matching local plug-in bundle')
    prefix='./plugins/'+pid+'/'
    files={line[66:]:line[:64] for line in (base/'manifest.sha256').read_text().splitlines() if line[66:].startswith(prefix)}
    if prefix+'plugin.json' not in files or prefix+'plugin.py' not in files:raise ValueError('Missing plug-in manifest')
    for file in directory.rglob('*'):
        if file.is_symlink():raise ValueError('Invalid plug-in symlink')
        if file.is_file() and hashlib.sha256(file.read_bytes()).hexdigest()!=files.get('./'+str(file.relative_to(base))):
            raise ValueError('Plug-in file mismatch')
    if not all((base/key).is_file() for key in files):raise ValueError('Incomplete plug-in')
    return directory

def load(root,config,selected=None):
    version=json.loads((root/'node_modules/@deepseek-ai/dsh/package.json').read_text())['version']
    plan={'web':[],'node':[],'patches':[str(root/'runtime/local.patch.yml')],'env':{}}
    for pid in ('private-entry','direct-outbound'):
        folder=selected_plugin(pid,selected[pid]) if selected and pid in selected else root/'plugins'/pid
        spec=json.loads((folder/'plugin.json').read_text())
        if (spec.get('id')!=pid or spec.get('api')!=1 or spec.get('upstream')!=version or
                spec.get('defaultEnabled') is not False):
            raise ValueError('Incompatible plug-in '+pid+' for '+version)
        runpy.run_path(str(folder/'plugin.py'))['configure'](config/(pid+'.json'),folder,plan)
    return plan
