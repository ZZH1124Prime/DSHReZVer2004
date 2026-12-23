"""Fresh, hidden rc.4 Host and Electron. Actual xdg-open points only at an isolated dummy browser."""
from pathlib import Path
import http.client,os,re,runpy,subprocess,tempfile,time,sys
here=Path(__file__).resolve().parent
repo=here.parents[1]
base=Path(sys.argv[1]).resolve()
os.umask(0o077)
def check(mode):
    with tempfile.TemporaryDirectory(prefix='rez-login-') as temp:
        root=Path(temp)
        (root/'xdg/applications').mkdir(parents=True)
        (root/'cfg').mkdir()
        (root/'none').mkdir()
        browser=root/'browser'
        browser.write_text("""#!/usr/bin/python3 -I
import sys,pathlib,urllib.parse
u=urllib.parse.urlsplit(sys.argv[1])
assert u.scheme=='https' and u.netloc=='platform.deepseek.com' and u.path=='/dsh/authorize'
q=urllib.parse.parse_qs(u.query)
assert q['authorize_id']==['synthetic'] and q['theme'][0] in ('light','dark')
with pathlib.Path(__file__).with_name('handoff').open('a') as f:f.write('accepted\\\\n')
""")
        browser.chmod(0o700)
        (root/'xdg/applications/fake.desktop').write_text('[Desktop Entry]\nType=Application\nName=Fixture\nExec='+str(browser)+' %u\nMimeType=x-scheme-handler/https;\n')
        if mode!='missing':(root/'cfg/mimeapps.list').write_text('[Default Applications]\nx-scheme-handler/https=fake.desktop\n')
        plan=runpy.run_path(str(base/'runtime/loader.py'))['load'](base,root)
        env=dict(HOME=temp,DSH_HOME=str(root/'home'),PATH=str(base/'bin')+':/usr/bin:/bin',LANG='zh_CN.UTF-8',DSH_TELEMETRY_DISABLED='1',DSH_TELEMETRY_MODE='DISABLED',QA_LOG=str(root/'egress'),**plan['env'])
        argv=[str(base/'bin/node'),'--import',str(here.parent/'loopback.mjs'),'--import',str(here/'mock.mjs'),str(base/'node_modules/@deepseek-ai/dsh/lib/bin.js'),'web',*[x for p in plan['patches'] for x in ('--patch',p)],'--host','127.0.0.1','--port','0','--no-open',*plan['web']]
        if mode=='lifecycle':
            argv[2]=str(repo/'android/tests/stream-model.mjs')
        with (root/'startup').open('wb') as log:
            proc=subprocess.Popen(argv,cwd=root,env=env,stdout=log,stderr=log)
        try:
            for _ in range(150):
                time.sleep(.1)
                line=(root/'startup').read_text()
                if '?token=' in line:break
                if proc.poll()!=None:raise RuntimeError('Host startup')
            else:raise TimeoutError()
            listing=[s for s in subprocess.check_output(['ss','-Hltpn'],text=True).splitlines() if 'pid='+str(proc.pid)+',' in s]
            assert len(listing)==(2 if mode=='lifecycle' else 1) and all('127.0.0.1:' in s for s in listing)
            found=re.search(r'http://127\.0\.0\.1:(\d+)/\?token=([a-zA-Z0-9_.~%-]+)',line)
            port,token=int(found[1]),found[2]
            assert any(s.split()[3]=='127.0.0.1:'+str(port) for s in listing)
            c=http.client.HTTPConnection('127.0.0.1',port,timeout=4)
            c.request('GET','/?token='+token)
            r=c.getresponse()
            cookie=r.getheader('Set-Cookie')
            assert r.status==303 and 'HttpOnly' in cookie
            c.close()
            if mode=='lifecycle':
                # One CLI-authored room in the same Host used by both renderers.
                cli=runpy.run_path(str(base/'client/dshrezver2004'))['Client'](port,cookie.split(';')[0],root/'qa-client')
                room=cli.submit('new',None,'隔离测试','qa-renderer-session',cwd=root)['session']
                for _ in range(100):
                    time.sleep(.1)
                    if cli.inspect(room)['finish']=='completed':break
                else:raise TimeoutError('Synthetic model failed')
                assert cli.inspect(room)['last_reply']=='本地预览分段一分段二完成'
                cli.rpc('rename',dict(sessionId=room,title='隔离共用会话'))
            client_env={k:v for k,v in os.environ.items() if k in ('DISPLAY','XAUTHORITY','WAYLAND_DISPLAY','XDG_RUNTIME_DIR','LANG')}
            client_env.update(HOME=temp,PATH='/usr/bin:/bin',LANG='zh_CN.UTF-8',XDG_CONFIG_HOME=temp+'/isolated',XAUTHORITY=os.environ.get('XAUTHORITY',str(Path.home()/'.Xauthority')))
            if mode=='lifecycle' and (base/'client/observer.cjs').is_file():
                client_env.update(REZ_FIXTURE_PID=str(proc.pid),XDG_RUNTIME_DIR=temp+'/run')
                (root/'run/dshrezver2004').mkdir(mode=0o700,parents=True)
            run=subprocess.run([str(base/'electron/electron'),str(here/('lifecycle.cjs' if mode in ('lifecycle','recovery','shortcuts') else 'desktop.cjs')),str(base),temp,str(port),mode],env=client_env,cwd=root,input=cookie.split(';')[0],text=True,timeout=28,capture_output=True)
            print('case',mode,'X11 dynamic portal atoms',run.stderr.count('to kAtomsToCache'),'Mesa errors',run.stderr.count('MESA-LOADER'))
            for s in run.stdout.splitlines():
                if s.startswith('TEST '): print(s)
            events=(root/'events').read_text().splitlines() if (root/'events').exists() else []
            print('events',events)
            assert not (root/'egress').exists()
            if run.returncode:raise RuntimeError('Hidden renderer failed '+str(run.returncode))
            if mode=='shortcuts':
                assert 'TEST PASS three trusted clicks and tray dispatch' in run.stdout
                out=repo/'build'/'desktop-shortcuts'
                out.mkdir(exist_ok=True)
                (out/'workspace.png').write_bytes((root/'workspace.png').read_bytes())
            if mode in ('lifecycle','recovery'):
                assert 'TEST PASS close' in run.stdout and not events and proc.poll() is None
                c=http.client.HTTPConnection('127.0.0.1',port,timeout=4)
                c.request('GET','/',headers={'Cookie':cookie.split(';')[0]})
                r=c.getresponse();r.read();c.close();assert r.status==200
                print('PASS same authenticated Host remains reachable after exit')
                if mode=='lifecycle':
                    again=subprocess.run([*run.args[:-1],'reopen'],env=client_env,cwd=root,
                        input=cookie.split(';')[0],text=True,timeout=18,capture_output=True)
                    assert again.returncode==0 and 'TEST PASS reopened with original Host' in again.stdout
                    assert proc.poll() is None and not (root/'egress').exists()
                    assert 'TEST PASS CLI-authored session' in run.stdout and 'TEST PASS CLI-authored session' in again.stdout
                    rows=cli.sessions()
                    assert sum(s['sessionId']==room for s in rows)==1
                    state=cli.inspect(room)
                    print('After reopen rooms',len(rows),'busy',bool(state['busy']),'finish',state['finish'])
                    assert not state['busy'] and state['finish']=='completed'
                    # The desktop may create a blank composer room. Count actual
                    # submissions and replies in every room, not empty drafts.
                    events=[]
                    for row in rows:
                        session=row['sessionId']
                        part=cli.rpc('page',{'address':{'kind':'session','sessionId':session},'maxMessages':32})
                        events.extend(x['event'] for x in part['records'] if x['type']=='event')
                    prompts=[e for e in events if e['type']=='user/message' and e['data'].get('source',{}).get('kind')=='user']
                    replies=[e for e in events if e['type']=='assistant/message']
                    print('After reopen human submissions',len(prompts),'assistant messages',len(replies))
                    assert len(prompts)==len(replies)==1
                    assert prompts[0]['data']['source']['rpcId'].endswith('.qa-renderer-session')
                    print('PASS second Electron process, original isolated Host, CLI room and session cookie')
            if mode=='decorations':assert events==[] and run.stdout.count('TEST PASS')==4
            if mode in ('center','menu'):
                assert events==['init','exchange','callback-302','completion']
                assert (root/'handoff').read_text().count('accepted')==1
                assert run.stdout.count('TEST system xdg-open')==1
            elif mode=='baseline':
                assert events==['init'] and 'blank-denied' in run.stdout
            elif mode=='missing':
                assert events==['init'] and 'xdg-open' not in run.stdout

        finally:
            proc.terminate()
            try:proc.wait(timeout=8)
            except subprocess.TimeoutExpired:proc.kill();proc.wait()
for mode in sys.argv[2:]:check(mode)
