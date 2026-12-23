"""Smoke all four combinations on isolated, ephemeral loopback servers."""
from pathlib import Path
import sys,os,json,tempfile,subprocess,runpy,time,re,http.client,shutil
base=Path(os.environ.get('QA_RELEASE',Path(__file__).resolve().parents[1]/'build/pkg/opt/dshrezver2004')).resolve()
node=base/'bin/node'
project=Path(__file__).resolve().parents[1]
# Optional cross-release run. A fixture home may contain just the verified
# plugin subtrees and manifests. Never select users' installed plugins here.
selections={pid:os.environ[key] for pid,key in [('private-entry','QA_PRIVATE_RELEASE'),('direct-outbound','QA_DIRECT_RELEASE')] if os.getenv(key)}
if selections:assert project/'build' in Path.home().resolve().parents
load=runpy.run_path(str(base/'runtime/loader.py'))['load']
interfaces=sorted(p.name for p in Path('/sys/class/net').iterdir() if (p/'device').exists())
assert interfaces,'physical interface missing'
nic=interfaces[0]
with tempfile.TemporaryDirectory(prefix='dshrez-plugins-') as tmp:
 root=Path(tmp)
 conf=root/'config';conf.mkdir()
 host='fixture.test.internal'
 assert not load(base,conf)['node'] and not load(base,conf)['web']
 (conf/'private-entry.json').write_text(json.dumps({'enabled':True,'private_https_root':'https://public.example.com','approved_host':'public.example.com'}))
 try: load(base,conf)
 except ValueError: pass
 else: raise AssertionError('untrusted origin accepted')
 fake=root/'bad-plugin'
 (fake/'plugins/private-entry').mkdir(parents=True)
 (fake/'node_modules').symlink_to(base/'node_modules')
 (fake/'plugins/private-entry/plugin.json').write_text(json.dumps({'api':2,'upstream':'0.3.0-rc.4','id':'private-entry','defaultEnabled':False}))
 try:load(fake,conf)
 except ValueError:pass
 else: raise AssertionError('incompatible plugin accepted')
 print('Bad interface version and public origin refused')
 for remote,direct in [(False,False),(True,False),(False,True),(True,True),(False,False)]:
  (conf/'private-entry.json').write_text(json.dumps({'enabled':remote,'private_https_root':'https://'+host,'approved_host':host}))
  (conf/'direct-outbound.json').write_text(json.dumps({'enabled':direct,'interface':nic}))
  plan=load(base,conf,selections)
  for pid,version in selections.items():
   prefix=Path.home()/'.local/opt/dshrezver2004'/version/'plugins'/pid
   if pid=='direct-outbound' and direct:assert str(prefix/'direct.mjs') in plan['node']
   if pid=='private-entry' and not remote:assert str(prefix/'off.yml') in plan['patches']
  assert bool(plan['node'])==direct and bool(plan['web'])==remote
  assert len(plan['patches'])==(1 if remote else 2)
  env=dict(HOME=str(root),DSH_HOME=str(root/'home'),PATH=str(base/'bin')+':/usr/bin:/bin',DSH_TELEMETRY_MODE='DISABLED',DSH_TELEMETRY_DISABLED='1',LANG='C.UTF-8',QA_LOG=str(root/'blocked'),**plan['env'])
  argv=[str(node),'--import',str(project/'tests/loopback.mjs'),*plan['node'],str(base/'node_modules/@deepseek-ai/dsh/lib/bin.js'),'web',*[x for p in plan['patches'] for x in ('--patch',p)],'--host','127.0.0.1','--port','0','--no-open',*plan['web']]
  with (root/'startup').open('w') as log:
   proc=subprocess.Popen(argv,env=env,cwd=root,stdout=log,stderr=log)
   try:
    for k in range(120):
     time.sleep(.1)
     if proc.poll()!=None: raise RuntimeError('Web boot failed '+(root/'startup').read_text().split('?token=')[0][-400:])
     line=(root/'startup').read_text()
     if '?token=' in line:break
    else:raise RuntimeError('Timeout')
    if remote: assert ('https://'+host+'/') in line
    pid=str(proc.pid)
    sockets=[line for line in subprocess.check_output(['ss','-Hltpn'],text=True).splitlines() if 'pid='+pid+',' in line]
    assert len(sockets)==1 and '127.0.0.1:' in sockets[0]
    port=int(sockets[0].split()[3].split(':')[-1])
    token=re.search(r'\?token=([a-zA-Z0-9_.~%-]+)',line)[1]
    def status(authority,path):
     c=http.client.HTTPConnection('127.0.0.1',port,timeout=2);c.request('GET',path,headers={'Host':authority});r=c.getresponse();r.read();c.close();return r.status
    assert status('127.0.0.1:'+str(port),'/?token='+token)==303
    assert status('evil.example.org','/api/remote.mux')==403
    allowed=status(host,'/api/remote.mux')
    assert allowed==(401 if remote else 403),(remote,direct,allowed)
    print('private',remote,'direct',direct,'loopback only, chosen Host fence OK')
   finally:
    proc.terminate()
    try:proc.wait(timeout=12)
    except subprocess.TimeoutExpired:proc.kill();proc.wait()
 assert not (root/'blocked').exists()
 test=Path(__file__).resolve().with_name('direct.mjs')
 direct_base=Path.home()/'.local/opt/dshrezver2004'/selections['direct-outbound'] if 'direct-outbound' in selections else base
 subprocess.run([str(node),str(test),str(direct_base/'plugins/direct-outbound')],cwd=root,env=dict(HOME=str(root),PATH='/usr/bin:/bin',DSHREZ_BOUND_INTERFACE=nic),check=True)
