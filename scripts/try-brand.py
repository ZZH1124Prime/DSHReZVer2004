#!/usr/bin/python3 -I
"""Opt-in preview under its own Linux application identity. No production switch."""
import os,subprocess,sys,tempfile,shutil,socket
from pathlib import Path
repo=Path(__file__).resolve().parents[1]
dist=repo/'build/carved-dist'
app='dshrezver2004'
preview='dshrezver2004brand'
port=32284
version='0.3.0-rc.4-z1.5.preview7'
tag='DSHReZVer2004 方刻预览'
os.umask(0o077)
def run(*args,**kwargs):
    return subprocess.run([str(x) for x in args],check=True,**kwargs)
def prepare(base):
    run('sha256sum','--quiet','--check','manifest.sha256',cwd=base)
    assert (base/'VERSION').read_text().strip()==version
    for path in [base/'install-user',*(base/'client').glob('*'),*(base/'runtime').glob('*'),*(base/'packaging').glob('*')]:
        if not path.is_file() or path.suffix=='.png':continue
        src=path.read_text().replace(app,preview).replace('32084',str(port))
        if path.name=='install-user':
            src=src.replace("system('enable',app)","# No login autostart for the separate preview")
            src=src.replace("shortcut=desktop/'DSHReZVer2004.desktop'","shortcut=desktop/'"+tag+".desktop'")
            assert "system('enable'" not in src and '方刻预览.desktop' in src
        if path.name=='host':
            assert src.count('env.update(plan["env"])')==1
            src=src.replace('env.update(plan["env"])','''env.update(plan["env"])
env["QA_LOG"]=str(runtime/"blocked")
cmd[1:1]=["--import",str(root/"runtime/preview-model.mjs")]''')
        if path.suffix=='.desktop':
            src=src.replace('Name=DSHReZVer2004','Name='+tag).replace('StartupWMClass=DSHReZVer2004','StartupWMClass='+preview)
        if path.name=='main.cjs':
            src=src.replace("appendSwitch('class',name)","appendSwitch('class',id)")
        path.write_text(src)
        if app in path.name:path.rename(path.with_name(path.name.replace(app,preview)))
    for file in ('loopback.mjs','preview-model.mjs'):shutil.copyfile(repo/'tests'/file,base/'runtime'/file)
    listing=base/'manifest.sha256'
    with listing.open('wb') as output:
        files=sorted(os.fsencode('./'+str(p.relative_to(base))) for p in base.rglob('*') if p.is_file() and not p.is_symlink() and p!=listing)
        run('xargs','-0','sha256sum',input=b'\0'.join(files)+b'\0',stdout=output,cwd=base)
    run('sha256sum','--quiet','--check','manifest.sha256',cwd=base)
    run('desktop-file-validate',*(base/'packaging').glob('*.desktop'))
    assert "port=32284" in (base/'client/main.cjs').read_text()
    assert "APP='"+preview+"'" in (base/'client/control.py').read_text()
    assert preview in (base/'packaging'/(preview+'.service')).read_text()
    print('独立入口已校验，回环端口',port,flush=True)
def launch():
    if len(sys.argv)!=2 or sys.argv[1] not in ('--check','--open'):raise SystemExit('请指定 --check 或 --open')
    if os.geteuid()==0:raise SystemExit('请使用桌面用户')
    active=Path.home()/'.local/opt'/preview/'current'
    if sys.argv[1]=='--open' and active.exists():
        if active.resolve()!=active.parent/version:raise SystemExit('试用目录已占用，请先检查。')
        run('sha256sum','--quiet','--check','manifest.sha256',cwd=active)
        os.execv(str(active/'client/open'),[str(active/'client/open')])
    run('sha256sum','--check','SHA256SUMS',cwd=dist)
    with tempfile.TemporaryDirectory(prefix='brand-preview-',dir=repo/'build') as tmp:
        run('dpkg-deb','-x',dist/'dshrezver2004_0.3.0~rc.4+z1.5~preview7_amd64.deb',tmp)
        base=Path(tmp)/'opt'/app
        prepare(base)
        if sys.argv[1]=='--check':
            run('/usr/bin/python3','-I',repo/'tests/preview-runtime.py',base)
            return
        with socket.socket() as sock:sock.bind(('127.0.0.1',port))
        if active.is_symlink() or active.parent.exists():raise SystemExit('独立目录已占用，请先检查。')
        run(base/'install-user',cwd=base)
    os.execv(str(active/'client/open'),[str(active/'client/open')])
if __name__=='__main__': launch()
