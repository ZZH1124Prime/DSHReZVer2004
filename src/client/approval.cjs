// One authenticated DSH owner event stream. Never reconstruct an approval from disk.
const WebSocket = require('ws')
const { randomUUID } = require('node:crypto')
const { readFileSync } = require('node:fs')
const config = JSON.parse(readFileSync(0,'utf8'))
if (!Number.isInteger(config.port) || config.port<1024 || config.port>65535) process.exit(2)
const origin = 'http://127.0.0.1:'+config.port
const socket = new WebSocket('ws://127.0.0.1:'+config.port+'/api/remote.mux',
  {origin,headers:{cookie:config.cookie},followRedirects:false,maxPayload:8*1024*1024})
const streamId = randomUUID()
const entries = new Map()
let clientId, finished=false, sending=false, settle
function close(result) {
  if (finished) return
  finished=true
  clearTimeout(settle)
  clearTimeout(timeout)
  if (result) process.stdout.write(JSON.stringify(result))
  else process.exitCode=2
  socket.terminate()
}
const timeout=setTimeout(()=>close(),8000)
socket.on('error',()=>close())
socket.on('close',()=>close())
socket.on('open',()=>socket.send(JSON.stringify({type:'open',streamId,endpoint:'$events',payload:{args:{}}})))
socket.on('message',raw=>{
  try {
    const msg=JSON.parse(raw)
    if (msg.streamId!==streamId || msg.type!=='item') return close()
    const frame=msg.value
    if (frame.type==='ready') {
      if (clientId || typeof frame.clientId!=='string') return close()
      clientId=frame.clientId
      settle=setTimeout(()=>{if(!sending)close(config.decision?null:{pending:[...entries.values()]})},1000)
    } else if (frame.type==='cancel') {
      entries.delete(frame.eventId)
    } else if (clientId && frame.type==='waterfall' && frame.event==='approval/request' &&
                frame.agentId===config.sid && typeof frame.eventId==='string') {
      const {toolName,callId,reason}=frame.request
      entries.set(frame.eventId,{event:frame.eventId,toolName,callId,reason})
      if (!sending && config.event===frame.eventId && ['allowed-once','rejected'].includes(config.decision)) {
        sending=true
        void answer(frame.eventId).catch(()=>close())
      }
    }
  } catch { close() }
})
async function answer(eventId) {
  const rpcId=randomUUID(), method='$events/result'
  const args={clientId,eventId,outcome:{kind:'result',value:config.decision}}
  const res=await fetch(origin+'/api/'+method,{method:'POST',redirect:'error',
    signal:AbortSignal.timeout(5000),headers:{cookie:config.cookie,'content-type':'application/json'},
    body:JSON.stringify({type:'client-request',rpcId,method,payload:{args}})})
  const rpc=await res.json()
  if(!res.ok || rpc.rpcId!==rpcId || rpc.result?.ok!==true)return close()
  // Another UI may have answered first. Only the durable approval/decided event proves the outcome.
  close({submitted:true,event:eventId,decision:config.decision,verify:'show 会话中的 approval_decisions 为准'})
}
