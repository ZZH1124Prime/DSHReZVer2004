"""Loopback only. Node uses the production HTTPS/WSS implementation with an injected loopback transport."""
import secrets
quiet=dict(cwd=tmp,check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
subprocess.run(['openssl','req','-x509','-newkey','rsa:2048','-nodes','-days','1','-subj','/CN=fixture.invalid','-addext',
    'subjectAltName=IP:127.0.0.1,IP:::1,DNS:fixture.invalid','-keyout','outer.key','-out','outer.crt'],**quiet)
subprocess.run(['keytool','-importcert','-noprompt','-keystore','outer.p12','-storepass','changeit','-alias','mock','-file','outer.crt'],**quiet)
password=secrets.token_urlsafe()
assert owner.rpc('rez/mode',dict(action='set-password',password=password))['done']
script="""
import {pathToFileURL} from 'node:url'
const {certificate,listener}=await import(pathToFileURL(process.argv[1]))
const identity=certificate('cert')
const srv=listener(identity,{origin:process.argv[2],port:Number(process.argv[3])},s=>s.remoteAddress==='127.0.0.1')
import {readFileSync} from 'node:fs'
import https from 'node:https'
const {rendezvous,outbound}=await import(new URL('relay.mjs',pathToFileURL(process.argv[1])))
const local=listener(identity,{origin:process.argv[2],port:Number(process.argv[3])},()=>true)
await new Promise(done=>local.listen('fixture.sock',done))
await new Promise(done=>srv.listen(Number(process.argv[4]||0),'127.0.0.1',done))
const ca=readFileSync('outer.crt')
const edge=https.createServer({cert:ca,key:readFileSync('outer.key')})
rendezvous(edge,identity.pin.slice(0,32))
await new Promise(done=>edge.listen(Number(process.argv[5]||0),'127.0.0.1',done))
const dest='https://127.0.0.1:'+edge.address().port
let announced=false,latest
// Loopback only. Carry the original encrypted bytes through an IPv6 access
// link at 512 KiB/s per direction, with 90 ms propagation each way. Simulate
// retransmission delay by holding ordered bytes, never damaging TLS records.
import net from 'node:net'
const roaming=process.env.QA_ROAM==='1'
let mobilePort=0,delivered=0,stall=0,loseReceipt=false,rate=524288
if(roaming){
  const mobile=net.createServer(phone=>{
    const gateway=net.connect(edge.address().port,'127.0.0.1')
    function pipe(from,to,count){
      let pending=0,due=0
      from.on('data',chunk=>{
        due=Math.max(due,Date.now()+90)+chunk.length*1000/rate
        if(count&&stall){due+=stall;stall=0}
        pending+=chunk.length
        if(pending>=262144)from.pause()
        setTimeout(()=>{
          pending-=chunk.length
          if(to.destroyed)return
          if(count)delivered+=chunk.length
          if(!to.write(chunk))from.pause()
          else if(pending<131072)from.resume()
        },Math.max(0,due-Date.now()))
      })
      to.on('drain',()=>{if(pending<131072)from.resume()})
      from.on('error',()=>from.destroy())
      from.on('close',()=>to.destroy())
    }
    pipe(phone,gateway,false);pipe(gateway,phone,true)
  })
  await new Promise(done=>mobile.listen(0,'::1',done))
  mobilePort=mobile.address().port
}
srv.on('upgrade',(_,socket)=>{latest=socket})
import {createRequire} from 'node:module'
const {WebSocket}=createRequire(pathToFileURL(process.argv[1]))('ws')
const send=WebSocket.prototype.send
// Verify bounded framing at the real multiplexing boundary using only
// disposable local certificates. No application secrets in these frames.
async function refused(url,options,value){
 await new Promise((resolve,reject)=>{
   const ws=new WebSocket(url,{...options,perMessageDeflate:false})
   let sent=false
   const timer=setTimeout(()=>{ws.terminate();reject(Error('Not closed'))},2500)
   ws.on('open',()=>{sent=true;ws.send(value)})
   ws.on('message',()=>reject(Error('Unexpected acceptance')))
   ws.on('error',reject)
   ws.on('close',()=>{clearTimeout(timer);sent?resolve():reject(Error('No handshake'))})
 })
}
for(const bad of ['{',Buffer.alloc(3),JSON.stringify({v:2,kind:'post',id:'00000000-0000-0000-0000-000000000000'}),'x'.repeat(270337)])
 await refused('wss://127.0.0.1:'+srv.address().port+'/rez/v1',
   {ca:identity.cert,servername:'nearby.home.arpa',headers:{Host:'nearby.home.arpa'}},bad)
for(const bad of ['{',Buffer.alloc(3),'x'.repeat(262145)])
 await refused('wss://127.0.0.1:'+edge.address().port+'/dshrez/v1',{ca},bad)
let hold=false,blackhole=null,late=false,history=""
WebSocket.prototype.send=function(...args){
 if(history&&this._socket===latest&&typeof args[0]==='string'&&args[0].includes('"part":')){
    const m=JSON.parse(args[0])
    if(m.part){
        if(history==='DROP-PAGE'){setTimeout(()=>{if(this.readyState===1)send.apply(this,args)},15000);return}
        if(history==='SLOW-HISTORY'){setTimeout(()=>{if(this.readyState===1)send.apply(this,args)},96);return}
    }
 }
 if(loseReceipt&&typeof args[0]==='string'&&args[0].startsWith('{')&&
       JSON.parse(args[0]).body?.result?.value?.accepted===true){
   loseReceipt=false;this.terminate();return
 }
 if(blackhole&&this._socket===blackhole){
   if(!late&&typeof args[0]==='string'&&JSON.parse(args[0]).item){
     late=true;setTimeout(()=>{if(this.readyState===1)send.apply(this,args)},800)
   }
   return
 }
 if(hold&&this._socket===latest&&typeof args[0]==='string'&&JSON.parse(args[0]).status){
   hold=false
   setTimeout(()=>send.apply(this,args),5500);return
 }
 return send.apply(this,args)
}
process.stdin.on('data',line=>{
 const cmd=String(line).trim()
 if(cmd==='BYTES'){console.log(delivered);delivered=0;return}
 if(['DROP-PAGE','SLOW-HISTORY','END-HISTORY'].includes(cmd))history=cmd==='END-HISTORY'?'':cmd
 else if(cmd==='DROP-ACK')loseReceipt=true
 else if(cmd==='HOLD-ONCE')stall=420
 else if(cmd==='SLOW-PAGE')rate=196608
 else if(cmd==='NORMAL')rate=524288
 else if(cmd==='DELAY')hold=true
 else if(String(line).trim()==='RESUME'){blackhole.resume();blackhole=null}
 else {blackhole=latest;latest.pause()}
 console.log('ready')
})
outbound(dest,identity.pin,'fixture.sock',ok=>{if(ok&&!announced){announced=true;console.log(srv.address().port,identity.pin,edge.address().port,mobilePort)}},{ca})

"""
adapter=release/'plugins/private-entry'
if os.getenv('QA_PRIVATE_RELEASE'):
    # Only disposable, checksum-verified plugin bundles in the test HOME.
    assert root/'build' in Path.home().resolve().parents
    adapter=runpy.run_path(str(release/'runtime/loader.py'))['selected_plugin']('private-entry',os.environ['QA_PRIVATE_RELEASE'])
    assert (adapter/'transport.json').read_bytes()==(release/'plugins/private-entry/transport.json').read_bytes()
    print('Testing an independently selected private adapter against this Host')
link=subprocess.Popen([release/'bin/node','--input-type=module','-e',script,adapter/'nearby.mjs',origin,str(port)],
    cwd=tmp,env=dict(env,QA_ROAM=os.getenv('QA_ROAM','')),stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
runner=None
try:
    bound,pin,relay,mobile=link.stdout.readline().split()
    print('PASS rejected malformed JSON, binary, wrong version and oversized frames on pinned link and relay')
    runner=subprocess.Popen(['java','-Djava.net.preferIPv4Stack='+('true' if mobile=='0' else 'false'),'-Djavax.net.ssl.trustStore='+str(td/'outer.p12'),'-Djavax.net.ssl.trustStorePassword=changeit',
                            '-cp',sys.argv[1],'io.github.dshrezver2004.phone.LinkCheck',bound,pin,relay,mobile],
                            cwd=tmp,stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
    runner.stdin.write(json.dumps(json.loads((adapter/'transport.json').read_text()))+'\n')
    exporter=runpy.run_path(str(release/'client/control.py'))
    cfg=dict(enabled=True,links='relay',private_https_root='https://bridge.fixture.internal')
    meta=owner.rpc('rez/mode',dict(action='password-status'))
    testdata=dict(pin=pin,lan=[dict(address='192.168.99.2'),dict(address='127.0.0.1')],privateField='discard')
    path=td/'test-profile.json'
    exporter['export_connection'](path,cfg,testdata,meta)
    try:
        exporter['export_connection'](path,cfg,testdata,meta)
        raise AssertionError('unexpected overwrite')
    except exporter['Refused']:pass
    raw=path.read_text()
    assert path.stat().st_mode&0o777==0o600 and password not in raw and 'discard' not in raw
    runner.stdin.write(password+'\n'+raw);runner.stdin.flush()
    def usage(pid):
        base=Path('/proc',str(pid))
        stat=(base/'stat').read_text().split(') ')[1].split()
        pss=int(next(s.split()[1] for s in (base/'smaps_rollup').read_text().splitlines() if s.startswith('Pss:')))
        return [round((int(stat[11])+int(stat[12]))*1000/os.sysconf('SC_CLK_TCK')),round(pss/1024,1),len(list((base/'fd').iterdir())),int(stat[17])]
    start=time.monotonic()
    submitted=False
    for line in runner.stdout:
        print(line.strip(),flush=True)
        if line.startswith('PASS verified submission '):submitted=True
        if line.startswith('MEASURE '):
            usage_row=dict(t=round(time.monotonic()-start,2),sample=line.split()[1],
                host=usage(proc.pid),entry=usage(link.pid),jvm=usage(runner.pid),
                files=sum(1 for x in (td/'home').rglob('*') if x.is_file()))
            print('METRICS',json.dumps(usage_row),flush=True)
            runner.stdin.write('done\n');runner.stdin.flush()
        if line.strip()=='BYTES':
            link.stdin.write(line);link.stdin.flush()
            count=int(link.stdout.readline())
            print('WIRE bytes',count)
            if submitted:
                assert 0<count<65536, 'unchanged completed history downloaded during send'
                submitted=False
            runner.stdin.write('done\n');runner.stdin.flush()
        if line.strip() in ('STALL','DELAY','RESUME','HOLD-ONCE','SLOW-PAGE','NORMAL','DROP-ACK','SLOW-HISTORY','DROP-PAGE','END-HISTORY'):
            link.stdin.write(line);link.stdin.flush()
            assert link.stdout.readline().strip()=='ready'
            runner.stdin.write('done\n');runner.stdin.flush()
        if line.strip()=='DESKTOP-MESSAGE':
            assert os.getenv('QA_PARTS')=='1'
            assert owner.submit('send',sid,'电脑端的新问题','desktop-follow-24')['state']=='accepted'
            runner.stdin.write('done\n');runner.stdin.flush()
        if line.strip()=='CRASH':
            assert os.getenv('QA_CRASH')=='1' and owner.rpc('state',dict(sessionId=sid))['running']
            assert proc.pid>1 and proc.poll() is None and Path('/proc',str(proc.pid),'cwd').resolve()==work
            proc.kill();proc.wait(timeout=6)
            runner.stdin.write('done\n');runner.stdin.flush()
        if line.strip()=='CARRIER-OFF':
            assert proc.poll() is not None and link.poll() is None and Path('/proc',str(link.pid),'cwd').resolve()==td
            link.kill();link.wait(timeout=6)
            assert (td/'fixture.sock').is_socket()
            (td/'fixture.sock').unlink()
            runner.stdin.write('done\n');runner.stdin.flush()
        if line.strip()=='RESTORE':
            assert os.getenv('QA_CRASH')=='1' and proc.poll() is not None and link.poll() is not None
            recovered=time.monotonic()
            restarted=argv.copy()
            restarted[restarted.index('--port')+1]=str(port)
            journal=td/'restart'
            with journal.open('wb') as log:
                proc=subprocess.Popen(restarted,cwd=work,env=env,stdout=log,stderr=log)
            for _ in range(150):
                if '?token=' in journal.read_text():break
                assert proc.poll() is None
                time.sleep(.1)
            else:raise TimeoutError()
            auth=runpy.run_path(str(release/'client/open'))['local_login']
            auth.__globals__.update(PORT=port,call=lambda *args:str(proc.pid))
            cookie=auth(journal,str(proc.pid))
            assert cookie and auth(journal,str(proc.pid))==cookie
            owner=cli['Client'](port,cookie.split(';')[0],td/'ledger')
            assert not owner.rpc('state',dict(sessionId=sid))['running']
            assert not any('id' in x for x in owner.rpc('rez/mode',dict(action='permissions'))['items'])
            link=subprocess.Popen([*link.args,bound,relay],cwd=tmp,env=env,stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True)
            assert link.stdout.readline().split()==[bound,pin,relay,mobile]
            assert owner.inspect(sid)['finish']=='interrupted'
            print('PASS same TLS identity and interrupted CLI state after isolated restart ms',round(1000*(time.monotonic()-recovered)))
            runner.stdin.write('done\n');runner.stdin.flush()
        if line.strip()=='REMEMBER-DEVICE':
            initial=owner.rpc('rez/mode',dict(action='permissions'))['items']
            assert len(initial)==1
            keep=initial[0]['device']
            runner.stdin.write('done\n');runner.stdin.flush()
        if line.strip()=='REVOKE-OTHER':
            rows=owner.rpc('rez/mode',dict(action='permissions'))['items']
            assert len(rows)==2 and all(x.get('label')=='Synthetic Phone' for x in rows)
            # Equal labels have no defined ordering, so retain the original identity.
            rows.sort(key=lambda row:row['device']!=keep)
            assert rows[0]['device']==keep
            manager=runpy.run_path(str(release/'client/connections.py'))
            dropped=[]
            class LostReply:
                def rpc(self,method,packet):
                    result=owner.rpc(method,packet)
                    if packet['action']=='revoke' and not dropped:
                        dropped.append(1);raise TimeoutError()
                    return result
            manager['command'].__globals__['connect']=lambda *a:LostReply()
            for action in ['unpermit','revoke','revoke']:
                result=manager['command'](action,rows[-1]['device'])
                assert result['done'] and len(result['remaining'])==(2 if action=='unpermit' else 1)
                assert rows[0] in result['remaining']
            assert dropped
            print('PASS actual panel owner route: unpermit, lost revoke receipt, idempotent revoke and exact readback')
            runner.stdin.write('done\n');runner.stdin.flush()
        if line.strip()=='ROTATE':
            assert owner.rpc('rez/mode',dict(action='set-password',password=secrets.token_urlsafe()))['done']
            runner.stdin.write('done\n');runner.stdin.flush()
    assert runner.wait(timeout=8)==0
    expected=5 if os.getenv('QA_ROAM')=='1' else 2
    if os.getenv('QA_PARTS')=='1':
        expected=2
        parts=[e['data']['content'] for e in events(all_pages=True) if e['type']=='user/message'][-1]
        assert [p['type'] for p in parts]==['text','file','image'],[p['type'] for p in parts]
        assert all('attachment' in p and 'data' not in p for p in parts[1:])
        print('PASS two durable DSH refs, no raw bytes in journal')
    if os.getenv('QA_CRASH')=='1':expected=3 if os.getenv('QA_SOAK') in ('1','30min') else 1
    requests=[e['data']['source']['rpcId'] for e in events(all_pages=True)
              if e['type']=='user/message' and e['data'].get('source',{}).get('kind')=='user']
    assert len(requests)==len(set(requests))==expected+1
    print('PASS',expected,'submissions, no duplicates, no owner or model credentials sent to the adapter')
finally:
    if runner and runner.poll() is None:runner.terminate();runner.wait()
    link.terminate();link.wait()
