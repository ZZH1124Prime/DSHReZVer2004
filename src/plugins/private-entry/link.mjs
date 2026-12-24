// Only the bounded phone RPCs and two existing subscriptions may cross this
// adapter. Never forward a raw HTTP request, caller-supplied headers or owner URLs.
import fs from 'node:fs'
import http from 'node:http'
import https from 'node:https'
import {WebSocket,WebSocketServer} from 'ws'
const contract=JSON.parse(fs.readFileSync(new URL('transport.json',import.meta.url)))
export const {port,serverName}=contract
const ua='DSHReZVer2004/1.0 (Linux; Android; Mobile)'
const credential=/^dsh-remote-[A-Za-z0-9_-]{43}=v[23][.][A-Za-z0-9_-]{1,4096}[.][A-Za-z0-9_-]{43}$/
const uuid=x=>typeof x==='string'&&/^[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}$/.test(x)
function admit(s,{origin,port,acceptCookie}) {
  const headers={'Host':new URL(origin).host,'User-Agent':ua}
  const agent=new http.Agent({keepAlive:true,maxSockets:4,maxFreeSockets:2,timeout:12000})
  const requests=new Map()
  const pages=new Set()
  let feed,stream,at=Date.now(),n=0,verified=false
  const send=msg=>{
    if(s.readyState!==WebSocket.OPEN)return
    if(s.bufferedAmount>contract.maxStream)return s.terminate()
    s.send(JSON.stringify(msg))
  }
  const lifetime=setInterval(()=>{
    if(!s.alive||!verified&&Date.now()-s.start>45000)return s.terminate()
    s.alive=false;s.ping()
  },20000).unref()
  s.start=Date.now();s.alive=true
  s.on('pong',()=>{s.alive=true})
  s.on('error',()=>s.terminate())
  s.on('close',()=>{
    clearInterval(lifetime);feed?.terminate()
    for(const r of requests.values())r.destroy()
    requests.clear();agent.destroy()
  })
  s.on('message',(data,binary)=>{
    try{
      if(binary)throw 0
      const {v,id,kind,cookie='',route,body}=JSON.parse(data)
      if(v!==contract.version||!uuid(id)||requests.has(id)||pages.has(id))throw 0
      if(Date.now()-at>10000){n=0;at=Date.now()}
      if(++n>440)throw 0
      // Opt-in history pages only. One bounded chunk at a time leaves
      // room for pongs, live output and approvals on a slow RFCOMM link.
      const sliced=route==='/api/session/page'&&body?.payload?.args?.window
      const answer=(status,value={},issued)=>{
        if(!sliced||status!==200)return send({id,status,body:value,issued})
        const raw=JSON.stringify(value)
        if(raw.length<=4096)return send({id,status,body:value})
        pages.add(id)
        let from=0,n=0
        function next(error){
          if(error||s.readyState!==WebSocket.OPEN||from>=raw.length){pages.delete(id);return}
          if(s.bufferedAmount>contract.maxStream)return s.terminate()
          let to=Math.min(from+4096,raw.length)
          if(to<raw.length&&raw.charCodeAt(to)>=0xdc00&&raw.charCodeAt(to)<=0xdfff)to--
          const part=raw.slice(from,to)
          from=to
          s.send(JSON.stringify({id,part,n:n++,last:from===raw.length}),next)
        }
        next()
      }
      if(kind==='close'){if(id===stream){stream=null;feed?.terminate();feed=null}return}
      if(acceptCookie&&(!credential.test(cookie)||!acceptCookie(cookie)))return s.terminate()
      if(kind==='open'){
        if(typeof cookie!=='string'||!credential.test(cookie)||!Array.isArray(body)||body.length<2||body.length>4||
           !body.every((f,i)=>f?.type==='open'&&uuid(f.streamId)&&(i<2?f.endpoint===contract.subscriptions[i]:
             f.endpoint==='session/follow'&&Number.isSafeInteger(f.payload?.args?.completionAfter))))throw 0
        feed?.terminate();stream=id
        const ws=feed=new WebSocket('ws://127.0.0.1:'+port+'/api/remote.mux',{
          headers:{...headers,Origin:origin,Cookie:cookie},handshakeTimeout:7000,
          perMessageDeflate:false,maxPayload:contract.maxStream,followRedirects:false})
        ws.on('error',()=>ws.terminate())
        ws.on('open',()=>{if(ws===feed)for(const f of body)ws.send(JSON.stringify(f))})
        ws.on('message',raw=>{
          if(ws!==feed)return
          try{send({id,item:JSON.parse(raw)})}catch{ws.terminate()}
        })
        ws.on('close',()=>{if(ws===feed){feed=null;send({id,end:true})}})
        return
      }
      if(kind!=='post'||!body||typeof body!=='object'||Array.isArray(body)||requests.size+pages.size>=4)throw 0
      const pairing=route==='/pairing/request'||route==='/pairing/status'
      if(pairing?cookie!=='':!(typeof cookie==='string'&&credential.test(cookie)&&
        typeof route==='string'&&route==='/api/'+body.method&&contract.routes.includes(body.method)))return answer(422)
      const packet=Buffer.from(JSON.stringify(body))
      if(packet.length>contract.maxRequest)return answer(413)
      const r=http.request({host:'127.0.0.1',port,method:'POST',path:route,agent,headers:{
        ...headers,'Content-Type':'application/json','Content-Length':packet.length,...(pairing?{}:{Cookie:cookie})}})
      requests.set(id,r)
      const timer=setTimeout(()=>r.destroy(),sliced?35000:11500).unref()
      const done=(...args)=>{clearTimeout(timer);if(requests.delete(id))answer(...args)}
      r.on('error',()=>done(503))
      r.on('response',res=>{
        const parts=[];let size=0
        res.on('error',()=>done(502))
        res.on('data',part=>{
          if((size+=part.length)>contract.maxReply){done(413);res.destroy()}else parts.push(part)
        })
        res.on('end',()=>{
          if(res.statusCode!==200)return done(res.statusCode)
          try{
            let issued
            if(route==='/pairing/status'){
              issued=res.headers['set-cookie']?.[0]
              if(!issued||!credential.test(issued.split(';')[0]))return done(502)
            }
            if(!pairing||issued)verified=true
            done(200,JSON.parse(Buffer.concat(parts)),issued)
          }catch{done(502)}
        })
      })
      r.end(packet)
    }catch{s.terminate()}
  })
}
// The factory also accepts a loopback-only test connector. No configuration
// field can supply a bind address, an upstream URL or an arbitrary port.
export function listener(identity,target,permit){
  const server=https.createServer({key:identity.key,cert:identity.cert,minVersion:'TLSv1.2',handshakeTimeout:7000,
      headersTimeout:8000,requestTimeout:10000,maxHeaderSize:4096},(_,r)=>r.writeHead(404).end())
  server.maxConnections=contract.limits.devices*2+12;server.setTimeout(65000,s=>s.destroy())
  server.prependListener('connection',sock=>{if(!permit(sock))sock.destroy()})
  const mux=new WebSocketServer({noServer:true,maxPayload:contract.maxRequest+8192,perMessageDeflate:false})
  server.on('upgrade',(req,sock,head)=>{
    if(req.url!==contract.path||req.headers.origin||req.headers.cookie||req.headers.authorization||
       req.headers.host!==contract.serverName||mux.clients.size>=contract.limits.devices*2+4)return sock.destroy()
    mux.handleUpgrade(req,sock,head,ws=>admit(ws,target))
  })
  server.on('close',()=>{for(const client of mux.clients)client.terminate();mux.close()})
  return server
}
