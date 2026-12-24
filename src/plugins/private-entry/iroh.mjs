// A single reliable stream per authenticated QUIC endpoint. The inner TLS
// listener is exactly the one used by LAN and Bluetooth, with no exposed port.
import {createRequire} from 'node:module'
import {createHash} from 'node:crypto'
import {Duplex} from 'node:stream'
import fs from 'node:fs'
import {listener} from './link.mjs'
import {advertiseP2p,p2pMember} from './scope.mjs'
const {limits,p2p}=JSON.parse(fs.readFileSync(new URL('transport.json',import.meta.url)))
const alpn=Buffer.from(p2p.alpn)
const timeout=async(job,ms)=>{
  let timer
  try{return await Promise.race([job,new Promise((_,fail)=>{timer=setTimeout(()=>fail(new Error('Timeout')),ms).unref()})])}
  finally{clearTimeout(timer)}
}
// rc.4's opaque login fingerprint links the outer key and inner cookie. The
// original Host still checks the full MAC, expiry, host, permissions and epoch.
function matches(cookie,login){
  const value=cookie.slice(cookie.indexOf('=')+1)
  if(value.startsWith('v3.')){
    try{return JSON.parse(Buffer.from(value.split('.')[1],'base64url')).loginKey===login}catch{return false}
  }
  return createHash('sha256').update('dsh-client-remote-connection/browser-login\0').update(value).digest('base64url')===login
}
class Wire extends Duplex{
  constructor(pair){
    super({highWaterMark:32768})
    this.rx=pair.recv;this.tx=pair.send
    this.on('error',()=>this.destroy())
  }
  _read(){
    this.rx.read(32768).then(b=>{
      if(!this.destroyed)this.push(b.length?Buffer.from(b):null)
    }).catch(()=>this.destroy())
  }
  _write(data,_,done){timeout(this.tx.writeAll(data),20000).then(()=>done(),done)}
  setTimeout(){return this}
  setNoDelay(){return this}
  setKeepAlive(){return this}
}
export async function startP2p({identity,target,ipv4,secret,relay='',port=p2p.port,
    binding=createRequire(import.meta.url)('./iroh.node'),onFailure=()=>{},observe}){
  const b=binding.Endpoint.builder()
  b.applyMinimal()
  b.relayMode(relay?binding.RelayMode.customFromUrls([relay]):binding.RelayMode.disabled())
  b.secretKey(secret);b.alpns([alpn])
  b.bindAddr(ipv4+':'+port);b.bindAddr('[::1]:0')
  const ep=await b.bind(),server=ep.id().toString()
  const addresses=ep.boundSockets().filter(a=>a.startsWith(ipv4+':'))
  if(!addresses.length||ep.boundSockets().some(a=>!a.startsWith(ipv4+':')&&!a.startsWith('[::1]:'))){
    await ep.close();throw new Error('Unexpected interface')
  }
  const info={server,addresses,relay},active=new Map()
  let stopped=false,pending=0
  function review(){
    for(const [key,row] of active)if(p2pMember(key)?.login!==row.login)row.drop()
  }
  const stop=async()=>{
    if(stopped)return
    stopped=true;advertiseP2p(null)
    for(const row of active.values())row.drop()
    await ep.close()
  }
  async function admit(incoming){
    let connection,wire,tls,key,closed=false
    const drop=()=>{
      if(closed)return
      closed=true
      if(active.get(key)?.drop===drop)active.delete(key)
      wire?.destroy();tls?.close();connection?.close(0n,Buffer.alloc(0))
    }
    try{
      const accepting=await incoming.accept()
      const job=accepting.connect()
      job.then(c=>{if(closed)c.close(0n,Buffer.alloc(0))},()=>{})
      connection=await timeout(job,7000)
      key=connection.remoteId().toString()
      const member=p2pMember(key)
      if(!member||stopped||!Buffer.from(connection.alpn()).equals(alpn))return drop()
      if(!active.has(key)&&active.size>=limits.devices)return drop()
      const pair=await timeout(connection.acceptBi(),7000)
      if(stopped||p2pMember(key)?.login!==member.login)return drop()
      if(!active.has(key)&&active.size>=limits.devices)return drop()
      active.get(key)?.drop()
      active.set(key,{drop,login:member.login})
      wire=new Wire(pair)
      wire.once('close',drop)
      connection.closed().then(drop,drop)
      observe?.(connection,wire)
      tls=listener(identity,{...target,acceptCookie:c=>matches(c,member.login)},()=>true)
      tls.on('error',drop)
      tls.emit('connection',wire)
    }catch{drop()}
  }
  advertiseP2p(info,review)
  ;(async()=>{
    while(!stopped){
      const incoming=await ep.acceptNext()
      if(!incoming)break
      if(stopped||pending>=limits.devices+4){await incoming.refuse().catch(()=>{});continue}
      pending++
      admit(incoming).finally(()=>pending--)
    }
  })().catch(()=>{}).finally(()=>{if(!stopped)stop().catch(()=>{}).finally(onFailure)})
  return {info,stop}
}
