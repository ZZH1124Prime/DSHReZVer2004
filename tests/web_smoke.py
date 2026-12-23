"""Exercise the local Web host, durable receipts, crash handling and actual HTTP output."""
import runpy,os,sys,time,uuid,subprocess,threading,shlex,shutil,pathlib,tempfile,json,re,http.client,http.server
from pathlib import Path
project=Path(__file__).resolve().parents[1]
build=project/'build'
release=Path(os.environ.get('QA_RELEASE',build/'pkg/opt/dshrezver2004')).resolve()
raw=build/'clean'
control='--control' in sys.argv
approval='--approval' in sys.argv
bridge='--workspace' in sys.argv
features='--features' in sys.argv
assert sum([approval,bridge,features])<=1 and not (control and (approval or bridge))
started=threading.Event();finish=threading.Event()
prefix=Path(tempfile.mkdtemp(prefix='dshrez-qa-'))
work=prefix/'work';work.mkdir()
home=prefix/'home';home.mkdir()
unit=prefix.name+'.service'
node=release/'bin/node'
base=raw if control else release
trace=[]
class Target(http.server.BaseHTTPRequestHandler):
 def log_message(self,*args): pass
 def send(self,data,ct):
  self.send_response(200);self.send_header('content-type',ct);self.send_header('content-length',str(len(data)));self.end_headers();self.wfile.write(data)
 def do_POST(self):
  b=self.rfile.read(int(self.headers.get('content-length',0)))
  if self.path.startswith('/otlp'):
   trace.append({'kind':'otel'});self.send(b'{}','application/json');return
  data=json.loads(b)
  if features and self.path=='/v1/chat/completions':
   assert self.headers.get('authorization')=='Bearer synthetic-fixture-only'
   assert data['model']=='local-one' and data['stream']
   tags=re.findall(r'Z1 local QA step ([A-Z])',json.dumps(data['messages']))
   turn=tags[-1] if tags and data.get('tools') else 'TITLE'
   if turn!='TITLE':assert len(data['tools'])>5
   trace.append({'kind':'openai','turn':turn,'prior':'OK-O' in json.dumps(data['messages'])})
   def frame(delta,end=None):
    d=dict(id='chatcmpl-qa',object='chat.completion.chunk',created=1,model='local-one',
           choices=[dict(index=0,delta=delta,finish_reason=end)])
    return 'data: '+json.dumps(d)+'\n\n'
   first=frame(dict(role='assistant',content='OK-')).encode()
   last=(frame(dict(content=turn))+frame({},'stop')+'data: [DONE]\n\n').encode()
   self.send_response(200);self.send_header('content-type','text/event-stream')
   self.send_header('content-length',str(len(first)+len(last)));self.end_headers()
   self.wfile.write(first);self.wfile.flush()
   if turn=='X':started.set();finish.wait(12)
   try:self.wfile.write(last)
   except (ConnectionResetError,BrokenPipeError):pass
   return
  if self.path.endswith('/search'):
   trace.append({'kind':'search','fields':sorted(data),'query':data.get('query'),'ori':'ori_question' in data})
   self.send(json.dumps({'results':[{'url':'https://example.org/test','title':'local-fixture','snippet':'QA-RESULT-443','date':None}]}).encode(),'application/json');return
  assert self.path=='/anthropic/v1/messages', self.path
  assert self.headers.get('x-api-key')=='qa-fake-only'
  seq=json.dumps(data['messages'])
  ops=list(re.finditer('Z1 local QA step ([A-Z])',seq))
  turn=ops[-1][1] if ops and data.get('tools') else 'TITLE'
  first=bool(ops and seq.rfind('tool_result')<ops[-1].start())
  tool=first and turn in ['A','B','S']
  name='web_search' if turn=='S' else 'bash'
  params={'queries':['example-only']} if turn=='S' else {'command':'printf '+turn+' >> '+str(work/'marker')+(' && sleep 60' if turn=='B' else ''),'description':'Append a local test marker once'}
  if approval and tool:
   params={'command':'printf QA-SYNTHETIC-OK','description':'Inert terminal output in a temporary QA session','sandbox_permissions':'workspace-write','justification':'Simulate a one-use decision inside a temporary test workspace.'}
  trace.append({'kind':'model','turn':turn,'tool':name if tool else None,'log':'dsh_session_log' in data,'inventory':'dsh_plugin_packages' in data,'id_headers':sorted(k.lower() for k in self.headers if k.lower().startswith('x-deepseek-harness-')),'tool_count':len(data.get('tools',[])),'stream':data.get('stream'),'prior':'OK-A' in seq,'search_ok':'QA-RESULT-443' in seq})
  frames=[
    dict(type='message_start',message=dict(type='message',role='assistant',id='msg_qa',model=data['model'],usage=dict(input_tokens=7,output_tokens=0),content=[])),
    dict(type='content_block_start',index=0,content_block=dict(type='tool_use',id='toolu_'+turn,name=name,input={}) if tool else dict(type='text',text='')),
    dict(type='content_block_delta',index=0,delta=dict(type='input_json_delta',partial_json=json.dumps(params)) if tool else dict(type='text_delta',text='OK-'+turn)),
    dict(type='content_block_stop',index=0),
    dict(type='message_delta',delta=dict(stop_reason='tool_use' if tool else 'end_turn'),usage=dict(output_tokens=4)),
    dict(type='message_stop')]
  wire=''.join('event: '+f['type']+'\ndata: '+json.dumps(f)+'\n\n' for f in frames)
  self.send(wire.encode(),'text/event-stream')
sink=http.server.ThreadingHTTPServer(('127.0.0.1',0),Target)
threading.Thread(target=sink.serve_forever,daemon=True).start()
url='http://127.0.0.1:'+str(sink.server_port)
patch=prefix/'test.yml'
patch.write_text(f"""- id: web
  config:
    searchProvider: deepseek-search-api
    fetchProvider: http
- id: web-deepseek-api
  config:
    searchBaseURL: {url}/v1/tools
    sendOriginalQuestion: true
- id: session-telemetry-otel
  config:
    mode: FEEDBACK_ONLY
    exporter:
      url: {url}/otlp
    batchDelayMillis: 100
    processor:
      scheduledDelayMillis: 200
""")
if features:
 with patch.open("a") as profile:
  profile.write(f"""- id: llm-pi-ai
  config:
    providers:
      rez-local:
        apiKeyEnv: REZ_LOCAL_FAKE_KEY
        api: openai-completions
        baseURL: {url}/v1
        models:
          - id: local-one
            name: Local fixture
            contextWindow: 128000
""")
def cmd(*args):return subprocess.check_output(args,text=True,timeout=18).strip()
def prop(key):return cmd('systemctl','--user','show',unit,'-p',key,'--value')
def run():
  env=dict(PATH=str(node.parent)+':/usr/bin:/bin',LANG='C.UTF-8',HOME=str(home),DSH_HOME=str(home/'dsh'),DEEPSEEK_API_KEY='qa-fake-only',DEEPSEEK_BASE_URL=url+'/anthropic',DSH_SESSION_LOG_ALLOW_CUSTOM_ENDPOINTS='127.0.0.1',DSH_TELEMETRY_OTLP_URL=url+'/otlp',QA_LOG=str(prefix/'blocked'))
  if features:env['REZ_LOCAL_FAKE_KEY']='synthetic-fixture-only'
  if approval:env.update(DSH_PERMISSION_MODE='read-only')
  flags=['--patch',str(patch)]
  if not control:
    env.update(DSH_TELEMETRY_MODE='DISABLED',DSH_TELEMETRY_DISABLED='1')
    flags+=['--patch',str(release/'runtime/local.patch.yml'),'--patch',str(release/'plugins/private-entry/off.yml')]
  launch=['systemd-run','--user','--collect','--unit='+unit,'-p','Type=simple','-p','WorkingDirectory='+str(work),'-p','UMask=0077','-p','Restart=on-failure','-p','RestartSec=4s','-p','KillMode=control-group','-p','RuntimeMaxSec=240','--','/usr/bin/env','-i',*[k+'='+v for k,v in env.items()],'/bin/sh','-c','exec "$@" > '+str(prefix/'web.log')+' 2>&1','qa',str(node),'--import',str(project/'tests/loopback.mjs'),str(base/'node_modules/@deepseek-ai/dsh/lib/bin.js'),'web',*flags,'--host','127.0.0.1','--port','0','--no-open']
  subprocess.run(['script','-eqc','tty && '+shlex.join(launch),'/dev/null'],check=True)
  print('PTY closed. Temp',prefix,'unit',unit)
def request(method,path,body=None,authed=True):
  conn=http.client.HTTPConnection('127.0.0.1',port,timeout=6)
  headers={'content-type':'application/json','cookie':cookie} if authed else {}
  conn.request(method,path,body,headers);res=conn.getresponse();data=res.read();conn.close()
  return res,data
def rpc(name,req):
  rid=str(uuid.uuid4());key='_request' if name=='list' else 'request'
  method=name if '/' in name else 'session/'+name
  res,data=request('POST','/api/'+method,json.dumps(dict(type='client-request',rpcId=rid,method=method,payload={'args':{key:req}})))
  assert res.status==200,(method,res.status)
  msg=json.loads(data);assert msg['rpcId']==rid
  r=msg['result']; assert r.get('ok'),(method,str(r)[:350])
  return r.get('value')
def signin(prev=None):
  global cookie,port
  for i in range(145):
    time.sleep(.12)
    log=prefix/'web.log'
    pid=prop('MainPID')
    if not pid.isdecimal() or int(pid)<2 or pid==prev or not log.is_file():continue
    m=re.search(r'http://127\.0\.0\.1:(\d+)/\?token=([a-zA-Z0-9_~.%-]+)',log.read_text())
    if not m:continue
    port=int(m[1]);assert port>1024 and port not in [3080,32084]
    if 'pid='+pid+',' not in cmd('ss','-Hltpn','sport = :'+str(port)):continue
    res,_=request('GET','/?token='+m[2],authed=False);assert res.status==303,res.status
    cookie=res.getheader('set-cookie').split(';')[0]
    res,b=request('GET','/');assert res.status==200 and b'<html' in b
    print('READY',pid,port,'sessions',len(rpc('list',{})['items']),'restarts',prop('NRestarts'))
    return pid
  raise RuntimeError('Test startup failed')
def events():
  seq=rpc('projections',{'sessionId':sid})['asOfSeq']
  page=rpc('page',{'address':{'kind':'session','sessionId':sid},'throughSeq':seq,'maxMessages':50})
  return [x['event'] for x in page['records'] if x['type']=='event']
def send(step):
  assert rpc('prompt',{'sessionId':sid,'requestId':b_request if step=='B' and not approval else prefix.name+'-'+step,'mode':'queue','content':[{'type':'text','text':'Z1 local QA step '+step}]})['accepted']
def marker():return (work/'marker').read_text() if (work/'marker').exists() else ''
def until(step):
  for i in range(70):
    time.sleep(.16)
    e=events()
    if e and e[-1]['type']=='turn/end' and 'OK-'+step in json.dumps(e):return e
  raise RuntimeError('turn timeout '+str([x['type'] for x in e[-8:]])+' '+str([x['data'].get('reason') for x in e if x['type']=='turn/end'])[:260])
def crash():
  pid=prop('MainPID')
  assert unit.startswith('dshrez-qa-') and prop('WorkingDirectory')==str(work)
  assert Path('/proc/'+pid+'/exe').resolve()==node and Path('/proc/'+pid+'/cwd').resolve()==work
  n=int(prop('NRestarts'));a=time.monotonic()
  subprocess.run(['systemctl','--user','kill','--kill-who=main','--signal=SIGKILL',unit],check=True)
  signin(pid)
  print('Recovered in',round(time.monotonic()-a,2),'seconds')
  assert int(prop('NRestarts'))==n+1
def repeat(step):
  n=len(trace);send(step);time.sleep(1)
  assert len(trace)==n,trace[n:]
  print('No repeated model call after replay',step)
try:
 run();signin()
 if bridge:
  ns=runpy.run_path(str(release/'client/dshrezver2004'))
  cli=ns['Client'](port,cookie,prefix/'cli')
  receipt=cli.submit('new',None,'Z1 local QA step C','qa-workspace-001',cwd=work)
  sid=receipt['session']
  until('C')
  desktop=cli.rpc('workspace/initializeDefault',{})['workspace']
  assert desktop['path']==str(work/'deepseek-harness/default-workspace')
  assert sid in desktop['sessionIds']
  assert cli.submit('new',None,'Z1 local QA step C','qa-workspace-001',cwd=work)['duplicate']
  assert cli.inspect(sid)['last_reply']=='OK-C'
  print('PASS CLI registered in desktop default workspace and deduplicated')
 else:sid=rpc('create',{'cwd':str(work)})['sessionId']
 if features:
  ns=runpy.run_path(str(release/'client/dshrezver2004'))
  cli=ns['Client'](port,cookie,prefix/'cli')
  other=rpc('create',{'cwd':str(work)})['sessionId']
  assert other!=sid
  path='fixture-文本.txt'
  (work/path).write_text('line1\n本地文本\nline3',encoding='utf-8')
  scope={'workspaceFileScopeId':sid,'path':path}
  assert cli.rpc('workspaceFiles/stat',scope)['bytes']==(work/path).stat().st_size
  line=cli.rpc('workspaceFiles/read',dict(scope,range={'offset':2,'limit':1}))
  assert line['text']=='本地文本' and not line['eof']
  try:cli.rpc('workspaceFiles/read',dict(scope,workspaceFileScopeId='missing',range={}))
  except ns['Refused']:pass
  else:raise AssertionError('missing file scope was not refused')
  print('PASS local Unicode workspace file, paged read, invalid scope rejected')
  groups=cli.rpc('models/catalog',{})['groups']
  assert any(g['id']=='rez-local' and any(m['id']=='local-one' for m in g['models']) for g in groups)
  chosen=rpc('selectModel',dict(sessionId=sid,provider='rez-local',model='local-one'))['selected']
  assert chosen['provider']=='rez-local' and chosen['model']=='local-one'
  send('O');until('O')
  send('X');assert started.wait(8)
  assert cli.inspect(sid)['busy']
  original=sid;sid=other
  # A desktop selection also updates the default for an untouched room.
  # Pin this second session explicitly while the first is still streaming.
  alt=rpc('selectModel',dict(sessionId=sid,provider='deepseek-official',model='deepseek-flash'))['selected']
  assert alt['provider']=='deepseek-official'
  send('D');until('D')
  assert cli.inspect(sid)['last_reply']=='OK-D'
  sid=original
  assert cli.inspect(sid)['busy'] and rpc('cancel',{'sessionId':sid})['accepted']
  for _ in range(60):
   time.sleep(.08)
   if not cli.inspect(sid)['busy']:break
  assert not cli.inspect(sid)['busy']
  finish.set()
  send('R');until('R')
  assert cli.inspect(sid)['last_reply']=='OK-R' and cli.inspect(other)['last_reply']=='OK-D'
  calls=[x for x in trace if x['kind']=='openai' and x['turn'] in ('O','X','R')]
  assert [x['turn'] for x in calls]==['O','X','R'] and calls[-1]['prior']
  assert any(x['kind']=='model' and x['turn']=='D' and x['stream'] for x in trace)
  assert not (prefix/'blocked').exists()
  print('PASS two concurrent sessions, OpenAI-compatible and Messages SSE, cancel one while other completes, explicit continuation')
 elif bridge:pass
 elif approval:
  ns=runpy.run_path(str(release/'client/dshrezver2004'))
  cli=ns['Client'](port,cookie,prefix/'cli')
  prev=None
  for letter,decision in [('A','allowed-once'),('B','rejected')]:
   send(letter)
   for i in range(55):
    time.sleep(.1)
    state=cli.rpc('state',{'sessionId':sid})
    if 'approval' in state['pendingInput']:break
   assert 'approval' in state['pendingInput'],[x['type'] for x in events()][-14:]
   row,=cli.approval(sid)['pending']
   event=row['event']
   assert event!=prev and row['toolName']=='bash'
   time.sleep(.4)
   assert 'approval' in cli.rpc('state',{'sessionId':sid})['pendingInput']
   if prev:
    try:cli.approval(sid,prev,'allowed-once')
    except ns['Refused']:pass
    else:raise AssertionError('stale grant accepted')
   assert cli.approval(sid,event,decision)['submitted']
   history=until(letter)
   choices=[e['data']['outcome'] for e in history if e['type']=='approval/decided']
   assert choices[-1]==decision
   prev=event
  assert choices==['allowed-once','rejected'] and not marker()
  print('PASS CLI owner events: no automatic grant, allow once, stale id rejected, new explicit denial')
 else:
  send('A');ev=until('A')
  print('First turn',len(ev),'events, marker',marker())
  assert marker()=='A'
  if not control:
   repeat('A');crash()
   assert 'OK-A' in json.dumps(events())
   repeat('A');assert marker()=='A'
   module=runpy.run_path(str(release/'client/dshrezver2004'))
   Client,Refused=module['Client'],module['Refused']
   cli=Client(port,cookie,prefix/'cli')
   assert cli.rpc('credentials/describe',{'refs':['DEEPSEEK_API_KEY']})['DEEPSEEK_API_KEY']['configured']
   def blocked(submit):
    try:submit()
    except Refused:return
    raise AssertionError('CLI did not fail closed')
   def enter(v,step,checked=False):return cli.submit(v,sid,'Z1 local QA step '+step,'cli-step-'+step,ack=checked,cwd=work)
   assert not cli.inspect(sid)['busy']
   b_request='rez-v1.'+str(cli.inspect(sid)['seq'])+'.cli-step-B'
   assert enter('resume','B',True)['state']=='accepted'
   for k in range(140):
    if marker()=='AB':break
    time.sleep(.05)
   assert marker()=='AB'
   assert [x['type'] for x in events()].count('tool/result')==1
   assert cli.inspect(sid)['busy']
   blocked(lambda:enter('send','X'))
   assert enter('resume','B',True)['duplicate']
   # Same stale observation from a second endpoint must fail at Host admission.
   blocked(lambda:cli.rpc('prompt',{'sessionId':sid,'requestId':b_request+'.other','mode':'queue','content':[{'type':'text','text':'Z1 local QA step X'}]}))
   assert not any(x.get('turn')=='X' for x in trace)
   crash()
   assert 'TOOL_OUTCOME_UNKNOWN' in json.dumps(events())
   cli=Client(port,cookie,prefix/'cli')
   repaired=cli.inspect(sid)
   assert repaired['outcome_unknown'] and repaired['finish']=='interrupted'
   blocked(lambda:enter('send','C'))
   assert enter('resume','B',True)['duplicate']
   repeat('B')
   assert enter('resume','C',True)['state']=='accepted'
   until('C');assert marker()=='AB' and cli.inspect(sid)['last_reply']=='OK-C'
   assert any(x.get('turn')=='C' and x.get('prior') for x in trace)
   print('CLI shared Host, active guard, stale cursor, crash recovery and explicit follow-up passed')
  send('S');ev=until('S')
  print('Search count',sum(x['kind']=='search' for x in trace),'end states',[x['data']['reason']['kind'] for x in ev if x['type']=='turn/end'])
  assert any(x.get('search_ok') for x in trace)
  last=next(x['data']['message']['id'] for x in reversed(ev) if x['type']=='assistant/message')
  rpc('messageFeedback/put',{'sessionId':sid,'messageId':last,'rating':'positive','ifVersion':None})
  for _ in range(150):
   if any(x['kind']=='otel' for x in trace):break
   time.sleep(.1)
  assert any(x['kind']=='otel' for x in trace)==control,'OTLP control failed'
  assert not (prefix/'blocked').exists()
  assert any(x.get('turn')=='TITLE' for x in trace)==control,'background title'
  assert any(x.get('ori') for x in trace)==control
  for item in ('log','inventory','id_headers'):
   assert any(x.get(item) for x in trace)==control,item
  assert any(x['kind']=='model' and x['stream'] and x['tool_count']>5 for x in trace)
  print('PASS', 'positive control' if control else 'modified runtime')
finally:
 finish.set()
 print('Captured',json.dumps(trace[:9]))
 if prop('WorkingDirectory')==str(work):subprocess.run(['systemctl','--user','stop',unit])
 sink.shutdown()
 if sys.exc_info()[0] is None:shutil.rmtree(prefix)
