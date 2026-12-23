"""Isolated, offscreen tests. Never starts a registered service or the real tray."""
from pathlib import Path
import http.client,http.server,threading,json,os,re,runpy,subprocess,tempfile,time,sys
repo=Path(__file__).resolve().parents[1]
base=Path(sys.argv[1] if len(sys.argv)>1 else repo/'build/carved-pkg/opt/dshrezver2004').resolve()
art=repo/'build'/os.environ.get('QA_ART','main-proof')
art.mkdir(exist_ok=True)
os.umask(0o077)
assert (base/'ui-theme/theme.css').exists()
node=base/'bin/node'
electron=base/'electron/electron'
if not electron.exists():electron=repo/'build/electron/electron'
load=runpy.run_path(str(base/'runtime/loader.py'))['load']
with tempfile.TemporaryDirectory(prefix='rez-ui-') as temp:
    root=Path(temp)
    host='fixture.test.internal'
    (root/'private-entry.json').write_text(json.dumps({'enabled':True,'private_https_root':'https://'+host,'approved_host':host}))
    plan=load(base,root)
    env=dict(HOME=temp,DSH_HOME=str(root/'home'),PATH=str(base/'bin')+':/usr/bin:/bin',LANG='zh_CN.UTF-8',
             DEEPSEEK_API_KEY='qa-fake-only',DEEPSEEK_BASE_URL='http://127.0.0.1:1/anthropic',DSH_TELEMETRY_DISABLED='1',DSH_TELEMETRY_MODE='DISABLED',QA_LOG=str(root/'egress'),**plan['env'])
    model=None
    if os.environ.get('QA_BUTTONS')=='1':
        class HoldModel(http.server.BaseHTTPRequestHandler):
            def log_message(self,*args):pass
            def do_POST(self):
                if self.headers.get('x-api-key')!='qa-fake-only' or self.path!='/anthropic/v1/messages':
                    self.send_error(403)
                    return
                self.rfile.read(int(self.headers.get('content-length',0)))
                (root/'model-hit').write_text('accepted')
                # Hold the request while the real UI receives the stop action.
                self.connection.settimeout(16)
                try:self.connection.recv(1)
                except OSError:pass
        model=http.server.ThreadingHTTPServer(('127.0.0.1',0),HoldModel)
        threading.Thread(target=model.serve_forever,daemon=True).start()
        env['DEEPSEEK_BASE_URL']='http://127.0.0.1:'+str(model.server_port)+'/anthropic'
    argv=[str(node),'--import',str(repo/'tests/loopback.mjs'),str(base/'node_modules/@deepseek-ai/dsh/lib/bin.js'),'web',
          *[x for p in plan['patches'] for x in ('--patch',p)],'--host','127.0.0.1','--port','0','--no-open',*plan['web']]
    with (root/'startup').open('wb') as log:
        proc=subprocess.Popen(argv,cwd=root,env=env,stdout=log,stderr=log)
    try:
        for _ in range(150):
            time.sleep(.12)
            line=(root/'startup').read_text()
            if '?token=' in line:break
            if proc.poll()!=None:raise RuntimeError('Preview Host did not start')
        else:raise TimeoutError()
        listing=[s for s in subprocess.check_output(['ss','-Hltpn'],text=True).splitlines() if 'pid='+str(proc.pid)+',' in s]
        assert len(listing)==1 and '127.0.0.1:' in listing[0]
        port=int(listing[0].split()[3].split(':')[-1])
        token=re.search(r'\?token=([a-zA-Z0-9_.~%-]+)',line)[1]
        def get(path,headers=None):
            c=http.client.HTTPConnection('127.0.0.1',port,timeout=4)
            c.request('GET',path,headers=headers or {})
            response=c.getresponse()
            data=response.read()
            c.close()
            return response,data
        r,body=get('/',{'Host':host})
        print('Unauthenticated mobile response',r.status,'auth card',b'auth-card' in body,flush=True)
        assert b'auth-card' in body and b'data-rez-theme="stone"' in body
        (root/'pair.html').write_bytes(body)
        r,_=get('/?token='+token)
        cookie=r.getheader('Set-Cookie')
        assert r.status==303 and 'HttpOnly' in cookie
        owner=cookie.split(';')[0]
        r,body=get('/',{'Cookie':owner})
        assert r.status==200 and b'rez-theme' in body
        for index in range(int(os.getenv('QA_REPEATS','1'))):
            run=subprocess.run([str(electron),str(repo/'tests/theme.cjs'),str(base),str(art),temp,str(port)],input=owner,
                 text=True,timeout=40,capture_output=True)
            for s in run.stdout.splitlines():
                if s.startswith('TEST '): print(s)
            if run.returncode:raise RuntimeError('Hidden renderer check failed, code '+str(run.returncode))
        assert not (root/'egress').exists()
    finally:
        if model:
            model.shutdown()
            model.server_close()
        proc.terminate()
        try:proc.wait(timeout=10)
        except subprocess.TimeoutExpired:proc.kill();proc.wait()
