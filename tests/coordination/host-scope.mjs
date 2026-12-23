// Isolated rc.4 adapter. Trusted Host code supplies a pre-authorized task and
// committed session events. Only the opaque grant may cross to a delegate.
// No gateway, controller, user cookie, list, prompt, approval or cancel handle.
import { randomBytes, timingSafeEqual } from 'node:crypto'

export function singleTask({hostId,sessionId,requestId}, ttlMs=30_000, now=()=>performance.now()) {
  const ids=[hostId,sessionId,requestId]
  if(!ids.every(v=>typeof v==='string' && /^[\w.-]{1,180}$/.test(v)) ||
     !Number.isSafeInteger(ttlMs) || ttlMs<1 || ttlMs>60_000) throw Error('invalid delegation')
  const expiry=now()+ttlMs, wallExpiry=Date.now()+ttlMs
  const secret=randomBytes(32)
  let source, generation, turn, state, issued=false, revoked=false
  function revoke(){revoked=true;secret.fill(0);source=undefined}
  function valid(){
    if(!revoked && !(now()<expiry && Date.now()<wallExpiry))revoke()
    return !revoked
  }
  // One open turn, one exact committed user request. A retry, mixed input or
  // replacement object must never silently rebind this grant to another task.
  function observe(session,e){
    if(!valid() || session.id!==sessionId || (state && state!=='running'))return
    if(source && session!==source)return revoke()
    if(e.type==='turn/start'){
      if(source || !Number.isSafeInteger(e.seq) || e.seq<0 || !Number.isSafeInteger(e.data.turn))return revoke()
      source=session; generation=e.seq; turn=e.data.turn
    }else if(e.type==='user/message' && ['user','retry'].includes(e.data.source?.kind)){
      if(!source || state || e.seq<=generation || e.data.source.kind!=='user' || e.data.source.rpcId!==requestId)return revoke()
      state='running'
    }else if(e.type==='turn/end'){
      if(!state || e.seq<=generation || e.data.turn!==turn)return revoke()
      const reason=e.data.reason?.kind
      state=['completed','aborted','blocked','error','max-tokens'].includes(reason)?reason:'ended'
      source=undefined
    }
  }
  function issue(){
    if(!valid() || issued || state!=='running')return null
    issued=true
    return Object.freeze({hostId,sessionId,requestId,generation,proof:secret.toString('hex')})
  }
  function handle(wire){
    const denied={ok:false,code:'denied'}
    if(!valid() || !issued || typeof wire!=='string' || wire.length>1400)return denied
    let q
    try{q=JSON.parse(wire)}catch{return denied}
    if(!q || Object.keys(q).length!==6 || q.hostId!==hostId || q.sessionId!==sessionId ||
       q.requestId!==requestId || q.generation!==generation || typeof q.proof!=='string' ||
       !/^[0-9a-f]{64}$/.test(q.proof) || !timingSafeEqual(Buffer.from(q.proof,'hex'),secret))return denied
    if(q.action==='status')return {ok:true,state,canStop:false}
    if(q.action==='stop')return {ok:false,code:state==='running'?'atomic-cancel-unavailable':'task-ended'}
    return denied
  }
  return Object.freeze({observe,issue,handle,revoke})
}
