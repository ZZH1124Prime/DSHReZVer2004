// Preloaded only into controlled.py's disposable real DSH Host.
import fs from 'node:fs'
import {randomBytes} from 'node:crypto'
import {isMainThread} from 'node:worker_threads'
if(isMainThread)process.once('dshrez:entry-ready',async()=>{
  const base=process.env.QA_MODULES+'/'
  const {listener,certificate}=await import(base+'nearby.mjs')
  const {startP2p}=await import(base+'iroh.mjs')
  const identity=certificate('fixture-identity'),target={origin:process.env.DSHREZ_PRIVATE_ORIGIN,port:Number(fs.readFileSync('port'))}
  const srv=listener(identity,target,s=>s.remoteAddress==='127.0.0.1')
  await new Promise(ok=>srv.listen(0,'127.0.0.1',ok))
  const {info}=await startP2p({identity,target,ipv4:'127.0.0.1',port:0,secret:randomBytes(32),
    relay:process.env.QA_RENDEZVOUS||'',
    observe})
  const actual=info.addresses[0]
  // Simulate the physical interface in the advertisement only. The caller
  // substitutes a loopback address just before invoking the native library.
  info.addresses=['192.168.70.2:'+actual.split(':')[1]]
  if(info.relay)info.relay='https://rendezvous.test.internal'
  fs.writeFileSync('ready',JSON.stringify({port:srv.address().port,pin:identity.pin,actual}))
})
// Sample during the application stream too. Route counters include QUIC
// overhead. Never inspect bytes or record addresses, names or transport IDs.
let serial=0
function observe(conn,wire){
  const id=++serial,start=performance.now(),stats=new Map()
  let rx=0,tx=0,last=''
  function record(phase){
    const paths=conn.paths()
    for(const p of paths)stats.set(p.id,[p.isIp?'direct':'relay',p.stats.udpRxBytes,p.stats.udpTxBytes])
    const selected=paths.find(p=>p.isSelected)
    const path=selected?(selected.isIp?'direct':'relay'):last
    if(!path||phase==='tick'&&path===last)return
    last=path
    const totals={direct:0,relay:0}
    for(const [name,r,t] of stats.values())totals[name]+=Number(r)+Number(t)
    fs.appendFileSync('paths',JSON.stringify({id,ms:Math.round(performance.now()-start),phase,path,rx,tx,...totals})+'\n')
  }
  record('open')
  const tick=setInterval(()=>record('tick'),50).unref()
  const push=wire.push,write=wire._write
  wire.push=function(data,enc){if(data){rx+=data.length;record('read')}return push.call(this,data,enc)}
  wire._write=function(data,enc,done){write.call(this,data,enc,err=>{
    if(!err){tx+=data.length;record('write')}
    done(err)
  })}
  wire.once('close',()=>{clearInterval(tick);record('close')})
}
