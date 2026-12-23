// Linux adapter. TLS record transport and the finite RPC surface live in link.mjs.
import {port,serverName,listener} from './link.mjs'
export {listener}
import fs from 'node:fs'
import {isMainThread} from 'node:worker_threads'
import {X509Certificate} from 'node:crypto'
import {spawnSync,spawn} from 'node:child_process'
import os from 'node:os'
import path from 'node:path'
import {fileURLToPath} from 'node:url'
import {outbound} from './relay.mjs'
import {createSecureContext} from 'node:tls'
import {readPrivate,syncPath} from './posix-state.mjs'
function certificate(dir){
  const parent=path.dirname(dir)
  fs.mkdirSync(parent,{mode:0o700,recursive:true})
  const key=path.join(dir,'link.key'),cert=path.join(dir,'link.crt')
  const existing=fs.lstatSync(dir,{throwIfNoEntry:false})
  if(existing&&(!existing.isDirectory()||existing.uid!==process.getuid()||(existing.mode&0o077)))
    throw new Error('Identity directory unavailable')
  if(!existing||!fs.readdirSync(dir).length){
    // A crash or full disk must not install only one half of the TLS identity.
    // Rename the whole prepared directory. A non-empty existing pair always wins.
    const temp=fs.mkdtempSync(path.join(parent,'.link.'))
    let installed=false
    try{
      const config=path.join(temp,'identity.cnf')
      fs.writeFileSync(config,'[req]\ndistinguished_name=subject\n[subject]\n',{mode:0o600,flag:'wx'})
      const gen=spawnSync('/usr/bin/openssl',['req','-x509','-config','identity.cnf','-newkey','ec','-pkeyopt','ec_paramgen_curve:prime256v1',
        '-nodes','-days','3650','-sha256','-subj','/CN='+serverName,
        '-addext','subjectAltName=DNS:'+serverName,'-addext','basicConstraints=critical,CA:FALSE',
        '-addext','extendedKeyUsage=serverAuth','-keyout','link.key','-out','link.crt'],{cwd:temp,stdio:'ignore',timeout:8000})
      if(gen.status!==0)throw new Error('Identity unavailable')
      fs.unlinkSync(config)
      const k=path.join(temp,'link.key'),c=path.join(temp,'link.crt')
      for(const file of [k,c]){fs.chmodSync(file,0o600);syncPath(file)}
      createSecureContext({key:readPrivate(k),cert:readPrivate(c)})
      syncPath(temp)
      try{fs.renameSync(temp,dir);installed=true}
      catch(e){if(!['EEXIST','ENOTEMPTY'].includes(e.code))throw e}
      syncPath(parent)
    }finally{if(!installed)fs.rmSync(temp,{recursive:true,force:true})}
  }
  const pair={key:readPrivate(key),cert:readPrivate(cert)}
  createSecureContext(pair)
  return {...pair,pin:new X509Certificate(pair.cert).fingerprint256.replaceAll(':','').toLowerCase()}
}
const lan=x=>/^(10[.]|172[.](1[6-9]|2[0-9]|3[01])[.]|192[.]168[.])/.test(x)
export function addresses(){
  const entries=[]
  for(const [nic,rows] of Object.entries(os.networkInterfaces())){
    if(!/^[a-zA-Z0-9_-]{1,15}$/.test(nic)||!fs.existsSync('/sys/class/net/'+nic+'/device'))continue
    for(const r of rows)if(r.family==='IPv4'&&!r.internal&&lan(r.address)&&r.cidr){
      const mask=Number(r.cidr.split('/')[1])
      if(mask>=8&&mask<32)entries.push({nic,address:r.address,mask})
    }
  }
  return entries
}
function subnet(a,b,mask){
  const num=x=>x.split('.').reduce((s,v)=>(s<<8)|Number(v),0)
  return lan(b)&&(num(a)>>>32-mask)===(num(b)>>>32-mask)
}
export {certificate}
function boot(){
  const mode=process.env.DSHREZ_LINKS
  const runtime=path.join(process.env.XDG_RUNTIME_DIR,'dshrezver2004')
  const file=path.join(runtime,'nearby.json')
  const state={pid:process.pid,lan:[],bluetooth:false,discovery:false}
  function save(){
    try{fs.writeFileSync(file+'.new',JSON.stringify(state),{mode:0o600});fs.renameSync(file+'.new',file)}catch{}
  }
  const target={origin:process.env.DSHREZ_PRIVATE_ORIGIN,port:32084}
  let identity
  try{identity=certificate(path.join(os.homedir(),'.local/state/dshrezver2004/nearby'))
      state.pin=identity.pin;save()}catch{state.error='identity';save();return}
  const doBT=mode==='both'||mode==='bluetooth',doLAN=mode==='both'||mode==='lan'
  const pipe=path.join(runtime,'rfcomm.sock')
  let worker, retry, active, bt,registered=false
  let debounce
  function update(){
    clearTimeout(debounce)
    debounce=setTimeout(refresh,350).unref()
  }
  function refresh(){
    const ads=state.lan.map(x=>x.nic)
    const token=JSON.stringify([ads,registered])
    if(active===token){save();return}
    active=token
    if(worker){const old=worker;worker=null;old.stdin.destroy()}
    state.discovery=state.bluetooth=false;save()
    if(!ads.length&&!registered)return
    const proc=worker=spawn('/usr/bin/python3',['-I',fileURLToPath(new URL('radio.py',import.meta.url)),registered?pipe:'-',...ads],
      {stdio:['pipe','pipe','ignore'],env:{PATH:'/usr/bin:/bin',LANG:'C.UTF-8'}})
    proc.stdout.setEncoding('utf8')
    let text=''
    proc.stdout.on('data',chunk=>{
      text+=chunk
      const end=text.lastIndexOf('\n')
      if(end<0)return
      const line=text.slice(0,end);text=text.slice(end+1)
      if(worker!==proc)return
      if(line.includes('BT-OK'))state.bluetooth=true
      if(line.includes('NSD-OK'))state.discovery=true
      save()
    })
    proc.stdin.on('error',()=>{})
    proc.on('error',()=>{})
    proc.on('close',()=>{
      if(worker!==proc)return
      state.bluetooth=state.discovery=false;save();active=null
      clearTimeout(retry);retry=setTimeout(update,30000).unref()
    })
  }
  if(doBT){
    try{
      if(fs.existsSync(pipe)&&fs.lstatSync(pipe).isSocket())fs.unlinkSync(pipe)
      bt=listener(identity,target,()=>true)
      bt.on('error',()=>{registered=false;update()})
      bt.listen(pipe,()=>{
        registered=true;update()
        if(process.env.DSHREZ_RELAY){
          state.relay=false;save()
          outbound(process.env.DSHREZ_RELAY,identity.pin,pipe,value=>{state.relay=value;save()})
        }
      })
    }catch{state.bluetooth=false;save()}
  }
  if(!doLAN)return
  const live=new Map()
  function sync(){
    const rows=addresses()
    for(const [key,record] of live)if(!rows.some(x=>JSON.stringify(x)===key)){
      live.delete(key);record.server.close();for(const s of record.sockets)s.destroy()
      state.lan=state.lan.filter(x=>x!==record.row);update()
    }
    for(const row of rows){
      const key=JSON.stringify(row);if(live.has(key))continue
      const sockets=new Set(),server=listener(identity,target,s=>subnet(row.address,s.remoteAddress,row.mask))
      server.on('connection',s=>{sockets.add(s);s.on('close',()=>sockets.delete(s))})
      live.set(key,{server,row,sockets})
      server.on('error',()=>{live.delete(key);state.lan=state.lan.filter(x=>x!==row);update()})
      server.listen(port,row.address,()=>{state.lan.push(row);update()})
    }
  }
  sync();setInterval(()=>{try{sync()}catch{}},15000).unref()
}
if(isMainThread&&process.argv[1]?.endsWith('/dsh/lib/bin.js')&&process.argv[2]==='web'&&['lan','bluetooth','both'].includes(process.env.DSHREZ_LINKS)){
  try{boot()}catch{/* Optional radio failures must never prevent the local Host from starting. */}
}
