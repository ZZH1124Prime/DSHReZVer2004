// Called only by the controlled Host fixture, using temporary TLS identities.
// Both listener factories are the shipped protocol. No radio or LAN binding.
import assert from 'node:assert/strict'
import {createRequire} from 'node:module'
import {pathToFileURL} from 'node:url'
import fs from 'node:fs'
import {once} from 'node:events'
import {randomUUID} from 'node:crypto'
import {setTimeout as wait} from 'node:timers/promises'
const [entry,origin,port,hostPid]=process.argv.slice(2)
assert(process.cwd().startsWith('/tmp/rez-android-')&&origin.startsWith('https://fixture.test.internal:'))
const {certificate,listener}=await import(pathToFileURL(entry))
const {serverName}=await import(new URL('link.mjs',pathToFileURL(entry)))
const {WebSocket}=createRequire(entry)('ws')
const identity=certificate('multi')
const secret=fs.readFileSync(0,'utf8')
const listeners=[0,1].map(()=>listener(identity,{origin,port:+port},s=>s.remoteAddress==='127.0.0.1'))
for(const s of listeners){s.listen(0,'127.0.0.1');await once(s,'listening')}
const open=new Set()
const shuffled=()=>randomUUID()
async function device(n,cookie=''){
  const endpoint=listeners[n%2]
  const ws=new WebSocket('wss://'+serverName+':'+endpoint.address().port+'/rez/v1',{
    headers:{Host:serverName},ca:identity.cert,handshakeTimeout:5000,perMessageDeflate:false,
    family:4,lookup:(_name,_opts,cb)=>cb(null,'127.0.0.1',4)})
  open.add(ws)
  const pending=new Map()
  let snapshot=false
  ws.on('message',bytes=>{
    const r=JSON.parse(bytes)
    if(r.item?.value?.type==='snapshot')snapshot=true
    if(r.item||r.end)return
    const reply=pending.get(r.id)
    assert(reply,'cross connection reply')
    pending.delete(r.id);reply(r)
  })
  ws.once('close',()=>open.delete(ws))
  await once(ws,'open')
  const post=(route,body)=>new Promise(resolve=>{
    const id=shuffled()
    pending.set(id,resolve)
    ws.send(JSON.stringify({v:1,id,kind:'post',cookie,route,body}))
  })
  const rpc=async(method,args)=>{
    const rpcId=shuffled()
    const r=await post('/api/'+method,{type:'client-request',rpcId,method,payload:{args}})
    assert.equal(r.status,200);assert.equal(r.body.rpcId,rpcId);return r.body.result
  }
  let id
  if(!cookie){
    const h=(await post('/pairing/request',{method:'password-v1'})).body
    const auth=await post('/pairing/status',{method:h.method,challenge:h.challenge,hostId:h.hostId,password:secret})
    assert.equal(auth.status,200)
    cookie=auth.issued.split(';')[0]
    id=auth.body.deviceId
  }
  return {ws,id,cookie,rpc,async verify(){
    const result=await rpc('rez/mode',{action:'capabilities'})
    if(!result.ok)return result.error.details?.capacity
    if(!this.id)this.id=result.value.deviceId
    assert.equal(result.value.deviceId,this.id)
    return result.value.maxDevices
  },async follow(){
    const r=await rpc('session/list',{_request:{}})
    const sessionId=r.value.items[0].sessionId
    const frames=['session/follow','$events'].map((endpoint,i)=>({type:'open',streamId:shuffled(),endpoint,
        payload:{args:i?{}:{request:{address:{kind:'session',sessionId},assistantStream:true,maxMessages:10}}}}))
    ws.send(JSON.stringify({v:1,kind:'open',cookie,id:shuffled(),body:frames}))
    for(let i=0;i<200&&!snapshot;i++)await wait(25)
    assert(snapshot,'missing independent snapshot')
  }}
}
const started=Date.now()
function measure(label){
  const proc='/proc/'+hostPid
  const status=fs.readFileSync(proc+'/status','utf8')
  const pss=+fs.readFileSync(proc+'/smaps_rollup','utf8').match(/Pss:\s+(\d+)/)[1]
  const rss=+status.match(/VmRSS:\s+(\d+)/)[1]
  const ticks=fs.readFileSync(proc+'/stat','utf8').split(') ')[1].split(' ')
  const cpuMs=Math.round((+ticks[11]+ +ticks[12])*1000/+process.env.QA_TICKS)
  const queue=fs.existsSync(process.env.QA_QUEUE)?JSON.parse(fs.readFileSync(process.env.QA_QUEUE,'utf8')):{}
  const buffered=Array.from(open).reduce((n,s)=>n+s.bufferedAmount,0)
  console.log('MEASURE',label,JSON.stringify({cpuMs,buffered,...queue,ms:Date.now()-started,open:open.size,fd:fs.readdirSync(proc+'/fd').length,threads:+status.match(/Threads:\s+(\d+)/)[1],rss,pss}))
}
try{
  measure('before')
  const peers=[]
  for(let i=0;i<30;i++){
    const d=await device(i)
    assert.equal(await d.verify(),30);peers.push(d)
    await d.follow()
  }
  assert.equal(new Set(peers.map(d=>d.id)).size,30)
  const same=await device(1,peers[0].cookie)
  assert.equal(await same.verify(),30);assert.equal(same.id,peers[0].id)
  const spare=await device(0)
  assert.equal(await spare.verify(),'devices')
  measure('thirty')
  // Freeze one reader. All others must make progress on both transports.
  peers[0].ws.pause()
  const phase=()=>Promise.all(peers.slice(1).map(async d=>{
    assert.equal(await d.verify(),30)
    assert((await d.rpc('session/list',{_request:{catalog:{count:8,time:-1,after:''}}})).value.items.length)
  }))
  for(let n=0;n<12;n++)await phase()
  peers[0].ws.resume();assert.equal(await peers[0].verify(),30)
  same.ws.terminate();await wait(150)
  assert.equal(await spare.verify(),'devices')
  peers[0].ws.terminate()
  for(let i=0;i<90&&await spare.verify()!==30;i++)await wait(100)
  assert.equal(await spare.verify(),30);peers[0]=spare;await spare.follow()
  console.log('PASS 30 authenticated devices, one duplicated path, 31st refused then admitted, two simultaneous listeners, paused reader isolated')
  const loops=Number(process.env.QA_CYCLES||50)
  for(let k=1;k<=loops;k++){
    const i=k%peers.length,old=peers[i],next=await device((k/30|0)+i+1,old.cookie)
    assert.equal(await next.verify(),30);assert.equal(next.id,old.id)
    await next.follow();old.ws.terminate();peers[i]=next
    await phase()
    if(k%25===0)measure('cycle-'+k)
    if(process.env.QA_PACE)await wait(+process.env.QA_PACE)
  }
  assert.equal(open.size,30)
  console.log('PASS repeated reattach retained all 30 identities; no model writes')
}finally{
  for(const s of open)s.terminate()
  for(const l of listeners)l.close()
  await wait(1500);measure('closed')
}
