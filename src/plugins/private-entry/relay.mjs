// Optional, single-computer rendezvous. The proxy only ever pairs two outbound
// WebSockets. It never accepts a destination, a DSH request, or a machine key.
import {WebSocket,WebSocketServer,createWebSocketStream} from 'ws'
import net from 'node:net'
import http from 'node:http'
import {fileURLToPath} from 'node:url'
import {timingSafeEqual} from 'node:crypto'
const path='/dshrez/v1'
const roomPattern=/^[a-f0-9]{32}$/
const welcome='ready-v1'
export function rendezvous(server,room) {
  if(!roomPattern.test(room))throw new Error('Provide one 32-hex-character room code.')
  const gateway=new WebSocketServer({noServer:true,perMessageDeflate:false,maxPayload:262144})
  let host,phone
  server.on('upgrade',(r,s,head)=>{
    if(r.url!==path||r.headers.origin||r.headers.cookie||r.headers.authorization||gateway.clients.size>=12)return s.destroy()
    gateway.handleUpgrade(r,s,head,client=>{
      let other
      client.alive=true
      client.on('pong',()=>{client.alive=true})
      const deadline=setTimeout(()=>client.terminate(),6500).unref()
      client.on('error',()=>client.terminate())
      client.on('close',()=>{
        clearTimeout(deadline)
        if(host===client)host=null
        if(phone===client)phone=null
        other?.terminate()
      })
      client.once('message',(raw,binary)=>{
        if(binary||raw.length>100)return client.terminate()
        let m
        try{m=JSON.parse(raw)}catch{return client.terminate()}
        if(m?.v!==1||typeof m.room!=='string'||!roomPattern.test(m.room)||
            !timingSafeEqual(Buffer.from(m.room),Buffer.from(room)))return client.terminate()
        if(m.role==='host'&&!host){
          host=client;clearTimeout(deadline)
          client.send('waiting-v1')
          client.attach=peer=>{other=peer}
        }else if(m.role==='phone'&&host&&!phone&&host.readyState===1){
          phone=client;other=host;host.attach(phone)
          clearTimeout(deadline)
          host.send(welcome);phone.send(welcome)
        }else return client.terminate()
        client.on('message',(chunk,isBinary)=>{
          if(!isBinary||other?.readyState!==1||other.bufferedAmount>2097152)return client.terminate()
          other.send(chunk,{binary:true})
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
  let active=true,delay=1200,session,timer
  function open(){
    if(!active)return
    let joined=false,waiting=false,last=Date.now(),local
    const ws=session=new WebSocket(url,{...options,followRedirects:false,rejectUnauthorized:true,perMessageDeflate:false,
        maxPayload:262144,handshakeTimeout:9000})
    const ping=setInterval(()=>{
      if(Date.now()-last>50000||(!waiting&&Date.now()-last>12000))return ws.terminate()
      if(ws.readyState===1)ws.ping()
    },18000).unref()
    ws.on('pong',()=>{last=Date.now()})
    ws.once('open',()=>ws.send(JSON.stringify({v:1,role:'host',room:pin.slice(0,32)})))
    ws.on('error',()=>ws.terminate())
    ws.on('close',()=>{
      clearInterval(ping);local?.destroy()
      if(!active)return
      status(false)
      if(joined)delay=650
      timer=setTimeout(open,delay+Math.floor(Math.random()*250)).unref()
      delay=Math.min(60000,delay*2)
    })
    ws.once('message',(raw,binary)=>{
      if(binary||raw.toString()!=='waiting-v1')return ws.terminate()
      delay=1200;waiting=true;status(true)
      ws.once('message',(data,isBinary)=>{
        if(isBinary||data.toString()!==welcome)return ws.terminate()
        joined=true
        local=net.createConnection(pipe)
        const stream=createWebSocketStream(ws,{highWaterMark:32768})
        local.on('error',()=>ws.terminate());stream.on('error',()=>local.destroy())
        local.on('close',()=>ws.terminate())
        stream.pipe(local);local.pipe(stream)
      })
    })
  }
  open()
  return ()=>{active=false;clearTimeout(timer);session?.terminate()}
}
if(process.argv[1]===fileURLToPath(import.meta.url)&&process.argv[2]==='serve'){
  // Only for a separately managed server behind its own HTTPS reverse proxy.
  const server=http.createServer((_,res)=>res.writeHead(404).end())
  rendezvous(server,(process.env.DSHREZ_ROOM||'').replaceAll(' ','').toLowerCase())
  server.listen(32086,'127.0.0.1')
}
