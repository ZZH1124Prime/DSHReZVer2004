"""Run inside an isolated prefix, never using the caller's desktop or user manager."""
import sys,os,runpy
from pathlib import Path
root=Path(sys.argv[1]).resolve()
assert root.name.startswith('dpkg-proof.') and root.parent==Path.cwd()/'build'
home=root/'home/fixture'
assert Path.home()==home
app='dshrezver2004'
base=home/'.local/opt'/app
state=home/'.local/state'/app
files=[home/'.local/share'/app/'home/sessions/synthetic',home/'.config'/app/'private-entry.json',
       state/'test-receipt',home/'.local/share'/app/'home/credential-test',home/'.local/share/applications/dshrezver2004trial.desktop']
revision=int(os.environ['DSHREZ_QA_REVISION'])
first,second=(f'0.3.0-rc.4-z1.5.{v}' for v in (revision,int(os.environ['DSHREZ_QA_NEXT'])))
step=sys.argv[2]
if step=='first':
    for n,p in enumerate(files):
        p.parent.mkdir(parents=True,exist_ok=True);p.write_text('synthetic-'+str(n))
if step!='purge':
    run=runpy.run_path(str(root/'usr/lib/dshrezver2004/launch'))
    assert run['HOME']==home and run['PREFIX']==root
    if step=='first':
        service=run['LOCAL']
        service.parent.mkdir(parents=True,exist_ok=True)
        service.write_text('unknown service')
        try:
            run['prepare']()
            raise AssertionError('unexpected service adopted')
        except run['Conflict']:pass
        assert service.read_text()=='unknown service'
        service.rename(service.with_name('synthetic-unrelated.service'))
    else:
        assert os.readlink(base/'current')==first
        assert (base/first/'runtime/host').is_file()
    assert run['prepare']() and not run['prepare']()
    assert run['WANTS'].resolve()==run['UNIT']
    print('snapshot',step,os.readlink(base/'current'),'user service and repeat activation OK')
for n,p in enumerate(files):assert p.read_text()=='synthetic-'+str(n)
assert os.readlink(base/'current')==(first if step=='first' else second)
if step!='first':assert os.readlink(base/'previous')==first
assert (base/first/'bin/node').is_file()
print('persistent session, credential, config, receipt, trial and old runtime OK',step)
