import assert from 'node:assert/strict'
import {mkdtempSync,rmSync,readFileSync,statSync,writeFileSync} from 'node:fs'
import {tmpdir} from 'node:os'
import {join,resolve} from 'node:path'
import {pathToFileURL} from 'node:url'
import {randomUUID} from 'node:crypto'
const dir=mkdtempSync(join(tmpdir(),'rez-password-'))
process.env.DSH_HOME=dir
process.env.DSHREZ_PRIVATE_ORIGIN='https://test.home.arpa'
const source=pathToFileURL(resolve(process.argv[2]||'src/plugins/private-entry/scope.mjs'))
const peer={signal:new AbortController().signal,principal:{kind:'owner'}}
const owner=(api,args)=>api.rpc({},'rez/mode',{args},peer.signal,peer)
try{
 const policy=join(dir,'rez-private-permits.v1.json')
 const old=randomUUID()
 writeFileSync(policy,JSON.stringify([[old,old]]),{mode:0o600})
 const api=await import(process.argv[3]?pathToFileURL(resolve(process.argv[3])):source)
 assert(!api.admit(old))
 const start=()=>api.authenticate('request',{method:'password-v1'},null,()=>true)
 assert.equal((await start()).code,409)
 assert(!api.privateOrigin('test.home.arpa','http://test.home.arpa'))
 assert(!api.privateOrigin('evil.home.arpa','https://test.home.arpa'))
 assert(api.privateOrigin('test.home.arpa','https://test.home.arpa'))
 const password=randomUUID()
 assert(!(await owner(api,{action:'set-password',password})).ok)
 api.desktop(peer)
 assert((await owner(api,{action:'set-password',password})).value.done)
 assert(!(await owner(api,{action:'set-password',password})).value.done)
 assert.equal(statSync(policy).mode&0o777,0o600)
 assert(!readFileSync(policy,'utf8').includes(password))
 const id=randomUUID()
 const redeem=async (hello,secret,issue=async()=>({device:id,cookie:'synthetic'}))=>{
    const {challenge,method,hostId}=hello
    return api.authenticate('status',{challenge,method,hostId,password:secret},issue,()=>true)
 }
 const hello=await start()
 assert.equal((await redeem({...hello,hostId:randomUUID()},password)).code,403)
 const valid=await start()
 const results=await Promise.all([redeem(valid,password),redeem(valid,password)])
 assert.deepEqual(results.map(x=>x.code).sort(),[200,403])
 assert(api.admit(id))
 const fresh=await import(source.href+'?restart')
 assert(fresh.admit(id)&&!fresh.admit(old))
 fresh.desktop(peer)
 assert.equal((await owner(fresh,{action:'password-status'})).value.hostId,valid.hostId)
 const current=await start()
 const clock=Date.now,stamp=clock()
 Date.now=()=>stamp+46000
 try{assert.equal((await redeem(current,password)).code,403)}finally{Date.now=clock}
 for(let i=0;i<5;i++)assert.equal((await redeem(await start(),randomUUID())).code,403)
 assert.equal((await start()).code,429)
 const active=process.argv[3]?fresh:api
 const pending=await owner(active,{action:'set-password',password:randomUUID()})
 assert(pending.value.done&&!active.admit(id))
 const restarted=await import(source.href+'?rotated')
 assert(!restarted.admit(id))
 console.log('PASS private origin, legacy denial, owner-only rotation, single-use challenge, host binding, restart, expiry and 5 failures rate limited')
}finally{rmSync(dir,{recursive:true,force:true})}
