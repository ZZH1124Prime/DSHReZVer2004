// Projection of rc.4's native model settings. No caller-selected settings path,
// credentials reference, URL change, secret lookup or provider replacement.
import {randomUUID} from 'node:crypto'
const PI='llm-pi-ai', DS='llm-deepseek'
const simple=(x,n)=>typeof x==='string'&&x.length>0&&x.length<=n&&x===x.trim()&&!/[\p{Cc}\p{Cf}]/u.test(x)&&!/^sk-/i.test(x)
const label=(x,id)=>simple(x,80)?x:id
export const modelId=x=>simple(x,192)&&/^[a-zA-Z0-9][a-zA-Z0-9_./:@+-]*$/.test(x)
const providerId=x=>simple(x,80)&&/^[\w.-]+$/.test(x)&&!Object.hasOwn(Object.prototype,x)&&x!=='prototype'
export const eligible=(p,m)=>providerId(p)&&modelId(m)
const exact=(o,...keys)=>o&&Object.getPrototypeOf(o)===Object.prototype&&Object.keys(o).length===keys.length&&keys.every(k=>Object.hasOwn(o,k))
function validOrigin(base){
  try{
    const u=new URL(base)
    return simple(base,512)&&u.protocol==='https:'&&!u.username&&!u.password&&!u.search&&!u.hash&&
      !base.includes('%')&&!base.endsWith('/')&&u.href===(u.pathname==='/'?base+'/':base)&&
      /^[a-z0-9.-]+\.[a-z]{2,63}$/.test(u.hostname)&&!/(?:^|\.)(?:localhost|local|arpa|internal|lan)$/.test(u.hostname)&&u.port!=='0'
  }catch{return false}
}
async function settings(call){
  const data=await call('settings/describe',{})
  const ns=id=>data.namespaces.find(v=>v.ns===id)
  return {pi:ns(PI),deep:ns(DS),writable:data.writable}
}
function source(config,pid){
  if(pid==='deepseek-official')return [config.deep,config.deep?.value.models,['models']]
  const profile=config.pi?.user?.providers?.[pid]
  return [config.pi,profile?.models,['providers',pid,'models']]
}
export async function book(call,option){
  const cfg=await settings(call)
  const {groups}=await call('models/catalog',{})
  const providers=[]
  for(const g of groups){
    if(!providerId(g.id))continue
    const [ns,rows]=source(cfg,g.id)
    const defs=new Map((rows||[]).map(m=>[m.id,m]))
    const models=g.models.filter(m=>modelId(m.id)).map(m=>{
      const def=defs.get(m.id)
      const entry={id:m.id,name:label(m.name,m.id),key:option(g.id,m.id)}
      if(Number.isSafeInteger(def?.contextWindow))entry.context=def.contextWindow
      if(Number.isSafeInteger(def?.maxTokens))entry.output=def.maxTokens
      return entry
    })
    providers.push({id:g.id,name:label(g.name,g.id),models,revision:cfg.writable&&Array.isArray(rows)?ns.revision:-1})
  }
  return {providers,revision:cfg.writable&&cfg.pi?cfg.pi.revision:-1}
}
export async function append(call,a,live){
  const {pid,model:m,profile:p,revision}=a
  if(!providerId(pid)||!Number.isSafeInteger(revision)||revision<0||
     !exact(m,'id','name','contextWindow','maxTokens')||!modelId(m.id)||!simple(m.name,80)||
     !Number.isSafeInteger(m.contextWindow)||m.contextWindow<128||m.contextWindow>16777216||
     !Number.isSafeInteger(m.maxTokens)||m.maxTokens<1||m.maxTokens>m.contextWindow-32)return 'invalid'
  const config=await settings(call)
  if(!config.writable)return 'refused'
  const [ns,rows,path]=source(config,pid)
  const {groups}=await call('models/catalog',{})
  const group=groups.find(g=>g.id===pid)
  let ref,operation
  if(p!==null){
    if(!exact(p,'name','api','baseURL','secret')||!/^[a-z][a-z0-9-]{0,47}$/.test(pid)||
       !simple(p.name,80)||!validOrigin(p.baseURL)||!['openai-completions','anthropic-messages'].includes(p.api)||
       typeof p.secret!=='string'||!/^[!-~]{8,512}$/.test(p.secret))return 'invalid'
    if(!config.pi||revision!==config.pi.revision||group||pid==='deepseek-official'||
      Object.hasOwn(config.pi.value.providers,pid)||Object.hasOwn(config.pi.user.providers??{},pid)||
      (await call('llm/listProviders',{})).some(x=>x.id===pid)||
      (await call('llm/listConfigurableProviders',{})).some(x=>x.provider===pid))return 'conflict'
    ref='REZ_'+randomUUID().replaceAll('-','').toUpperCase()+'_API_KEY'
    if((await call('credentials/describe',{refs:[ref]}))[ref]?.configured!==false)return 'refused'
    operation={op:'set',path:['providers',pid],value:{displayName:p.name,baseURL:p.baseURL,api:p.api,apiKeyEnv:ref,models:[m]}}
  }else{
    if(!group||!ns||ns.revision!==revision||!Array.isArray(rows)||rows.length>=512||
      rows.some(x=>x.id===m.id)||group.models.some(x=>x.id===m.id))return 'conflict'
    operation={op:'set',path,value:[...rows,m]}
  }
  // Same two-step write as the native custom provider card; never repeat
  // the first step when the second fails. A new reference is unique per write.
  live()
  const updated=await call('settings/mutate',{ns:ns.ns,ops:[operation],expectedRevision:revision})
  if(ref){
    try{
      const created=updated.user.providers[pid]
      if(created.apiKeyEnv!==ref||created.baseURL!==p.baseURL)return 'incomplete'
      live()
      await call('credentials/set',{ref,value:p.secret})
      if(!(await call('credentials/describe',{refs:[ref]}))[ref]?.configured)return 'incomplete'
    }catch{return 'incomplete'}
  }
  return (await call('models/catalog',{})).groups.some(g=>g.id===pid&&g.models.some(x=>x.id===m.id))?'applied':'conflict'
}
