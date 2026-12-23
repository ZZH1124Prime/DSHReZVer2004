// 30 authenticated devices, independent paths, saturated queues and aborts.
import assert from 'node:assert/strict'
import {Admission,policy} from '../src/plugins/private-entry/admission.mjs'
import {setImmediate as pause} from 'node:timers/promises'
import fs from 'node:fs'
const q=new Admission()
const ids=Array.from({length:30},(_,device)=>({device,signal:new AbortController().signal}))
const old={device:0,signal:new AbortController().signal}
for(const d of ids)q.attach(d)
q.attach(old)
assert.throws(()=>q.attach({device:30}),e=>e.kind==='devices')
q.detach(old)
assert.equal(q.usage.devices,30)
const slow=ids[0],block=[]
for(let i=0;i<policy.perDevice;i++)block.push(await q.take(slow,slow,slow.signal))
const abort=new AbortController()
const waiting=Array.from({length:policy.waiting},()=>q.take(slow,slow,abort.signal))
assert.throws(()=>q.take(slow,slow,abort.signal),e=>e.kind==='queue')
const independent=await q.take(ids[1],ids[1],ids[1].signal);independent()
abort.abort();await Promise.all(waiting.map(p=>assert.rejects(p)))
block.forEach(release=>release())
const total=Number(process.argv[2]||800)
const counter=ids.map(()=>0)
function sample(round){
  const m=process.memoryUsage()
  console.log(JSON.stringify({round,...q.usage,fd:fs.readdirSync('/proc/self/fd').length,threads:fs.readdirSync('/proc/self/task').length,rss:m.rss,heap:m.heapUsed}))
}
sample(0)
for(let r=0;r<total;r++){
  await Promise.all(ids.flatMap(d=>[0,1,2].map(async i=>{
    const done=await q.take(d,d,d.signal)
    try{
      assert.equal(counter[d.device]++,r*3+i)
      if(d.device===0||i===2)await pause()
      assert(q.usage.running<=policy.running)
    }finally{done()}
  })))
  if((r+1)%200===0)sample(r+1)
}
for(const d of ids)q.detach(d)
assert.deepEqual(q.usage,{devices:0,running:0,waiting:0})
console.log('PASS 30 slots, same identity on two carriers, excess denied, abort, independent slow consumer, FIFO, drained',total*90)
