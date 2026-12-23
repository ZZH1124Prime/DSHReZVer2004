"""Injected in controlled.py's temporary fixture, outside the APK."""
quiet=dict(stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,check=True,cwd=tmp)
subprocess.run(['openssl','req','-x509','-nodes','-newkey','rsa:2048','-days','1','-subj','/CN='+domain,
                '-addext','subjectAltName=DNS:'+domain,'-keyout','tls.key','-out','tls.pem'],**quiet)
subprocess.run(['keytool','-importcert','-noprompt','-keystore','local.p12','-storepass','changeit','-alias','qa','-file','tls.pem'],**quiet)
(td/'hosts').write_text('127.0.0.1 localhost '+domain+'\n')
ctx=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
ctx.load_cert_chain(str(td/'tls.pem'),str(td/'tls.key'))
tls.socket=ctx.wrap_socket(tls.socket,server_side=True)
initial_model=owner.rpc("models/catalog",{})["default"]
initial_room=owner.rpc("projections",{"sessionId":sid})["values"]["modelSelection"]["next"]
with_gui=os.getenv('QA_GUI_CRASH')=='1'
if with_gui:owner.rpc('rename',dict(sessionId=sid,title='隔离共用会话'))
def render(mode):
    import signal
    home=td/'test-desktop'
    (home/'run').mkdir(parents=True,exist_ok=True)
    env={k:v for k,v in os.environ.items() if k in ('DISPLAY','WAYLAND_DISPLAY')}
    env.update(HOME=str(home),XDG_RUNTIME_DIR=str(home/'run'),PATH='/usr/bin:/bin',LANG='zh_CN.UTF-8',
               XDG_CONFIG_HOME=str(home/'isolated'),XAUTHORITY=os.environ.get('XAUTHORITY',str(Path.home()/'.Xauthority')))
    if mode=='mobile-close':env['REZ_PANEL_RUNTIME']=str(td/'panel')
    args=[str(release/'electron/electron'),str(root/'tests/authorization/lifecycle.cjs'),str(release),str(home),str(port),mode]
    with subprocess.Popen(args,env=env,cwd=home,stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,text=True) as desktop:
        try:
            desktop.stdin.write(owner.cookie)
            desktop.stdin.close()
            if mode=='mobile-crash':
                for _ in range(240):
                    if (home/'renderer-ready').exists():break
                    assert desktop.poll() is None
                    time.sleep(.05)
                else:raise TimeoutError('No real frame on the shared Host')
                desktop.kill()
                assert desktop.wait(timeout=6)==-signal.SIGKILL
            else:
                exitcode=desktop.wait(timeout=28)
                lines=desktop.stdout.read()
                assert exitcode==0, [s for s in lines.splitlines() if s.startswith('TEST ')]
                assert ('TEST PASS closed shell with original Host' if mode=='mobile-close' else 'TEST PASS reopened with original Host') in lines
                if mode=='mobile-close':
                    pids=json.loads((home/'qa-panels.json').read_text())
                    assert len(set(pids))==3
                    for _ in range(60):
                        if all(not Path('/proc',str(pid)).exists() for pid in pids):break
                        time.sleep(.05)
                    else:raise AssertionError('panel survived tray exit')
                    print('PASS 6 tray actions, 3 real GTK panels reused, alive across hide/restore and all gone on quit')
                if mode=='mobile-reopen':
                    assert 'TEST PASS renderer crash' in lines
                    print('PASS renderer crash, verified local CLI handoff without launching a terminal, authenticated retry')
        finally:
            if desktop.poll() is None:desktop.kill()
    assert proc.poll() is None
    rooms=owner.sessions()
    assert sum(r['sessionId']==sid for r in rooms)==1
    for row in rooms:
        if row['sessionId']!=sid:
            page=owner.rpc('page',dict(address=dict(kind='session',sessionId=row['sessionId']),maxMessages=1))
            assert not any(r['type']=='event' and r['event']['type']=='user/message' for r in page['records'])
    print('PASS',mode,'extra blank sessions',len(rooms)-1)
provider_inputs=[]
prompts=[]
requests=[]
import secrets
old_secret,new_secret=secrets.token_urlsafe(),secrets.token_urlsafe()
import uuid
def ownerDirectory():
    connection=http.client.HTTPConnection('127.0.0.1',port,timeout=5)
    def request(op,args):
        nonce=str(uuid.uuid4())
        method='deviceHub/'+op
        body=json.dumps(dict(type='client-request',rpcId=nonce,method=method,payload=dict(args=args)))
        connection.request('POST','/api/'+method,body,{'Content-Type':'application/json','Cookie':owner.cookie})
        response=connection.getresponse()
        data=json.loads(response.read())
        assert response.status==200 and data['rpcId']==nonce
        if not data['result']['ok']:print('Device error code',data['result'].get('error',{}).get('code'))
        assert data['result']['ok']
        return data['result'].get('value')
    request('reportRecognition',{'source':'browser-profile','evidence':profile})
    return request
cli=runpy.run_path(str(release/'client/dshrezver2004'))
cli['ctl'].STATE=td/'ledger'
cli['ctl'].snapshot=lambda:{'private-entry':{'enabled':True,'approved_host':host}}
from types import SimpleNamespace
cli['directory'](owner)
profile=cli['ctl'].jsonfile(td/'ledger/local-device.json')['profile']
local=ownerDirectory()('list',{})
assert local['currentDeviceId']
initial={d['id'] for d in local['devices']}
def rotate(secret):
    assert cli['phone'](owner,SimpleNamespace(action='password'),secret)=={'done':True}
assert not owner.rpc('rez/mode',dict(action='password-status'))['configured']
rotate(old_secret)
assert owner.rpc('rez/mode',dict(action='password-status'))['configured']
assert owner.rpc('remoteConnection/pairingRequests',{})['requests']==[]
print('PASS authenticated owner set password; no approval queue')
class Relay(http.server.BaseHTTPRequestHandler):
    def log_message(self,*args): pass
    def do_GET(self):
        import socket,select
        assert self.headers['Host']==host and self.headers['Origin']==origin and self.path=='/api/remote.mux'
        assert self.headers['Cookie'].startswith('dsh-remote-')
        with socket.create_connection(('127.0.0.1',port),timeout=6) as upstream:
            raw='GET /api/remote.mux HTTP/1.1\r\n'+''.join(k+': '+v+'\r\n' for k,v in self.headers.items())+'\r\n'
            upstream.sendall(raw.encode('latin1'))
            self.close_connection=True
            while True:
                try:
                    ready=select.select([upstream,self.connection],[],[],8)[0]
                    if not ready:return
                    for s in ready:
                        chunk=s.recv(65536)
                        if not chunk:return
                        (upstream if s==self.connection else self.connection).sendall(chunk)
                except OSError:return
    def do_POST(self):
        assert self.headers['Host']==host
        payload=self.rfile.read(int(self.headers['Content-Length']))
        route=self.path;requests.append(route)
        if route.startswith('/api/'):
            assert (self.headers.get('Cookie') or '').startswith('dsh-remote-')
        else:assert not self.headers.get('Cookie')
        forward={k:self.headers[k] for k in ('Host','Content-Type','Cookie','User-Agent') if k in self.headers}
        c=http.client.HTTPConnection('127.0.0.1',port,timeout=8)
        c.request('POST',route,payload,forward)
        r=c.getresponse(); content=r.read(); c.close()
        if route=='/pairing/request':
            assert r.status==200 and json.loads(content)['status']=='challenge'
        if route=='/pairing/status' and r.status==200:
            assert r.getheader('Set-Cookie')
            # A captured one-time exchange must not issue a second credential.
            replay=http.client.HTTPConnection('127.0.0.1',port,timeout=6)
            try:
                replay.request('POST',route,payload,forward)
                rejected=replay.getresponse();rejected.read()
                assert rejected.status==403 and not rejected.getheader('Set-Cookie')
            finally:replay.close()
        if with_gui and route=='/api/$events/result' and requests.count(route)==1:
            assert r.status==200 and json.loads(content)['result']['ok']
            self.close_connection=True
            return # the actual Host accepted this decision, then the response vanished
        if route=='/api/rez/mode':
            a=json.loads(payload)['payload']['args']
            if a.get('action')=='append' and a.get('profile'):
                secret=a['profile']['secret'].encode()
                assert secret not in content
                provider_inputs.append(secret)
                if json.loads(content)['result']['value']['phase']=='applied':
                    c=http.client.HTTPConnection('127.0.0.1',port,timeout=6)
                    c.request('POST',route,payload,forward)
                    repeated=json.loads(c.getresponse().read())['result']['value'];c.close()
                    assert repeated=={'phase':'applied'}
                    print('PASS repeated provider insert receipt, original settings unchanged',flush=True)
            if a.get('action')=='book':
                assert all(raw not in content for raw in provider_inputs)
                assert not any(field in content for field in (b'apiKeyEnv',b'baseURL',b'secret',b'fixture.invalid'))
            if a.get('value')=='受控会话':
                first=json.loads(content)['result']['value']
                c=http.client.HTTPConnection('127.0.0.1',port,timeout=6)
                c.request('POST',route,payload,forward)
                repeat=json.loads(c.getresponse().read())['result']['value'];c.close()
                assert repeat==first and repeat['phase']=='applied'
                print('PASS repeated request ID returns original result with unchanged cursor',flush=True)
            if a.get('value')=='回执丢失':
                assert json.loads(content)['result']['value']['phase']=='applied'
                self.close_connection=True
                return
        if route=='/api/session/prompt':
            prompts.append(json.loads(payload)['payload']['args']['request']['requestId'])
            if len(prompts)==2:
                assert json.loads(content)['result']['value']['accepted']
                self.close_connection=True
                return # response lost after Host commit
        self.send_response(r.status)
        for k in ('Set-Cookie','Content-Type'):
            if r.getheader(k):self.send_header(k,r.getheader(k))
        self.send_header('Content-Length',str(len(content)));self.end_headers()
        self.wfile.write(content)
tls.RequestHandlerClass=Relay
threading.Thread(target=tls.serve_forever,daemon=True).start()
p=None
try:
    subprocess.run(['java','-Djdk.net.hosts.file='+str(td/'hosts'),'-cp',sys.argv[1],
                    'io.github.dshrezver2004.phone.Smoke',origin,'untrusted'],cwd=tmp,check=True,timeout=10)
    p=subprocess.Popen(['java','-Djavax.net.ssl.trustStore='+str(td/'local.p12'),'-Djavax.net.ssl.trustStorePassword=changeit',
                        '-Djdk.net.hosts.file='+str(td/'hosts'),'-cp',sys.argv[1],'io.github.dshrezver2004.phone.Smoke',origin],
                        cwd=tmp,stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
    p.stdin.write(old_secret+'\n');p.stdin.flush()
    for line in p.stdout:
        print(line.strip(),flush=True)
        if line.strip() in ('UNPERMIT','CONFLICT','CHECK-MODEL','END'):
            items=owner.rpc('rez/mode',dict(action='permissions'))['items']
            assert len(items)==1 and items[0]['sid']==sid
            if line.strip()=='CONFLICT':owner.rpc('rename',dict(sessionId=sid,title='桌面修改'))
            elif line.strip()=='CHECK-MODEL':
                assert owner.rpc('models/catalog',{})['default']==initial_model
                assert owner.rpc('projections',dict(sessionId=sid))['values']['modelSelection']['next']!=initial_room
            elif line.strip()=='UNPERMIT':assert owner.rpc('rez/mode',dict(action='unpermit',device=items[0]['device']))['done']
            else:assert owner.rpc('rez/mode',dict(action='release',sid=sid,id=items[0]['id'],device=items[0]['device']))['done']
            p.stdin.write('done\n');p.stdin.flush()
        if with_gui and line.strip() in ('GUI-CRASH','CLI-DENY','GUI-REOPEN'):
            if line.strip()=='GUI-CRASH':
                assert 'approval' in owner.inspect(sid)['pending']
                render('mobile-crash')
                assert 'approval' in owner.inspect(sid)['pending']
                assert not owner.inspect(sid)['approval_decisions']
                try:owner.submit('send',sid,'must never run','qa-while-pending')
                except Refused as e:assert '会话忙' in str(e)
                else:raise AssertionError('concurrent CLI writer')
                print('PASS Electron killed while awaiting permission; CLI inspection survives, concurrent CLI write blocked')
            elif line.strip()=='CLI-DENY':
                assert [d['outcome'] for d in owner.inspect(sid)['approval_decisions']]==['allowed-once']
                row,=owner.approval(sid)['pending']
                assert row['toolName']=='bash'
                assert owner.approval(sid,row['event'],'rejected')['submitted']
                print('PASS CLI explicitly rejected second request while desktop down')
            else:
                render('reopen' if os.getenv('QA_OLD_RECEIPTS')=='1' else 'mobile-reopen')
                assert [d['outcome'] for d in owner.inspect(sid)['approval_decisions']]==['allowed-once','rejected']
                print('PASS same CLI-authored session rendered after GUI restart; one decision per request')
            p.stdin.write('done\n');p.stdin.flush()
        if line.strip()=='WORKSPACE':
            # Test two existing native workspaces. Pick the older workspace on
            # desktop even though a newer one exists and was visited last.
            source=next(row['cwd'] for row in owner.sessions() if row['sessionId']==sid)
            selected_workspace=owner.rpc('workspace/create',dict(request=dict(path=source)))['workspace']
            extra=td/'alternate';extra.mkdir()
            alternate=owner.rpc('workspace/create',dict(request=dict(path=str(extra))))['workspace']
            owner.rpc('create',dict(sessionId='fixture-other',workspaceId=alternate['workspaceId']))
            selection=Path(env['DSHREZ_DESKTOP_SELECTION'])
            selection.write_text(sid);selection.chmod(0o600)
            p.stdin.write(selected_workspace['workspaceId']+'\n'+alternate['workspaceId']+'\n');p.stdin.flush()
        if line.startswith('CHECK-WORKSPACE '):
            _,first,second=line.strip().split()
            mobile={row['sessionId']:row['cwd'] for row in owner.sessions() if row['sessionId'] in (first,second)}
            roots=[owner.rpc('workspace/create',dict(request=dict(path=path)))['workspace']['sessionIds'] for path in (source,str(extra))]
            print('fixture workspace membership',[(s in roots[0],s in roots[1],mobile.get(s)==source,mobile.get(s)==str(extra)) for s in (first,second)])
            assert first in roots[0] and second in roots[1] and second not in roots[0] and first not in roots[1]
            assert mobile=={first:source,second:str(extra)}
            print('PASS native selected and alternate workspaces, both mobile sessions in expected original directories')
            p.stdin.write('done\n');p.stdin.flush()
        if line.strip()=='CLOSE-SHELL':
            assert os.getenv('QA_LIFETIME')=='1'
            original=owner.rpc('rez/mode',dict(action='permissions'))
            # Drain any in-flight fixture turn before comparing the idle interval.
            # In particular the final assistant chunk can trail the last ACK.
            for _ in range(120):
                turns=[e['type'] for e in events(all_pages=True) if e['type'] in ('turn/start','turn/end')]
                if turns and turns[-1]=='turn/end':break
                time.sleep(.1)
            else:raise AssertionError('fixture did not become idle before testing tray exit')
            previous=owner.rpc('state',dict(sessionId=sid))['cursor']
            # Run the packaged GTK window twice over a private Broadway socket.
            # Inject only the test port, ownership and isolated service metadata.
            base=td/'panel';base.mkdir()
            sandbox=dict(PATH='/usr/bin:/bin',LANG='zh_CN.UTF-8',HOME=str(base),XDG_RUNTIME_DIR=str(base),
                         GDK_BACKEND='broadway',BROADWAY_DISPLAY=':106')
            display=subprocess.Popen(['broadwayd','--unixsocket='+str(base/'test.socket'),':106'],env=sandbox,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,cwd=tmp)
            try:
                time.sleep(.3)
                for _ in range(2):
                    subprocess.run(['dbus-run-session','--','/usr/bin/python3','-I',root/'tests/debian/live-panel.py',release,str(port)],
                      input=owner.cookie.encode(),timeout=7,env=sandbox,**quiet)
                render('mobile-close')
            finally:display.terminate();display.wait(timeout=4)
            cursor=owner.rpc('state',dict(sessionId=sid))['cursor']
            records=owner.rpc('page',dict(address=dict(kind='session',sessionId=sid),maxMessages=80))['records']
            changed=[r['event']['type'] for r in records if r['type']=='event' and r['event']['seq']>previous]
            print('fixture lifecycle sequence',previous,cursor,changed)
            assert cursor>=previous and not set(changed).intersection({'turn/start','turn/end','user/message','approval/decided'})
            assert [d['outcome'] for d in owner.inspect(sid)['approval_decisions']]==['allowed-once','rejected']
            assert owner.rpc('rez/mode',dict(action='permissions'))==original
            p.stdin.write('done\n');p.stdin.flush()
        if line.strip()=='REVOKE':
            ownerRpc=ownerDirectory()
            devices=ownerRpc('list',{})['devices']
            # The real Electron profile also registers as a separate desktop.
            ids=[d['id'] for d in devices if d['id'] not in initial and d['kind']=='phone']
            assert len(ids)==1
            assert cli['directory'](owner,ids[0])['done']
            p.stdin.write('revoked\n'+old_secret+'\n');p.stdin.flush()
        if line.strip()=='ROTATE':
            rotate(new_secret)
            assert not owner.rpc('rez/mode',dict(action='permissions'))['items']
            p.stdin.write('done\n'+old_secret+'\n'+new_secret+'\n');p.stdin.flush()
    assert p.wait(timeout=12)==0
    for file in (td/'startup',td/'home/rez-private-permits.v1.json'):
        assert all(raw not in file.read_bytes() for raw in provider_inputs)
        assert all(secret.encode() not in file.read_bytes() for secret in (old_secret,new_secret))
    print('PASS replay denied; no clear password in Host log or policy')
    assert len(prompts)==len(set(prompts))==6
    messages=[ev['data'] for ev in events() if ev['type']=='user/message' and ev['data'].get('source',{}).get('kind')=='user']
    assert len(messages)==7 and [m['source']['rpcId'] for m in messages[1:]]==prompts
    assert requests.count('/api/$events/result')==(1 if with_gui else 2)
    assert [e['data']['outcome'] for e in events() if e['type']=='approval/decided']==['allowed-once','rejected']
    print('PASS same host/session, 6 explicit prompts only, 2 explicit one-off decisions, no non-loopback traffic')
finally:
    if p is not None and p.poll() is None:p.kill();p.wait()
    tls.shutdown()
