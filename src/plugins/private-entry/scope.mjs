// Private-entry v2, pinned to rc.4. The signed pairing cookie is only an
// admission identity. No owner token, unrestricted invocation or forwarding.
import {AsyncLocalStorage} from 'node:async_hooks'
import {randomUUID,createHash,randomBytes,scrypt,timingSafeEqual} from 'node:crypto'
import fs from 'node:fs'
import path from 'node:path'
import {hostname} from 'node:os'
import {publish,readPrivate} from './posix-state.mjs'
import {Admission,Capacity,policy as limits} from './admission.mjs'
import {book,append,eligible} from './providers.mjs'
import * as uploads from './attachments.mjs'
const admission=new Admission()
export function ready(){return Boolean(directory().epoch)}
let identity
function hostId(){
  if(!identity){
    const file=path.join(process.env.DSH_HOME,'rez-mobile-host.v1')
    let id
    try{id=readPrivate(file,36).toString()}
    catch(e){
      if(e.code!=='ENOENT')throw e
      publish(file,randomUUID())
      id=readPrivate(file,36).toString()
    }
    requireThat(uuid(id))
    identity=id
  }
  return identity
}
// QUIC is a transport, never a second login authority. A device binds its
// public transport key through an existing verified private session only.
let transport,review=()=>{}
export function advertiseP2p(info,revalidate){
  transport=info;review=revalidate||(()=>{})
}
export function p2pMember(key){
  if(!transport||!key)return
  for(const [id,row] of directory().entries)if(row.quic===key&&row.login)return {id,login:row.login}
}
function capabilities(d){
  const canTakeover=permitted(d.device)
  if(canTakeover&&!d.challenge)d.challenge=randomUUID()
  return {hostId:hostId(),hostName:hostname().split('.')[0].slice(0,64),deviceId:d.device,version:2,maxDevices:limits.devices,retries:limits.retries,features:[...(transport?['p2p-v1']:[]),'quality-v1','completion-v1','search-v1','summary-v1','attachments-v1','installation-v1','password-v1','chat','chat.create','workspace-v1','page','history-v1','follow','approval.once','approval.receipt','takeover.device','providers-v1','model','title'],
    ...(transport?{p2p:{...transport,client:directory().entries.get(d.device)?.quic||''}}:{}),
    ...(process.env.DSHREZ_LINKS?{transport:{version:1,mode:process.env.DSHREZ_LINKS}}:{}),
    ...(process.env.DSHREZ_RELAY?{relay:process.env.DSHREZ_RELAY}:{}),
    canTakeover,challenge:canTakeover?d.challenge:undefined}
}
const phones=new WeakMap(), local=new WeakSet(), devices=new Map(), inCall=new AsyncLocalStorage()
const uuid=x=>typeof x==='string'&&/^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(x)
const validId=x=>typeof x==='string'&&/^[\w.-]{1,160}$/.test(x)
const integer=x=>Number.isSafeInteger(x)&&x>=-1
const shape=(v,...keys)=>v&&Object.getPrototypeOf(v)===Object.prototype&&Object.keys(v).length===keys.length&&keys.every(k=>Object.hasOwn(v,k))
function requireThat(ok){if(!ok)throw new Error('private admission refused')}
const ok=value=>({ok:true,value})
const denied=()=>({ok:false,error:{code:'gateway/interactions-forbidden',message:'Private action unavailable',details:{}}})
const routes=new Set(JSON.parse(fs.readFileSync(new URL('transport.json',import.meta.url))).routes)
export const mobile=peer=>phones.has(peer)
export const desktop=peer=>local.add(peer)
export function allowed(r){
  const path=new URL(r.url).pathname
  return r.transport==='upgrade'?path==='/api/remote.mux':
    r.method==='POST'&&path.startsWith('/api/')&&routes.has(path.slice(5))&&Number(r.headers['content-length']??0)<=262144
}
function closeStreams(d){
  for(const l of d.connections)for(const socket of l.upgrades.keys())socket.destroy()
  d.streams.clear()
}
function end(d){
  d.challenge=null
  clearTimeout(d.timer)
  d.grant=null
  closeStreams(d)
}
export function revoke(fingerprint){
  const d=devices.get(fingerprint)
  if(!d)return
  devices.delete(fingerprint)
  d.revoked=true;uploads.discard(d);admission.detach(d);end(d);d.receipts.clear()
}
export function pair(login){
  const key=login.fingerprint
  let d=devices.get(key)
  if(!d){
    for(const [id,x] of devices)if(!x.connections.size&&!x.grant&&Date.now()-x.last>900000)revoke(id)
    requireThat(devices.size<512)
    d={visible:new Set(),issued:new Set(),connections:new Set(),streams:new Map(),receipts:new Map(),counter:0,opens:0,reset:0,last:Date.now(),grants:0,window:0}
    requireThat(uuid(login.device.id))
    d.device=login.device.id;d.login=key
    devices.set(key,d)
  }
  requireThat(d.device===login.device.id)
  if(uuid(login.device.lastKnownDeviceId))identify(login.fingerprint,login.device.lastKnownDeviceId)
  phones.set(login.peer,d);d.connections.add(login)
  login.peer.signal.addEventListener('abort',()=>{d.connections.delete(login);if(!d.connections.size)admission.detach(d)},{once:true})
}
function current(d){
  const g=d.grant
  if(g&&(Date.now()>=g.expires||Date.now()>=g.presentUntil))end(d)
  return d.grant
}
function clock(d){
  clearTimeout(d.timer)
  const g=d.grant
  if(g)d.timer=setTimeout(()=>{if(current(d))clock(d)},Math.max(10,Math.min(g.expires,g.presentUntil)-Date.now())).unref()
}
function limit(d,stream=false){
  const t=d.last=Date.now()
  if(t>d.reset){d.counter=0;d.opens=0;d.reset=t+10000}
  requireThat(!d.revoked&&++d.counter<=400&&(!stream||++d.opens<=28))
}
function active(d,sid,id){
  const g=current(d)
  return !d.revoked&&g?.accepted&&g.sid===sid&&g.id===id
}
// Final synchronous checks run immediately adjacent to rc.4's mutations.
export function guard(agent,setting=false){
  requireThat(Date.now()>=maintenanceUntil)
  const op=inCall.getStore()
  if(!op)return false
  requireThat(!op.signal.aborted&&!op.peer.signal.aborted&&op.sid===String(agent.id))
  if(op.console)requireThat(setting&&local.has(op.peer)&&op.peer.principal.kind==='owner'&&
      ![...devices.values()].some(d=>current(d)?.sid===op.sid))
  else requireThat(!op.d.revoked)
  if(op.id)requireThat(active(op.d,op.sid,op.id))
  if(setting)requireThat((op.console||op.id)&&Date.now()<op.until&&agent.status==='idle'&&
    agent.session.seq-1===op.seq&&!agent.inbox.nextTurn.length&&!agent.inbox.nextStep.length)
  return true
}
function event(e){
  const {type,seq,data}=e
  let safe={}
  if(type==='user/message'||type==='assistant/message'){
    const user=type==='user/message'
    if(user&&data.source?.kind!=='user')return {type:'other',seq}
    const blocks=(user?data:data.message)?.content??[]
    const content=blocks.filter(x=>x.type==='text'||(!user&&x.type==='reasoning')).map(({type,text})=>({type,text}))
    if(user)for(const b of blocks)if(b.type==='image'||b.type==='file'){
      const label=String(b.attachment?.name|| (b.type==='image'?'图片':'文件')).split(/[\\/]/).pop().replace(/[\p{Cc}\p{Cf}]/gu,'').slice(0,180)
      content.push({type:'text',text:(content.length?'\n':'')+'📎 '+label})
    }
    safe=user?{source:{kind:'user',rpcId:data.source.rpcId},content}:{message:{content}}
  }else if(type==='turn/end')safe={reason:{kind:data.reason?.kind}}
  else if(type.startsWith('tool/'))safe={unknown:JSON.stringify(data)?.includes('TOOL_OUTCOME_UNKNOWN')?'TOOL_OUTCOME_UNKNOWN':undefined}
  else if(type==='approval/decided'){
    // Only a durable decision is a receipt. Never forward tool input or actor data.
    if(data?.outcome==='allowed-once'||data?.outcome==='rejected')safe={outcome:data.outcome}
  }else if(type!=='turn/start')return {type:'other',seq}
  return {type,seq,data:safe}
}
function title(v){return typeof v?.title==='string'?v.title:typeof v?.title?.title==='string'?v.title.title:''}
function pending(arr){return Array.isArray(arr)?arr.map(()=>true):[true]}
function safeResult(method,v){
  switch(method){
    case 'deviceHub/reportRecognition':return {}
    case 'session/list':return {items:v.items.filter(x=>!x.parentSessionId).map(x=>({
      sessionId:x.sessionId,updatedAt:x.updatedAt,running:x.running,formatStatus:x.formatStatus,
      agentAvailable:x.agentAvailable,projections:{values:{title:title(x.projections?.values)||title(x)}}}))}
    case 'session/projections':{
      const boxes=v.values?.inbox?.queues??v.values?.inbox
      const m=v.values?.modelSelection?.next??v.values?.modelSelection?.lastUsed
      const model=m&&eligible(m.provider,m.model)?{provider:m.provider,id:m.model}:undefined
      return {kind:v.kind,asOfSeq:v.asOfSeq,values:{model,inbox:{'next-turn':pending(boxes?.['next-turn']),'next-step':pending(boxes?.['next-step'])}}}
    }
    case 'session/page':return {hasMore:v.hasMore,records:v.records.filter(r=>r.type==='event').map(r=>({type:'event',event:event(r.event)}))}
    case 'session/state':return {cursor:v.cursor,running:v.running,active:v.active,queue:pending(v.queue),
      pendingInput:v.pendingInput.map(p=>({kind:JSON.stringify(p).includes('approval')?'approval':'pending'}))}
    case 'session/prompt':case 'session/cancel':return {accepted:v.accepted===true}
    default:throw new Error('private action unavailable')
  }
}
function address(a){return shape(a,'kind','sessionId')&&a.kind==='session'&&validId(a.sessionId)}
function pageLimit(n){return Number.isInteger(n)&&n>=1&&n<=220}
function check(method,args){
  if(method==='deviceHub/reportRecognition'){
    requireThat(shape(args,'source','evidence')&&args.source==='browser-profile'&&uuid(args.evidence));return
  }
  if(method==='session/list'){requireThat(shape(args,'_request')&&shape(args._request));return}
  requireThat(shape(args,'request'))
  const r=args.request
  if(method==='session/page'){
    requireThat((shape(r,'address','throughSeq','maxMessages')||(shape(r,'address','throughSeq','maxMessages','beforeSeq')&&integer(r.beforeSeq)&&r.beforeSeq>=0))&&address(r.address)&&integer(r.throughSeq)&&pageLimit(r.maxMessages))
    return r.address.sessionId
  }
  requireThat(validId(r?.sessionId))
  if(method==='session/prompt'){
    requireThat(shape(r,'sessionId','requestId','content','mode')&&r.mode==='queue'&&typeof r.requestId==='string'&&
      /^rez-v1\.-?\d{1,16}\.android-/.test(r.requestId)&&uuid(r.requestId.split('.android-')[1])&&r.requestId.endsWith(r.requestId.split('.android-')[1])&&r.requestId.length<80&&
      Array.isArray(r.content)&&r.content.length>0&&r.content.length<=5&&
      r.content.filter(x=>x?.type==='file').length<=4&&r.content.every((x,i)=>
        x?.type==='text'?i===0&&shape(x,'type','text')&&typeof x.text==='string'&&x.text.trim()&&x.text.length<=32000:
          x?.type==='file'&&shape(x,'type','upload')&&uuid(x.upload)))
  }else requireThat(['session/state','session/projections','session/cancel'].includes(method)&&shape(r,'sessionId'))
  return r.sessionId
}
function validTicket(d,sid,ticket){
  if(ticket!==undefined||current(d)?.accepted)requireThat(uuid(ticket)&&active(d,sid,ticket))
}
function streamAllowed(d,sid){return d.streams.has(sid)&&(!current(d)?.accepted||d.grant.sid===sid)}
export function approveFrame(peer,frame){
  const d=phones.get(peer)
  return !d||(!d.revoked&&d.visible.has(frame.agentId)&&frame.event==='approval/request'&&streamAllowed(d,frame.agentId))
}
// A collapsed phone view must not transfer the native UI's public notes.
// Sequence, stream revision and index stay intact so gaps remain detectable.
function publicFrame(f,thin=false){
  if(f.type==='event')return {type:'event',event:thin&&f.event.type!=='turn/end'?{type:f.event.type,seq:f.event.seq}:event(f.event)}
  if(f.type==='snapshot'){
    const a=f.assistantStream?.activeAttempt
    const stream=a?.stream?.filter(x=>['text-chunks','reasoning-chunks'].includes(x.type)).map(({type,texts})=>
      thin&&type==='reasoning-chunks'?{type:'summary-ref',texts:texts.some(Boolean)?['1']:[]}:{type,texts})
    const last=thin?f.records?.filter(r=>r.type==='event'&&r.event.type==='turn/end'&&r.event.data.reason?.kind==='completed').at(-1)?.event.seq:undefined
    return {type:f.type,cursor:f.cursor,last,assistantStream:{revision:f.assistantStream?.revision,
      activeAttempt:a?{attemptId:a.attemptId,nextIndex:a.nextIndex,stream}:undefined}}
  }
  if(f.type==='assistant-stream'){
    const {type,revision,attemptId,index,chunk,outcome}=f.frame
    return {type:f.type,frame:{type,revision,attemptId,index,outcome:{kind:outcome?.kind},chunk:
      thin&&chunk?.type==='reasoning-delta'?{type:'summary-ref',text:chunk.text?'1':''}:
      ['text-delta','reasoning-delta'].includes(chunk?.type)?{type:chunk.type,text:chunk.text}:{type:'other'}}}
  }
  if(f.type==='ready')return {type:'ready',clientId:f.clientId}
  if(f.type==='cancel')return {type:'cancel',eventId:f.eventId}
  if(f.type==='waterfall'&&f.event==='approval/request'){
    const {toolName,reason,displayReason,callId}=f.request
    return {type:f.type,event:f.event,agentId:f.agentId,eventId:f.eventId,
      request:{toolName,reason,callId,displayReason:{zh:displayReason?.zh}}}
  }
}
export async function* stream(peer,endpoint,payload,open){
  const d=phones.get(peer)
  limit(d,true)
  admission.attach(d)
  requireThat(shape(payload,'args')||shape(payload,'args','ticket'))
  let sid
  const observing=shape(payload.args,'request','completionAfter')&&integer(payload.args.completionAfter)
  if(endpoint==='session/follow'){
    const r=payload.args?.request
    requireThat((observing||shape(payload.args,'request')||(shape(payload.args,'request','thin')||
        shape(payload.args,'request','thin','note')&&validId(payload.args.note))&&payload.args.thin===true)&&shape(r,'address','assistantStream','maxMessages')&&address(r.address)&&
      (observing?r.assistantStream===false&&r.maxMessages===4:r.assistantStream===true&&pageLimit(r.maxMessages)))
    sid=r.address.sessionId;requireThat(d.visible.has(sid));validTicket(d,sid,payload.ticket)
    requireThat(d.streams.size<4&&(d.streams.get(sid)??0)<3)
    d.streams.set(sid,1+(d.streams.get(sid)??0))
  }else requireThat(endpoint==='$events'&&shape(payload.args))
  try{
    const source=await open({args:observing?{request:{address:payload.args.request.address,maxMessages:4}}:sid?{request:payload.args.request}:payload.args})
    for await(const frame of source){
      if(d.revoked||peer.signal.aborted)break
      if(sid){requireThat(d.visible.has(sid));validTicket(d,sid,payload.ticket)}
      if(frame.type==='waterfall'&&!approveFrame(peer,frame))continue
      if(observing){
        // No assistant data, other messages or approval routes on a previous
        // session. Release this subscription at its first terminal event.
        const events=frame.type==='snapshot'?frame.records:frame.type==='event'?[frame]:[]
        const end=events.find(x=>x.type==='event'&&x.event.type==='turn/end'&&x.event.seq>payload.args.completionAfter)
        if(end){yield {type:'settled',seq:end.event.seq,done:end.event.data.reason?.kind==='completed'};return}
        continue
      }
      const attempt=frame.frame?.attemptId??frame.assistantStream?.activeAttempt?.attemptId
      const clean=publicFrame(frame,payload.args.thin===true&&(!attempt||payload.args.note!==attempt))
      if(clean)yield clean
    }
  }catch{throw new Error('Private stream closed')}
  finally{
    if(sid&&d.streams.has(sid)){
      const n=d.streams.get(sid)-1
      if(n)d.streams.set(sid,n);else d.streams.delete(sid)
    }
  }
}
// One private-entry policy. Existing signed device cookies are the only session credentials.
// A legacy list of permitted IDs is not proof that a connection password was verified.
let policy,maintenanceUntil=0,rotating=false,checking=0,failures=0,blockedUntil=0
const challenges=new Map()
const policyFile=()=>path.join(process.env.DSH_HOME,'rez-private-permits.v1.json')
function directory(){
  if(policy)return policy
  let raw
  try{raw=JSON.parse(readPrivate(policyFile()).toString())}
  catch(e){if(e.code!=='ENOENT')throw e}
  if(raw===undefined||Array.isArray(raw))return policy={entries:new Map()}
  requireThat(raw.v===2&&raw.host===hostId()&&uuid(raw.epoch)&&/^[\da-f]{32}$/.test(raw.salt)&&/^[\da-f]{64}$/.test(raw.digest))
  requireThat(Array.isArray(raw.entries)&&raw.entries.every(row=>Array.isArray(row)&&row.length===2&&uuid(row[0])&&uuid(row[1]?.known)&&typeof row[1]?.permit==='boolean'))
  return policy={...raw,entries:new Map(raw.entries)}
}
function persist(next){
  publish(policyFile(),JSON.stringify({...next,entries:[...next.entries]}),()=>{policy=next;review()})
}
function change(fn){
  const current=directory(),entries=new Map(current.entries)
  requireThat(current.epoch)
  fn(entries);persist({...current,entries})
}
const permitted=id=>directory().entries.get(id)?.permit===true
export function admit(device){
  try{return uuid(device)&&directory().entries.has(device)}catch{return false}
}
function verifyLength(value){
  return typeof value==='string'&&[...value].length>=12&&Buffer.byteLength(value)<=256&&value.trim().length>0&&!/[\p{Cc}\p{Cs}]/u.test(value)
}
function derive(value,salt){
  return new Promise((resolve,reject)=>scrypt(value,Buffer.from(salt,'hex'),32,
    {N:131072,r:8,p:1,maxmem:192*1024*1024},(err,key)=>err?reject(err):resolve(key)))
}
async function rotate(a){
  requireThat(shape(a,'action','password')&&verifyLength(a.password)&&!rotating)
  rotating=true
  try{
    const previous=directory(),salt=randomBytes(16).toString('hex'),key=await derive(a.password,salt)
    try{
      if(previous.digest){
        const old=await derive(a.password,previous.salt)
        try{if(timingSafeEqual(old,Buffer.from(previous.digest,'hex')))return {done:false,reason:'unchanged'}}
        finally{old.fill(0)}
      }
      const next={v:2,host:hostId(),epoch:randomUUID(),salt,digest:key.toString('hex'),entries:new Map()}
      // The durable allowlist and password change in a single atomic rename. No await to admission cutoff.
      try{persist(next)}finally{
        if(policy===next){
          challenges.clear();failures=blockedUntil=0
          if(!previous.epoch)queueMicrotask(()=>process.emit('dshrez:entry-ready'))
          for(const id of [...devices.keys()])revoke(id)
        }
      }
      return {done:true}
    }finally{key.fill(0)}
  }finally{rotating=false}
}
// Native adapters also use this one internal authority and the same admission policy. The original
// web server remains loopback. No URL credentials, previous login renewal or browser QR route.
export function privateOrigin(host,advertised){
  try{
    const origin=process.env.DSHREZ_PRIVATE_ORIGIN
    return Boolean(origin&&new URL(advertised).origin===origin&&typeof host==='string'&&!/[\s/@?#\\]/u.test(host)&&new URL('https://'+host).origin===origin&&new URL(origin).protocol==='https:')
  }catch{return false}
}
export async function authenticate(operation,input,issue,alive){
  const rejected={code:403,status:'denied'},busy={code:429,status:'slow-down'}
  const current=directory(),now=Date.now()
  if(!current.epoch)return {code:409,status:'password-unset'}
  if(rotating||now<blockedUntil)return busy
  if(operation==='request'&&shape(input,'method')&&input.method==='password-v1'){
    for(const [id,until] of challenges)if(now>=until)challenges.delete(id)
    if(challenges.size>=48)return busy
    const challenge=randomUUID()
    challenges.set(challenge,now+45000)
    return {code:200,status:'challenge',hostId:current.host,challenge,method:'password-v1'}
  }
  if(operation!=='status'||!shape(input,'method','hostId','challenge','password')||
     input.method!=='password-v1'||input.hostId!==current.host||!uuid(input.challenge))return rejected
  const until=challenges.get(input.challenge)
  challenges.delete(input.challenge)
  if(!until||now>=until)return rejected
  if(checking>=2)return busy
  checking++
  try{
    let valid=false
    if(verifyLength(input.password)){
      const key=await derive(input.password,current.salt)
      try{valid=timingSafeEqual(key,Buffer.from(current.digest,'hex'))}finally{key.fill(0)}
    }
    if(!alive()||rotating||directory().epoch!==current.epoch||Date.now()>=until)return rejected
    if(!valid){
      if(++failures>=5)blockedUntil=Date.now()+Math.min(300000,15000*2**Math.min(5,failures-5))
      return rejected
    }
    const {device,cookie}=await issue()
    if(!alive()||!cookie||!uuid(device)||directory().epoch!==current.epoch||rotating||Date.now()>=until)return rejected
    change(entries=>{
      requireThat(entries.size<512&&!entries.has(device))
      entries.set(device,{known:device,permit:true})
    })
    failures=blockedUntil=0
    return {code:200,status:'completed',hostId:current.host,deviceId:device,cookie}
  }finally{checking--}
}
// Recognition aliases can only be used to revoke, never to authorize.
export function identify(fingerprint,known){
  const d=devices.get(fingerprint)
  if(d&&uuid(known)&&admit(d.device)&&directory().entries.get(d.device).known!==known)
    change(m=>m.set(d.device,{...m.get(d.device),known}))
}
function localControl(a){
  const {action,id}=a
  if(action==='resume'){requireThat(shape(a,'action'));maintenanceUntil=0;return {done:true}}
  if(action==='maintenance'){
    requireThat(shape(a,'action')&&Date.now()>=maintenanceUntil)
    if([...devices.values()].some(d=>current(d)||d.creating))return {ready:false}
    maintenanceUntil=Date.now()+12000
    return {ready:true}
  }
  if(action==='set-password')return rotate(a)
  if(action==='password-status'){
    requireThat(shape(a,'action'))
    return {configured:Boolean(directory().epoch),hostId:hostId()}
  }
  if(action==='permissions'){
    requireThat(shape(a,'action'))
    const items=[]
    for(const [device,{known,permit,label}] of directory().entries){
      const g=[...devices.values()].filter(d=>d.device===device).map(current).find(Boolean)
      items.push({device,known,permit,...(label?{label}:{}),...(g?{sid:g.sid,id:g.id,expires:g.expires}:{})})
    }
    return {items}
  }
  if(action==='release'){
    requireThat(shape(a,'action','device','id','sid')&&uuid(a.device)&&uuid(id)&&validId(a.sid))
    const d=[...devices.values()].find(d=>d.device===a.device&&active(d,a.sid,id))
    if(d)end(d)
    return {done:Boolean(d)}
  }
  requireThat(['revoke','unpermit'].includes(action)&&(shape(a,'action','device')||(a.exact===true&&shape(a,'action','device','exact')))&&uuid(a.device))
  const matching=[...directory().entries].filter(([device,row])=>device===a.device||(!a.exact&&row.known===a.device))
  if(matching.length)change(m=>{for(const [id,row] of matching){
    if(action==='revoke')m.delete(id)
    else m.set(id,{...row,permit:false})
  }})
  for(const [id,d] of devices)if(matching.some(([key])=>d.device===key)){
    if(action==='revoke')revoke(id);else end(d)
  }
  return {done:true}
}
function renew(d,g){
  requireThat(current(d)===g&&permitted(d.device)&&!d.revoked)
  g.expires=g.presentUntil=Date.now()+90000
  clock(d)
}
function option(provider,model){
  return createHash('sha256').update(JSON.stringify([provider,model])).digest('hex').slice(0,24)
}
async function catalog(call){
  const groups=(await call('models/catalog',{})).groups
  return groups.flatMap(g=>g.models.map(m=>({key:option(g.id,m.id),provider:g.id,model:m.id})))
    .filter(m=>eligible(m.provider,m.model))
}
async function snapshot(call,sid){
  const p=await call('session/projections',{request:{sessionId:sid}})
  requireThat(p.kind==='sequenced')
  const selected=p.values.modelSelection?.next
  return {sid,seq:p.asOfSeq,title:title(p.values),selected:selected?option(selected.provider,selected.model):''}
}
// Same current -> recent policy as ui-workspace/navigation.ts. The private
// peer can select an existing registry ID, never pass a filesystem path.
function workspaces(gateway,rows){
  const items=gateway.ctx.get('workspaceRegistry').list()
  const updated=new Map(rows.map(row=>[row.sessionId,Number(row.updatedAt)||Date.parse(row.updatedAt)]))
  let sid='',best=-Infinity,current,recent
  try{sid=readPrivate(process.env.DSHREZ_DESKTOP_SELECTION,160).toString()}catch{}
  for(const item of items){
    if(item.sessionIds.includes(sid))current=item
    let at=-Infinity
    for(const id of item.sessionIds)if(updated.has(id)&&Number.isFinite(updated.get(id)))at=Math.max(at,updated.get(id))
    if(at===-Infinity)at=Date.parse(item.createdAt)
    if(!recent||at>best){recent=item;best=at}
  }
  return {items,selected:current??recent}
}
async function browse(a,call,gateway,live){
  const {action}=a
  if(action==='search'){
    requireThat(shape(a,'action','query','offset','count')&&typeof a.query==='string'&&a.query.length<=500&&
      a.query.trim()&&!a.query.includes('\0')&&integer(a.offset)&&a.offset>=0&&integer(a.count)&&a.count>0&&a.count<=40&&live())
    const query=a.query.trim(),needle=query.toLowerCase()
    // Mirror the native sidebar: title/workspace matches precede authorized
    // message excerpts. Do not enable a disabled DSH index or load its journals.
    const archived=new Set(gateway.ctx.get('workspaceRegistry').archivedSessionIds??[])
    const all=safeResult('session/list',await call('session/list',{_request:{}})).items.filter(x=>!archived.has(x.sessionId))
    const labels=new Map()
    for(const w of gateway.ctx.get('workspaceRegistry').list())
      for(const id of w.sessionIds)labels.set(id,String(w.title??'').slice(0,100))
    const pool=new Map(all.map(row=>[row.sessionId,row]))
    const fuzzy=value=>{
      let pos=0
      for(const c of value.toLowerCase())if(c===needle[pos]&&++pos===needle.length)return true
      return false
    }
    const order=new Map()
    for(const row of all.sort((l,r)=>r.updatedAt-l.updatedAt)){
      const id=row.sessionId
      if(fuzzy(title(row.projections.values))||fuzzy(labels.get(id)||'')||id.toLowerCase().includes(needle))order.set(id,row)
    }
    let titleOnly=false,capped=false
    try{
      const hits=await call('session/search',{request:{query}})
      capped=!!hits.hasMore
      for(const hit of hits.items){
        const row=pool.get(hit.sessionId)
        if(!row)continue
        row.snippet=String(hit.snippet??'').slice(0,400)
        order.set(hit.sessionId,row)
      }
    }catch{titleOnly=true}
    requireThat(live())
    return {items:Array.from(order.values()).slice(a.offset,a.offset+a.count),more:order.size>a.offset+a.count,titleOnly,capped}
  }
  if(action==='workspaces'){
    requireThat(shape(a,'action')&&live())
    const {items,selected}=workspaces(gateway,(await call('session/list',{_request:{}})).items)
    return {selected:selected?.id??'',items:items.map(w=>({id:w.id,title:String(w.title??'').slice(0,100)}))}
  }
}
// Only a local owner may use these RPCs. Mobile dispatch never enters here.
// The model selector uses the same atomic sequenced mutation and suppresses
// changes to the global default just as the per-session mobile selector does.
async function consoleAction(a,call,gateway,peer,signal){
  const live=()=>!signal.aborted&&!peer.signal.aborted&&local.has(peer)
  if(a.action==='search'||a.action==='workspaces')return browse(a,call,gateway,live)
  if(a.action==='catalog'){
    requireThat(shape(a,'action'))
    const {providers}=await book(call,option)
    return {providers}
  }
  const {sid,seq}=a,model=a.action==='select-model'
  requireThat(validId(sid)&&integer(seq)&&seq>=0)
  if(model){
    requireThat(shape(a,'action','sid','seq','model','provider')&&eligible(a.provider,a.model))
    requireThat((await catalog(call)).some(m=>m.model===a.model&&m.provider===a.provider))
  }else requireThat(shape(a,'action','sid','seq','title')&&typeof a.title==='string'&&a.title.trim()===a.title&&
      a.title.length>=1&&a.title.length<=120&&!/[\p{Cc}\p{Cf}]/u.test(a.title))
  const row=(await call('session/list',{_request:{}})).items.find(r=>r.sessionId===sid)
  requireThat(live()&&row&&!row.running&&!row.parentSessionId)
  const args=model?{sessionId:sid,provider:a.provider,model:a.model}:{sessionId:sid,title:a.title}
  await inCall.run({console:true,peer,signal,sid,seq,until:Date.now()+8000},
    ()=>call(model?'session/selectModel':'session/rename',{request:args}))
  const after=await snapshot(call,sid)
  const applied=model?after.selected===option(a.provider,a.model):after.title===a.title
  return {sid,seq:after.seq,applied}
}
async function mode(a,d,call,peer,signal,gateway){
  const {action,sid,id}=a
  if(action==='capabilities'){requireThat(shape(a,'action'));return capabilities(d)}
  if(action==='search'||action==='workspaces')return browse(a,call,gateway,()=>!signal.aborted&&!peer.signal.aborted&&!d.revoked&&!current(d))
  if(action==='draft-models'){
    requireThat(shape(a,'action')&&permitted(d.device)&&!current(d))
    const {providers}=await book(call,option)
    requireThat(!signal.aborted&&!peer.signal.aborted&&!d.revoked&&permitted(d.device))
    return {providers}
  }
  if(['attachment','chunk','discard'].includes(action)){
    requireThat(uuid(id)&&validId(sid)&&d.visible.has(sid)&&!current(d)?.accepted)
    const keys=action==='attachment'?['name','mime','size','sha256']:action==='chunk'?['offset','chunk']:[]
    requireThat(shape(a,'action','sid','id',...keys))
    return uploads.stage(d,a,gateway.ctx.get('fileUploads'),signal,async()=>{
      const p=(await call('session/projections',{request:{sessionId:sid}})).values?.modelSelection
      const selected=p?.next??p?.lastUsed
      if(!selected)return false
      const meta=await gateway.ctx.get('llm').resolveModelInfo(selected.provider,selected.model)
      return meta.inputModalities?.includes('image')===true
    })
  }
  if(action==='quality'){
    requireThat(shape(a,'action')&&admit(d.device)&&!d.revoked)
    if(Date.now()<(d.measureAfter||0))return {busy:true}
    d.measureAfter=Date.now()+15000
    return {sample:'.'.repeat(8192)}
  }
  if(action==='p2p-bind'){
    requireThat(transport&&shape(a,'action','server','client')&&a.server===transport.server&&
      !d.revoked&&!rotating&&admit(d.device)&&typeof a.client==='string'&&/^[a-f0-9]{64}$/.test(a.client)&&
      a.client!==a.server&&typeof d.login==='string'&&/^[A-Za-z0-9_-]{43}$/.test(d.login))
    const row=directory().entries.get(d.device),bound=p2pMember(a.client)
    requireThat((!row.quic||row.quic===a.client)&&(!bound||bound.id===d.device))
    if(!bound||row.login!==d.login)change(rows=>rows.set(d.device,{...row,quic:a.client,login:d.login}))
    return {server:transport.server,client:a.client}
  }
  if(action==='installation'){
    // This opaque, per-host value never grants access or renews a credential.
    // Only an already admitted signed device may retire its own prior grants.
    requireThat(shape(a,'action','instance','label')&&uuid(a.instance)&&typeof a.label==='string'&&
      a.label.length<=60&&a.label.trim().length>0&&!/[\p{Cc}\p{Cf}]/u.test(a.label))
    const hash=createHash('sha256').update(a.instance).digest('hex')
    const known=directory().entries.get(d.device)
    requireThat(known&&!rotating&&(!known.instance||known.instance===hash))
    if(known.instance===hash&&known.label===a.label)return {done:true}
    const retired=[]
    change(rows=>{
      let permit=known.permit
      for(const [key,row] of rows)if(key!==d.device&&row.instance===hash){
        retired.push(key);permit=permit&&row.permit;rows.delete(key)
      }
      rows.set(d.device,{...known,instance:hash,label:a.label,permit})
    })
    for(const [key,peer] of devices)if(retired.includes(peer.device))revoke(key)
    if(!permitted(d.device))end(d)
    return {done:true}
  }
  if(action==='new'||action==='lookup'){
    requireThat((shape(a,'action','id')||action==='new'&&shape(a,'action','id','workspaceId')&&
      uuid(a.workspaceId))&&uuid(id)&&!current(d)&&!d.revoked)
    const name='session-rez-'+option([capabilities(d).hostId,d.device],id)
    const rows=(await call('session/list',{_request:{}})).items
    if(rows.some(x=>x.sessionId===name&&!x.parentSessionId))return {phase:'ready',sid:name}
    if(action==='lookup')return {phase:'unknown'}
    if(d.creating||Date.now()<maintenanceUntil||Date.now()<(d.createAfter||0))return {phase:'busy'}
    d.creating=true;d.createAfter=Date.now()+4000
    try{
      const {items,selected}=workspaces(gateway,rows)
      let workspaceId=a.workspaceId?items.find(w=>w.id===a.workspaceId)?.id:selected?.id
      if(!workspaceId&&!a.workspaceId&&!items.length&&!rows.length){
        const initialized=await call('workspace/initializeDefault',{})
        workspaceId=initialized?.workspace?.workspaceId
      }
      if(!workspaceId)return {phase:'missing-workspace'}
      requireThat(validId(workspaceId)&&!d.revoked&&!signal.aborted&&!peer.signal.aborted&&!current(d)&&Date.now()>=maintenanceUntil)
      const made=await call('session/create',{request:{sessionId:name,workspaceId}})
      requireThat(made.sessionId===name)
      return {phase:'ready',sid:name}
    }finally{d.creating=false}
  }
  requireThat(validId(sid)&&uuid(id))
  const g=current(d)
  if(action==='request'){
    requireThat(shape(a,'action','sid','id','challenge')&&uuid(a.challenge))
    if(!permitted(d.device))return {phase:'not-authorized'}
    if(a.challenge!==d.challenge)return {phase:'expired'}
    if(g||d.creating||Date.now()<maintenanceUntil)return {phase:'busy'}
    if(Date.now()>d.window){d.grants=0;d.window=Date.now()+60000}
    requireThat(++d.grants<=20)
    const list=(await call('session/list',{_request:{}})).items
    requireThat(list.some(x=>x.sessionId===sid&&!x.parentSessionId)&&!d.revoked&&!signal.aborted&&!peer.signal.aborted)
    requireThat(permitted(d.device)&&d.challenge===a.challenge&&!d.issued.has(id))
    if(Date.now()<maintenanceUntil||[...devices.values()].some(x=>current(x)?.sid===sid))return {phase:'busy'}
    d.challenge=null
    if(d.issued.size>=256)d.issued.delete(d.issued.values().next().value)
    d.issued.add(id);d.visible.add(sid)
    const expires=Date.now()+90000
    d.grant={sid,id,expires,presentUntil:expires,accepted:true}
    clock(d)
    return {phase:'active'}
  }
  if(action==='exit'){
    requireThat(shape(a,'action','sid','id'))
    if(g?.id===id&&g.sid===sid)end(d)
    return {phase:'released'}
  }
  if(action==='receipt'){
    requireThat(shape(a,'action','sid','id','request')&&uuid(a.request))
    const list=(await call('session/list',{_request:{}})).items
    requireThat(list.some(x=>x.sessionId===sid&&!x.parentSessionId))
    const record=d.receipts.get(a.request)
    const now=await snapshot(call,sid)
    return {...now,phase:record?.id===id&&record.sid===sid?record.phase:'unknown'}
  }
  if(action==='book'){
    requireThat(shape(a,'action','sid','id')&&permitted(d.device)&&!g)
    const list=(await call('session/list',{_request:{}})).items
    requireThat(list.some(x=>x.sessionId===sid&&!x.parentSessionId))
    const view=await book(call,option)
    const now=await snapshot(call,sid)
    requireThat(!signal.aborted&&!peer.signal.aborted&&!d.revoked&&permitted(d.device))
    return {...now,...view}
  }
  requireThat(['sync','status','apply','append'].includes(action))
  if(!g||g.sid!==sid||g.id!==id)return {phase:'expired'}
  if(!g.accepted)return {phase:'pending'}
  if(action==='append'){
    requireThat(shape(a,'action','id','sid','request','seq','revision','pid','model','profile')&&uuid(a.request)&&integer(a.seq))
    const known=d.receipts.get(a.request)
    if(known){
      requireThat(known.op==='append'&&known.id===id&&known.sid===sid)
      return {phase:known.phase}
    }
    if(g.mutating)return {phase:'busy'}
    requireThat((g.count=(g.count||0)+1)<=8)
    g.mutating=true
    const entry={op:'append',sid,id,phase:'pending'}
    if(d.receipts.size>=256)d.receipts.delete(d.receipts.keys().next().value)
    d.receipts.set(a.request,entry)
    try{
      const live=()=>requireThat(active(d,sid,id)&&!signal.aborted&&!peer.signal.aborted&&permitted(d.device)&&Date.now()>=maintenanceUntil)
      const now=await snapshot(call,sid)
      if(now.seq!==a.seq)return {phase:entry.phase='conflict'}
      live()
      return {phase:entry.phase=await append(call,a,live)}
    }catch{return {phase:entry.phase='unknown'}}
    finally{g.mutating=false}
  }
  if(action==='sync'){
    requireThat(shape(a,'action','sid','id'))
    const choices=(await catalog(call)).map(({key,model,provider})=>({key,label:provider+' · '+model}))
    const now=await snapshot(call,sid)
    requireThat(active(d,sid,id)&&!signal.aborted&&!peer.signal.aborted);renew(d,g)
    return {...now,phase:'active',expires:g.expires,choices}
  }
  if(action==='status'){
    requireThat(shape(a,'action','sid','id'))
    const now=await snapshot(call,sid)
    requireThat(active(d,sid,id)&&!signal.aborted&&!peer.signal.aborted);renew(d,g)
    return {...now,phase:'active',expires:g.expires}
  }
  const {request,seq,field,value}=a
  requireThat(action==='apply'&&shape(a,'action','sid','id','request','seq','field','value')&&uuid(request)&&integer(seq)&&typeof value==='string')
  requireThat(field==='model'?/^[a-f0-9]{24}$/.test(value):field==='title'&&value.length>0&&value.length<=60&&value===value.trim()&&!/[\p{Cc}\p{Cf}]/u.test(value))
  const digest=option([sid,id,seq,field],value)
  const previous=d.receipts.get(request)
  if(previous){
    requireThat(previous.digest===digest)
    return {...await snapshot(call,sid),phase:previous.phase}
  }
  if(g.busy||Date.now()<g.cooldown)return {phase:'busy'}
  requireThat((g.count=(g.count||0)+1)<=40)
  g.busy=true;g.cooldown=Date.now()+450
  const receipt={digest,id,sid,phase:'pending'}
  if(d.receipts.size>=256)d.receipts.delete(d.receipts.keys().next().value)
  d.receipts.set(request,receipt)
  try{
    const before=await snapshot(call,sid)
    if(before.seq!==seq)return {...before,phase:receipt.phase='conflict'}
    const target=field==='model'?(await catalog(call)).find(m=>m.key===value):null
    if(field==='model'&&!target)return {...before,phase:receipt.phase='refused'}
    requireThat(active(d,sid,id)&&!signal.aborted)
    const op={d,peer,signal,sid,id,seq,until:Date.now()+8000}
    const args=target?{sessionId:sid,model:target.model,provider:target.provider}:{sessionId:sid,title:value}
    await inCall.run(op,()=>call(target?'session/selectModel':'session/rename',{request:args}))
    const after=await snapshot(call,sid)
    const applied=(target?after.selected:after.title)===value&&after.seq>=seq
    receipt.phase=applied?'applied':'conflict'
    if(!active(d,sid,id))return {phase:'expired'}
    return {...after,phase:receipt.phase}
  }catch{
    receipt.phase='unknown'
    const now=await snapshot(call,sid)
    return {...now,phase:'unknown'}
  }finally{g.busy=false}
}
// Backwards compatible windowing for authenticated phone readers. Only pass
// native request fields to rc.4. Retain the original visibility and ticket gates.
function mobileCatalog(rows,query) {
  if(shape(query,'sid')&&validId(query.sid))return {items:rows.filter(r=>r.sessionId===query.sid)}
  requireThat(shape(query,'count','after','time')&&Number.isInteger(query.count)&&query.count>0&&query.count<=64&&
    (query.after===''&&query.time===-1||validId(query.after)&&integer(query.time)))
  const ordered=rows.filter(r=>!query.after||r.updatedAt<query.time||
    r.updatedAt===query.time&&r.sessionId>query.after)
  ordered.sort((a,b)=>b.updatedAt-a.updatedAt||(a.sessionId>b.sessionId?1:a.sessionId<b.sessionId?-1:0))
  return {items:ordered.slice(0,query.count),more:ordered.length>query.count}
}
// Use the same UTF-16 segment boundaries as the existing mobile long-answer
// reader. Do not cut surrogate pairs. Immutable native records remain intact.
const piece=6144
function segment(text,index) {
  const cut=n=>n>0&&n<text.length&&/[\uDC00-\uDFFF]/.test(text[n])?n-1:n
  requireThat(index>=0&&index*piece<text.length)
  return text.slice(cut(index*piece),cut((index+1)*piece))
}
function compactPage(result,view) {
  if(view.segment!==undefined){
    const hit=result.records.find(({event:e})=>e.seq===view.seq&&['assistant/message','user/message'].includes(e.type))
    requireThat(hit)
    const m=hit.event.data.message??hit.event.data
    const text=m.content.filter(b=>b.type==='text').map(b=>b.text).join('')
    return {seq:view.seq,length:text.length,body:segment(text,view.segment)}
  }
  if(view.note!==undefined){
    const hit=result.records.find(({event:e})=>e.seq===view.note&&e.type==='assistant/message')
    requireThat(hit)
    return {seq:view.note,summary:hit.event.data.message.content.filter(x=>x.type==='reasoning').map(x=>x.text).join('')}
  }
  // Event numbers in a committed session are immutable. Elide message
  // text already held by this reader, but always return control events.
  for(const {event:e} of result.records){
    if(e.type!=='user/message'&&e.type!=='assistant/message')continue
    if(view.check||e.seq<=view.since&&e.seq>=(view.from??0)){
      if(e.type==='user/message')e.data.content=[]
      else e.data.message.content=[]
      e.cached=true
    }else if(view.thin&&e.type==='assistant/message'){
      const m=e.data.message
      m.summary=m.content.some(b=>b.type==='reasoning'&&b.text)
      if(m.summary)m.noteSize=m.content.reduce((n,b)=>n+(b.type==='reasoning'?b.text?.length||0:0),0)
      m.content=m.content.filter(b=>b.type!=='reasoning')
    }
    if(!e.cached&&view.preview){
      const m=e.data.message??e.data
      const text=m.content.map(b=>b.text).join('')
      if(text.length>piece){
        m.length=text.length
        m.content=[{type:'text',text:segment(text,Math.ceil(text.length/piece)-1)}]
      }
    }
  }
  return result
}
export async function rpc(gateway,endpoint,payload,signal,peer,invoke){
  let release
  try{
    requireThat(peer&&!peer.signal.aborted&&!signal.aborted)
    const d=phones.get(peer)
    if(!d){
      requireThat(local.has(peer)&&peer.principal.kind==='owner'&&shape(payload,'args'))
      if(['search','workspaces','catalog','select-model','rename'].includes(payload.args.action)){
        const call=async(method,args)=>{
          const result=await invoke(method,{args})
          requireThat(result.ok)
          return result.value
        }
        return ok(await consoleAction(payload.args,call,gateway,peer,signal))
      }
      return ok(await localControl(payload.args))
    }
    limit(d)
    release=await admission.take(d,peer,signal)
    requireThat(!d.revoked&&!peer.signal.aborted&&!signal.aborted)
    requireThat(routes.has(endpoint)&&(shape(payload,'args')||shape(payload,'args','ticket')))
    const a=payload.args
    const call=async(method,args)=>{
      const result=await invoke(method,{args})
      requireThat(result.ok&&!d.revoked)
      return result.value
    }
    if(endpoint==='rez/mode'){
      requireThat(shape(payload,'args'))
      return ok(await mode(a,d,call,peer,signal,gateway))
    }
    if(endpoint==='$events/result'){
      requireThat(shape(a,'clientId','eventId','outcome')&&shape(a.outcome,'kind','value')&&a.outcome.kind==='result'&&
        ['allowed-once','rejected'].includes(a.outcome.value))
      const client=gateway.remoteEventClients.get(a.clientId)
      const frame=client?.deliveries.get(a.eventId)?.frame
      requireThat(client?.peer===peer&&frame&&approveFrame(peer,frame))
      validTicket(d,frame.agentId,payload.ticket)
      await call(endpoint,a);return ok({})
    }
    const query=endpoint==='session/list'&&shape(a,'_request')&&shape(a._request,'catalog')?a._request.catalog:null
    const window=endpoint==='session/page'&&shape(a,'request','window')?a.window:null
    if(window)requireThat(
      ((shape(window,'since','check')||(shape(window,'since','check','thin')||(shape(window,'since','check','thin','preview')||shape(window,'since','check','thin','preview','from')&&integer(window.from))&&window.preview===true)&&window.thin===true)
        &&integer(window.since)&&typeof window.check==='boolean')||
      (shape(window,'seq','segment')&&integer(window.seq)&&window.seq>=0&&window.seq===a.request.throughSeq&&
        integer(window.segment)&&window.segment>=0&&a.request.maxMessages===1&&a.request.beforeSeq===undefined)||
      (shape(window,'note')&&integer(window.note)&&window.note>=0&&window.note===a.request.throughSeq&&
        a.request.maxMessages===1&&a.request.beforeSeq===undefined))
    const native=query?{_request:{}}:window?{request:a.request}:a
    const sid=check(endpoint,native)
    if(sid)requireThat(d.visible.has(sid))
    if(sid)validTicket(d,sid,payload.ticket)
    if(endpoint==='session/prompt'||endpoint==='session/cancel'){
      if(Date.now()>d.editReset||!d.editReset){d.edits=0;d.editReset=Date.now()+10000}
      requireThat(++d.edits<=10)
    }
    const binding=endpoint==='session/prompt'&&native.request.content.some(x=>x.type==='file')?uploads.bind(d,native.request):null
    let v
    try{
      v=await inCall.run({d,signal,peer,id:payload.ticket,sid},()=>call(endpoint,binding?{request:binding.request}:native))
      // A tool-heavy answer can span many events. Read a wider native
      // window *here* only if needed to include at least two completed turns.
      if(window?.preview&&!native.request.beforeSeq){
        let n=native.request.maxMessages
        while(v.hasMore&&n<220&&v.records.filter(r=>r.type==='event'&&r.event.type==='turn/end').length<2){
          requireThat(!signal.aborted&&!d.revoked&&d.visible.has(sid));validTicket(d,sid,payload.ticket)
          n=Math.min(220,n*2)
          v=await call(endpoint,{request:{...native.request,maxMessages:n}})
        }
      }
    }finally{binding?.release(v?.accepted===true)}
    if(sid)validTicket(d,sid,payload.ticket)
    const safe=safeResult(endpoint,v)
    if(endpoint==='session/list'){
      const result=query?mobileCatalog(safe.items,query):safe
      // Existing workspace identities and labels only, no checkout paths.
      if(query?.count){
        const page=new Map(result.items.map(row=>[row.sessionId,row]))
        for(const w of gateway.ctx.get('workspaceRegistry').list()){
          for(const id of w.sessionIds){
            const row=page.get(id)
            if(!row||row.workspaceId)continue
            row.workspaceId=w.id
            row.workspaceTitle=String(w.title??'').slice(0,100)
          }
        }
      }
      d.visible=new Set(safe.items.map(x=>x.sessionId))
      return ok(result)
    }
    if(window)return ok(compactPage(safe,window))
    return ok(safe)
  }catch(e){
    if(e instanceof Capacity)return {ok:false,error:{code:'gateway/interactions-forbidden',message:'Private capacity',details:{capacity:e.kind}}}
    return denied()
  }finally{release?.()}
}
