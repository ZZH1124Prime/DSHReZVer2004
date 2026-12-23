// Test-only Cordis plugin. The test supervisor fixes the exact candidate before
// submission. This is deliberately not a public or paired API.
import fs from 'node:fs'
import assert from 'node:assert/strict'
import {singleTask} from './host-scope.mjs'
export default class Probe {
  constructor(ctx){
    const dir=process.env.REZ_SCOPE_TEST
    assert(dir && process.env.HOME===dir && process.env.QA_LOG===dir+'/egress')
    const log=msg=>fs.appendFileSync(dir+'/checks',msg+'\n')
    let target,a,grant,expired,revoked,clock=0
    const call=(action,overrides={})=>JSON.stringify({...grant,action,...overrides})
    const denied={ok:false,code:'denied'}
    const check=(packet,expected)=>assert.deepEqual(a.handle(packet),expected)
    log('loaded')
    ctx.on('session/disposed',s=>{if(s.id===target?.sessionId)a.revoke()})
    ctx.on('session/event',(s,e)=>{
      try{
        if(!target && e.type==='turn/start' && fs.existsSync(dir+'/target')){
          target=JSON.parse(fs.readFileSync(dir+'/target','utf8'))
          a=singleTask(target)
          expired=singleTask(target,1000,()=>clock)
          revoked=singleTask(target)
        }
        if(!target || s.id!==target.sessionId)return
        for(const gate of [a,expired,revoked])gate.observe(s,e)
        if(e.type==='user/message' && e.data.source?.kind==='user'){
          if(!grant){
            grant=a.issue()
            assert(grant && grant.requestId===target.requestId)
            assert.equal(a.issue(),null)
            check(call('status'),{ok:true,state:'running',canStop:false})
            check(call('stop'),{ok:false,code:'atomic-cancel-unavailable'})
            for(const alt of [{sessionId:'other'},{hostId:'other'},{requestId:'other'},
              {generation:grant.generation+1},{proof:'0'.repeat(64)},{extra:true}]){
              for(const op of ['status','stop'])check(call(op,alt),denied)
            }
            for(const op of ['prompt','session/cancel','list','approve','settings'])check(call(op),denied)
            check('{}',denied)
            const old=expired.issue(), withdrawn=revoked.issue()
            assert(old && withdrawn)
            assert.equal(expired.handle(call('status',old)).ok,true)
            assert.equal(revoked.handle(call('status',withdrawn)).ok,true)
            clock=1000
            revoked.revoke()
            for(const op of ['status','stop']){
              assert.deepEqual(expired.handle(call(op,old)),denied)
              assert.deepEqual(revoked.handle(call(op,withdrawn)),denied)
            }
            log('A: status only, active stop unsupported, wrong scope, expiry, revocation and extra actions denied')
          }else{
            assert.notEqual(e.data.source.rpcId,grant.requestId)
            check(call('stop'),{ok:false,code:'task-ended'})
            check(call('stop',{requestId:e.data.source.rpcId}),denied)
            check(call('status'),{ok:true,state:'completed',canStop:false})
            log('B: late A stop refused during B, B request denied, A receipt retained')
          }
        }else if(e.type==='turn/start' && grant){
          assert(e.seq>grant.generation)
          check(call('stop'),{ok:false,code:'task-ended'})
          check(call('stop',{generation:e.seq}),denied)
          log('B: old stop at new turn boundary and generation swap refused')
        }else if(e.type==='turn/end' && grant){
          check(call('status'),{ok:true,state:'completed',canStop:false})
          log('terminal: completed')
        }
      }catch(err){
        log('FAIL '+(err.stack?.split('\n').find(x=>x.includes('probe.mjs:'))?.match(/probe\.mjs:\d+/)?.[0]||'assertion'))
      }
    })
  }
}
