// Optional, single-computer rendezvous. The proxy only ever pairs two outbound
// WebSockets. It never accepts a destination, a DSH request, or a machine key.
import {WebSocket,WebSocketServer,createWebSocketStream} from 'ws'
import net from 'node:net'
import http from 'node:http'
import {fileURLToPath} from 'node:url'
import {timingSafeEqual} from 'node:crypto'
import {policy} from './admission.mjs'
const path='/dshrez/v1'
const roomPattern=/^[a-f0-9]{32}$/
const welcome='ready-v1'
export function rendezvous(server,room) {
  if(!roomPattern.test(room))throw new Error('Provide one 32-hex-character room code.')
  const gateway=new WebSocketServer({noServer:true,perMessageDeflate:false,maxPayload:262144})
  let waiting,paired=0
  server.on('upgrade',(r,s,head)=>{
    if(r.url!==path||r.headers.origin||r.headers.cookie||r.headers.authorization||gateway.clients.size>=policy.devices*2+8)return s.destroy()
    gateway.handleUpgrade(r,s,head,client=>{
      let other
      client.alive=true
      client.on('pong',()=>{client.alive=true})
      const deadline=setTimeout(()=>client.terminate(),6500).unref()
      client.on('error',()=>client.terminate())
      client.on('close',()=>{
        clearTimeout(deadline)
        if(waiting===client)waiting=null
        if(client.handset)paired--
        other?.terminate()
      })
      client.once('message',(raw,binary)=>{
        if(binary||raw.length>100)return client.terminate()
        let m
        try{m=JSON.parse(raw)}catch{return client.terminate()}
        if(m?.v!==1||typeof m.room!=='string'||!roomPattern.test(m.room)||
            !timingSafeEqual(Buffer.from(m.room),Buffer.from(room)))return client.terminate()
        if(m.role==='host'&&!waiting&&paired<policy.devices){
          const host=waiting=client;clearTimeout(deadline)
          client.send('waiting-v1')
          client.attach=peer=>{other=peer}
        }else if(m.role==='phone'&&waiting?.readyState===1&&paired<policy.devices){
          const host=waiting,phone=client;waiting=null;paired++;client.handset=true;other=host;host.attach(phone)
          clearTimeout(deadline)
          host.send(welcome);phone.send(welcome)
        }else return client.terminate()
        client.on('message',(chunk,isBinary)=>{
          if(!isBinary||other?.readyState!==1||other.bufferedAmount>2097152)return client.terminate()
          // Backpressure only this pair, never the room or a different peer.
          if(other.bufferedAmount>262144)client.pause()
          other.send(chunk,{binary:true},err=>{
            if(err)return client.terminate()
            if(client.isPaused&&other.bufferedAmount<65536)client.resume()
          })
        })
      })
    })
  })
  const timer=setInterval(()=>{
    for(const s of gateway.clients){
      if(!s.alive){s.terminate();continue}
      s.alive=false;s.ping()
    }
  },25000).unref()
  server.on('close',()=>clearInterval(timer))
  return gateway
}
// No application data or device credentials are added to the outer connection.
export function outbound(origin,pin,pipe,status,options={}){
  const url=new URL(path,origin);url.protocol='wss:'
  const sockets=new Set()
  let active=true,failures=0,standby,timer
  function replenish(ms=0){
    if(!active||standby||timer||sockets.size>=policy.devices)return
    timer=setTimeout(()=>{timer=null;open()},ms).unref()
  }
  function open(){
    if(!active||standby||sockets.size>=policy.devices)return
    let joined=false,waiting=false,last=Date.now(),local
    const ws=standby=new WebSocket(url,{...options,followRedirects:false,rejectUnauthorized:true,perMessageDeflate:false,
        maxPayload:262144,handshakeTimeout:9000})
    sockets.add(ws)
    let stable
    const ping=setInterval(()=>{
      if(Date.now()-last>50000||(!waiting&&Date.now()-last>12000))return ws.terminate()
      if(ws.readyState===1)ws.ping()
    },18000).unref()
    ws.on('pong',()=>{last=Date.now()})
    ws.once('open',()=>ws.send(JSON.stringify({v:1,role:'host',room:pin.slice(0,32)})))
    ws.on('error',()=>ws.terminate())
    ws.on('close',()=>{
      clearInterval(ping);clearTimeout(stable);local?.destroy()
      sockets.delete(ws)
      if(standby===ws)standby=null
      if(!active)return
      if(joined){
        // An established pair ending has no effect on the other pairs.
        replenish()
      }else{
        status(false)
        if(failures<policy.retries)replenish(1000*3**failures++ + Math.floor(Math.random()*250))
      }
    })
    ws.once('message',(raw,binary)=>{
      if(binary||raw.toString()!=='waiting-v1')return ws.terminate()
      waiting=true;status(true);stable=setTimeout(()=>{failures=0},30000).unref()
      ws.once('message',(data,isBinary)=>{
        if(isBinary||data.toString()!==welcome)return ws.terminate()
        joined=true;standby=null;failures=0;replenish()
        local=net.createConnection(pipe)
        const stream=createWebSocketStream(ws,{highWaterMark:32768})
        local.on('error',()=>ws.terminate());stream.on('error',()=>local.destroy())
        local.on('close',()=>ws.terminate())
        stream.pipe(local);local.pipe(stream)
      })
    })
  }
  open()
  return ()=>{active=false;clearTimeout(timer);for(const ws of sockets)ws.terminate()}
}
if(process.argv[1]===fileURLToPath(import.meta.url)&&process.argv[2]==='serve'){
  // Only for a separately managed server behind its own HTTPS reverse proxy.
  const server=http.createServer((_,res)=>res.writeHead(404).end())
  rendezvous(server,(process.env.DSHREZ_ROOM||'').replaceAll(' ','').toLowerCase())
  server.listen(32086,'127.0.0.1')
}
