// All carriers terminate at the same Host. The key is the verified device
// in the Host directory. Neither a label nor a socket is an identity.
import fs from 'node:fs'
export const policy=Object.freeze(JSON.parse(fs.readFileSync(new URL('transport.json',import.meta.url))).limits)
export class Capacity extends Error {
  constructor(kind){super('Private capacity');this.kind=kind}
}
export class Admission {
  #members=new Map()
  #ready=new Set()
  #active=0
  attach(d){
    if(d.revoked)throw new Error('Revoked')
    let entry=this.#members.get(d.device)
    if(!entry){
      if(this.#members.size>=policy.devices)throw new Capacity('devices')
      entry={id:d.device,peers:new Set(),queue:[],inUse:0}
      this.#members.set(d.device,entry)
    }
    entry.peers.add(d)
    return entry
  }
  #collect(e){
    if(!e.queue.length)this.#ready.delete(e)
    if(!e.inUse&&!e.queue.length&&!e.peers.size)this.#members.delete(e.id)
  }
  detach(d){
    const e=this.#members.get(d.device)
    if(!e||!e.peers.delete(d))return
    for(const ticket of [...e.queue])if(ticket.d===d)ticket.cancel()
    this.#collect(e)
  }
  #dispatch(){
    // FIFO within a device, round robin between devices. Stream subscriptions
    // use the same identity gate but never hold a finite RPC worker.
    while(this.#active<policy.running&&this.#ready.size){
      const e=this.#ready.values().next().value
      this.#ready.delete(e)
      const ticket=e.queue.shift()
      ticket.cleanup()
      e.inUse++;this.#active++
      if(e.queue.length&&e.inUse<policy.perDevice)this.#ready.add(e)
      let done=false
      ticket.resolve(()=>{
        if(done)return
        done=true;e.inUse--;this.#active--
        if(e.queue.length)this.#ready.add(e)
        this.#collect(e)
        this.#dispatch()
      })
    }
  }
  take(d,peer,signal){
    if(peer.signal.aborted||signal.aborted)throw new Error('Closed')
    const e=this.attach(d)
    if(e.queue.length>=policy.waiting)throw new Capacity('queue')
    return new Promise((resolve,reject)=>{
      const stopped=()=>{
        const i=e.queue.indexOf(ticket)
        if(i<0)return
        e.queue.splice(i,1);ticket.cleanup();this.#collect(e)
        reject(new Capacity('queue'))
      }
      const deadline=setTimeout(stopped,policy.queueMs)
      const ticket={d,resolve,cancel:stopped,cleanup(){
        clearTimeout(deadline);signal.removeEventListener('abort',stopped)
        peer.signal.removeEventListener('abort',stopped)
      }}
      signal.addEventListener('abort',stopped,{once:true})
      peer.signal.addEventListener('abort',stopped,{once:true})
      e.queue.push(ticket)
      if(e.inUse<policy.perDevice)this.#ready.add(e)
      this.#dispatch()
    })
  }
  get usage(){
    return {devices:this.#members.size,running:this.#active,waiting:[...this.#members.values()].reduce((n,e)=>n+e.queue.length,0)}
  }
}
