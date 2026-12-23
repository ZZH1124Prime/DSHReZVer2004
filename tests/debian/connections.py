"""Run from a package snapshot. Systemd, status, runtime files and devices are isolated."""
from pathlib import Path
import sys,tempfile,os,runpy,json,time
from unittest.mock import patch
with tempfile.TemporaryDirectory() as td:
    root=Path(td);os.environ['HOME']=td;os.environ['XDG_RUNTIME_DIR']=td
    api=runpy.run_path(str(Path(sys.argv[1])/'client/connections.py'))
    cli=api['ctl']
    assert cli.HOME==root
    applied=[];calls=[];s={'MainPID':'109','listener_verified':True,'running_release':cli.ROOT.name,'host':'active'}
    current=cli.configs()
    cli.status=lambda *a,**kw:s
    cli.snapshot=lambda *a:current
    cli.system=lambda op:applied.append(op)
    class Client:
        busy=True
        def sessions(self):return [{'sessionId':'sample','running':self.busy,'agentAvailable':True}]
        def rpc(self,op,args):
            if op=='state':return dict(running=False,queue=[],pendingInput=[])
            calls.append(args['action']);return dict(ready=True)
        def verify_owner(self):pass
    client=Client()
    api['apply_once'].__globals__['connect']=lambda *a:client
    p=api['PHONE'];d=api['DIRECT'];save=api['save']
    with patch('subprocess.Popen',side_effect=lambda *a,**kw:None):
        for blocked,consent in [('https://office.example.com',True),('https://qa.internal/?credential=x',True),('https://qa.internal',False)]:
            try:save(p,current[p],blocked,True,consent);raise AssertionError()
            except cli.Refused:pass
        save(p,current[p],'https://qa.internal',True,True)
        assert not api['apply_once']() and not applied and not calls
        client.busy=False
        assert api['apply_once']() and calls==['maintenance','resume'] and applied==['restart']
        assert api['apply_once']() and len(applied)==1
        try:save(p,current[p],'https://other.internal',True,True);raise AssertionError()
        except cli.Refused:pass
    live={'enabled':True,'interface':'auto'}
    cli.atomic(cli.RUNTIME/'effective.json',{})
    for stage,elapsed,pid,expected in [('bound-tls',0,108,'unverified'),('bound-tls',400000,109,'unverified'),('dns',10,109,'dns'),('bound-tls',10,109,'bound-tls')]:
        cli.atomic(cli.RUNTIME/'outbound.json',dict(interface='lan0',pid=pid,time=int(time.time()*1000)-elapsed,stage=stage))
        assert cli.direct_observation(s,live)['exit']==expected
    assert cli.direct_observation(s,{'enabled':False})['exit']=='unverified'
    plugin=runpy.run_path(str(Path(sys.argv[1])/'plugins/direct-outbound/plugin.py'))
    r=root/'synthetic-routes';g=plugin['resolve'].__globals__
    g.update(ROUTES=r,interfaces=lambda:{'lan0':True,'lan1':True,'lan2':False})
    r.write_text('table\ntun0 00000000 0 0003 0 0 1 00000000\nlan0 00000000 0 0003 0 0 8 00000000\n')
    assert plugin['resolve']('auto')=='lan0'
    r.write_text(r.read_text()+'lan1 00000000 0 0003 0 0 8 00000000\n')
    try:plugin['resolve']('auto');raise AssertionError()
    except ValueError:pass
    assert plugin['resolve']('lan1')=='lan1'
    print('PASS confirmed private origin, stale writer blocked, simulated busy -> idle, single apply, auto/tied/manual NIC, live-only exit evidence')
