"""Run only against a freshly started, isolated Ubuntu -6 payload. No remote device."""
from pathlib import Path
import http.client,os,re,runpy,subprocess,tempfile,time,json,uuid
here=Path(__file__).resolve().parent
repo=here.parents[1]
base=Path((repo/'build/ubuntu-tree-6').read_text().strip())/'usr/lib/dshrezver2004/payload'
assert (base/'VERSION').read_text().strip()=='0.3.0-rc.4-z1.5.6'
os.umask(0o077)
with tempfile.TemporaryDirectory(prefix='rez-task-',dir='/dev/shm') as temp:
    root=Path(temp)
    work=root/'work'
    work.mkdir()
    plan=runpy.run_path(str(base/'runtime/loader.py'))['load'](base,root)
    assert not plan['web'] and any(p.endswith('/private-entry/off.yml') for p in plan['patches'])
    patch=root/'probe.patch.yml'
    patch.write_text(json.dumps([{'insert':[{'id':'rez-task-probe','name':(here/'probe.mjs').as_uri()}]}]))
    env=dict(HOME=temp,DSH_HOME=str(root/'home'),PATH=str(base/'bin')+':/usr/bin:/bin',LANG='zh_CN.UTF-8',
             DSH_PERMISSION_MODE='read-only',DSH_TELEMETRY_DISABLED='1',DSH_TELEMETRY_MODE='DISABLED',
             QA_LOG=str(root/'egress'),REZ_SCOPE_TEST=temp,**plan['env'])
    argv=[str(base/'bin/node'),'--import',str(repo/'android/tests/stream-model.mjs'),
          str(base/'node_modules/@deepseek-ai/dsh/lib/bin.js'),'web',
          *[x for p in [*plan['patches'],str(patch)] for x in ('--patch',p)],'--host','127.0.0.1','--port','0','--no-open']
    with (root/'startup').open('wb') as out:
        proc=subprocess.Popen(argv,cwd=work,env=env,stdout=out,stderr=out)
    try:
        for _ in range(180):
            time.sleep(.1)
            boot=(root/'startup').read_text()
            token=re.search(r'\?token=([a-zA-Z0-9_.~%-]+)',boot)
            if token:break
            if proc.poll() is not None:
                print('boot issue',re.findall(r'(?:\b\w*Error\b|ERR_[A-Z_]+|rez-task-probe|MODULE_NOT_FOUND)',boot)[:10])
                raise RuntimeError('isolated startup')
        assert token and (root/'checks').read_text()=='loaded\n'
        ports=[i.split()[3] for i in subprocess.check_output(['ss','-Hltpn'],text=True).splitlines() if 'pid='+str(proc.pid)+',' in i]
        assert len(ports)==2 and all(s.startswith('127.0.0.1:') for s in ports)
        for listener in ports:
            port=int(listener.rsplit(':',1)[1])
            c=http.client.HTTPConnection('127.0.0.1',port,timeout=4)
            c.request('GET','/');r=c.getresponse();r.read();c.close()
            if r.status==401:break
        assert r.status==401
        c=http.client.HTTPConnection('127.0.0.1',port,timeout=4)
        c.request('GET','/?token='+token[1]);r=c.getresponse();r.read();c.close()
        assert r.status==303
        # Only the trusted test supervisor seeds the session. No token or cookie enters the adapter.
        owner=runpy.run_path(str(base/'client/dshrezver2004'))['Client'](port,r.getheader('Set-Cookie').split(';')[0],root/'ledger')
        def complete(sid):
            for _ in range(95):
                time.sleep(.1)
                state=owner.inspect(sid)
                if not state['busy'] and state['finish']=='completed':return state['seq']
            raise TimeoutError('fixture')
        sid=owner.submit('new',None,'fixture init',uuid.uuid4().hex,cwd=work)['session']
        cursor=complete(sid)
        rid=uuid.uuid4().hex
        (root/'target').write_text(json.dumps(dict(hostId=uuid.uuid4().hex,sessionId=sid,requestId=f'rez-v1.{cursor}.{rid}')))
        for task,key in [('A',rid),('B',uuid.uuid4().hex)]:
            assert owner.submit('send',sid,'fixture '+task,key)['state']=='accepted'
            cursor=complete(sid)
        checks=(root/'checks').read_text().splitlines()
        for line in checks:print(line)
        assert [v.split(':')[0] for v in checks]==['loaded','A','terminal','B','B','terminal']
        page=owner.rpc('page',{'address':{'kind':'session','sessionId':sid},'maxMessages':12})
        events=[v['event'] for v in page['records'] if v['type']=='event']
        assert [e['data']['reason']['kind'] for e in events if e['type']=='turn/end']==['completed']*3
        assert not any(e['type'].startswith('tool/') or e['type']=='approval/decided' for e in events)
        assert not (root/'egress').exists()
        print('PASS rc.4 Host, baseline plus A+B completed, private pairing disabled, no tools, approval decisions or nonlocal connections')
    finally:
        proc.terminate()
        try:proc.wait(timeout=8)
        except subprocess.TimeoutExpired:proc.kill();proc.wait()
