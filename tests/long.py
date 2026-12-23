"""Only executed inside android/tests/controlled.py with its temporary HOME."""
from time import monotonic
import uuid, http.client
art=root/'build'/('profile-'+str(rev))/'long'
detail=os.getenv('QA_DETAIL','')
if detail:
    assert re.fullmatch('[a-zA-Z0-9-]{1,36}',detail)
    art=root/'build'/('profile-'+str(rev))/detail
    extra=owner.submit('new',None,'第二个受控会话','android-fixture-second',cwd=work)['session']
    assert extra!=sid
    for _ in range(90):
        time.sleep(.12)
        if owner.inspect(extra)['finish']=='completed':break
    else:raise TimeoutError()
    owner.rpc('rename',dict(sessionId=extra,title='切换参照会话'))
art.mkdir(parents=True,exist_ok=True)
n=int(os.getenv("QA_TURNS","128"))
start=monotonic()
for i in range(n):
    info=owner.rpc('state',dict(sessionId=sid))
    request=dict(sessionId=sid,mode='queue',requestId='rez-v1.'+str(info['cursor'])+'.fixture-'+str(i),content=[dict(type='text',text='历史样例 %04d '%i+'测试滑动。'*12)])
    assert owner.rpc('prompt',request)['accepted']
    for _ in range(300):
        time.sleep(.025)
        info=owner.rpc('state',dict(sessionId=sid))
        if not info['running'] and not info['queue'] and info['cursor']>int(request['requestId'].split('.')[1])+5:break
    else:raise TimeoutError()
    if i%32==0:print('history',i,'elapsed',round(monotonic()-start,1),flush=True)
owner.rpc('rename',dict(sessionId=sid,title='滚动与接管验收'))
# Test-only private ingress loopback adapter. No listening proxy or credential output.
def mobile(path,obj,cookie=None):
    c=http.client.HTTPConnection('127.0.0.1',port,timeout=6)
    headers={'Content-Type':'application/json','Host':host,'User-Agent':'Android Mobile'}
    if cookie:headers['Cookie']=cookie
    c.request('POST',path,json.dumps(obj),headers)
    r=c.getresponse();body=r.read();c.close()
    assert r.status==200,(path,r.status)
    return json.loads(body),r.getheader('Set-Cookie')
import secrets
temporary=secrets.token_urlsafe()
assert owner.rpc('rez/mode',dict(action='set-password',password=temporary))['done']
ticket,_=mobile('/pairing/request',dict(method='password-v1'))
resp,mc=mobile('/pairing/status',dict(method='password-v1',hostId=ticket['hostId'],challenge=ticket['challenge'],password=temporary))
assert resp['status']=='completed'
def phone(method,args,t=None):
    packet={'args':args}
    if t:packet['ticket']=t
    reply,_=mobile('/api/'+method,dict(type='client-request',rpcId=str(uuid.uuid4()),method=method,payload=packet),mc.split(';')[0])
    assert reply['result']['ok']
    return reply['result']['value']
rid=str(uuid.uuid4())
def mode(action):return phone('rez/mode',dict(action=action,sid=sid,id=rid))
cap=phone('rez/mode',{'action':'capabilities'})
assert phone('rez/mode',dict(action='request',sid=sid,id=rid,challenge=cap['challenge']))['phase']=='active'
clientenv={k:v for k,v in os.environ.items() if k in ('DISPLAY','XAUTHORITY','WAYLAND_DISPLAY','XDG_RUNTIME_DIR')}
clientenv.update(HOME=tmp,PATH='/usr/bin:/bin',LANG='zh_CN.UTF-8',XDG_CONFIG_HOME=tmp+'/isolated',XAUTHORITY=os.environ.get('XAUTHORITY',str(Path.home()/'.Xauthority')))
def sample(info):
    byrole={}
    for pid,role in info.pop('roles')+[[proc.pid,'Host']]:
        d=Path('/proc',str(pid))
        try:
            stats=(d/'smaps_rollup').read_text().splitlines()
            data={row.split(':')[0]:int(row.split()[1]) for row in stats if row.startswith(('Pss:','Pss_Anon:','Pss_File:','Pss_Shmem:'))}
            target=byrole.setdefault(role,[0]*4)
            for i,k in enumerate(('Pss','Pss_Anon','Pss_File','Pss_Shmem')):target[i]+=data.get(k,0)
        except OSError:pass
    info['pss']={k:[round(n/1024,1) for n in row] for k,row in byrole.items()}
    info['hostHeap']=[round(n/2**20,1) for n in json.loads((td/'sample.json').read_text())]
    print('SAMPLE',json.dumps(info,separators=(',',':')),flush=True)
if detail:
    clientenv['QA_DETAIL']='1'
    clientenv['QA_FENCE']=env['QA_FENCE']
    clientenv['QA_SWAPS']=str(max(1,min(20,int(os.environ.get('QA_SWAPS','4')))))
    if os.getenv('QA_HIDDEN'):clientenv['QA_HIDDEN']='1'
def usage(pid):
    out=[0]*5
    seen=set()
    def visit(k):
        if k in seen:return
        seen.add(k)
        d=Path('/proc',str(k))
        try:
            stat=(d/'stat').read_text().split(') ')[1].split()
            out[0]+=int(stat[11])+int(stat[12])
            out[3]+=int(stat[17])
            for line in (d/'smaps_rollup').read_text().splitlines():
                field=line.split()[0]
                if field in ['Rss:','Pss:']:out[1 if field=='Rss:' else 2]+=int(line.split()[1])
            out[4]+=1
        except OSError:pass
        try:
            for sub in (d/'task'/str(k)/'children').read_text().split():visit(int(sub))
        except OSError:pass
    visit(pid)
    return [round(1000*out[0]/os.sysconf('SC_CLK_TCK')),round(out[1]/1024,1),round(out[2]/1024,1),out[3],out[4]]
print('profile columns cpu_ms,rss_mib,pss_mib,threads,pids')
print('Host before Electron',usage(proc.pid))
app=subprocess.Popen([str(release/'electron/electron'),str(root/'tests/long.cjs'),str(release),tmp,str(port),str(art)],cwd=work,env=clientenv,text=True,stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL)
try:
    app.stdin.write(owner.cookie);app.stdin.close()
    for line in app.stdout:
        if detail and line.startswith("TEST METRIC "):
            sample(json.loads(line[12:]));continue
        if not line.startswith("TEST "):continue
        print(line.strip(),flush=True)
        if any(line.startswith('TEST '+tag) for tag in ('dom-ready','idle','scroll+frame','stop','return','PASS return')):
            print('Host / Electron',usage(proc.pid),usage(app.pid),flush=True)
        if line.startswith('TEST fence '):
            assert owner.inspect(sid)['busy']
            try:owner.submit('send',sid,'不应提交的合成指令','cli-ui-guard',cwd=work)
            except Refused as reason:
                assert '会话忙' in str(reason)
            else:raise AssertionError('unexpected CLI write to active GUI session')
            print('PASS CLI observes active GUI session and refuses concurrent writer',flush=True)
        if line.strip()=='TEST synced':
            sync=mode('sync')
            assert sync['phase']=='active'
            cursor=sync['seq']
            messages=pages=0
            before=None
            start=monotonic()
            while True:
                request=dict(address=dict(kind='session',sessionId=sid),throughSeq=cursor,maxMessages=24)
                if before is not None:request['beforeSeq']=before
                out=phone('session/page',dict(request=request),rid)
                pages+=1
                messages+=sum(r['event']['type']=='assistant/message' for r in out['records'])
                if not out['hasMore']:break
                after=out['records'][0]['event']['seq']
                assert before is None or after<before
                before=after
            assert messages==n+1,(messages,n)
            print('red pages',pages,'assistant messages',messages,'ms',round((monotonic()-start)*1000),flush=True)
            (td/'sync-ok').touch()
    assert app.wait(timeout=12)==0
    assert owner.inspect(sid)['finish']!='completed'
    print('PASS desktop same session, synthetic history, interrupted exactly once')
finally:
    if app.poll() is None:app.kill();app.wait()
# Kill only the temporary fixture Host with a newly admitted synthetic turn.
# On restart no old permission, login secret or command is copied into the process.
hid=phone('rez/mode',{'action':'capabilities'})['hostId']
last=owner.rpc('state',{'sessionId':sid})
marker='rez-v1.'+str(last['cursor'])+'.restart'
assert owner.rpc('prompt',dict(sessionId=sid,mode='queue',requestId=marker,content=[dict(type='text',text='长答压力 · 合成中断')]))['accepted']
time.sleep(.7)
assert owner.rpc('state',{'sessionId':sid})['running']
proc.kill();proc.wait(timeout=8)
with (td/'restart').open('wb') as log:
    proc=subprocess.Popen(argv,cwd=work,env=env,stdout=log,stderr=log)
for _ in range(150):
    time.sleep(.1)
    token=re.search(r'\?token=([a-zA-Z0-9_.~%-]+)',(td/'restart').read_text())
    if token:break
else:raise TimeoutError()
for item in subprocess.check_output(['ss','-Hltpn'],text=True).splitlines():
    if 'pid='+str(proc.pid)+',' not in item:continue
    assert '127.0.0.1:' in item
    port=int(item.split()[3].split(':')[-1])
    conn=http.client.HTTPConnection('127.0.0.1',port,timeout=3)
    conn.request('GET','/');resp=conn.getresponse();resp.read();conn.close()
    if resp.status==401:break
assert resp.status==401
conn=http.client.HTTPConnection('127.0.0.1',port,timeout=4)
conn.request('GET','/?token='+token[1]);resp=conn.getresponse();resp.read();conn.close()
assert resp.status==303
owner=runpy.run_path(str(release/'client/dshrezver2004'))['Client'](port,resp.getheader('Set-Cookie').split(';')[0],td/'ledger')
time.sleep(.45)
assert not owner.rpc('state',dict(sessionId=sid))['running']
try:owner.submit('send',sid,'不应重放的合成指令','cli-cold-guard',cwd=work)
except Refused:pass
else:raise AssertionError('cold interrupted session resumed without acknowledgement')
assert sum(e['data'].get('source',{}).get('rpcId')==marker for e in events() if e['type']=='user/message')==1
items=owner.rpc('rez/mode',dict(action='permissions'))['items']
assert len(items)==1 and items[0]['device']==cap['deviceId'] and 'id' not in items[0]
assert (td/'home/rez-mobile-host.v1').read_text()==hid
print('PASS isolated Host crash during live turn, stable hostId, cold session, no replay, no grant restored')
