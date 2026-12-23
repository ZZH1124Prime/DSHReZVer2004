// Fault only the isolated worker's own synthetic writes. Never exhaust the host disk.
import assert from 'node:assert/strict'
import fs from 'node:fs'
import {spawnSync} from 'node:child_process'
import {tmpdir} from 'node:os'
import {join,resolve} from 'node:path'
import {randomUUID} from 'node:crypto'
import {pathToFileURL} from 'node:url'
const source=pathToFileURL(resolve(process.argv[2]||'src/plugins/private-entry/scope.mjs'))
const owner=async verb=>{
  const api=await import(source.href+'?'+randomUUID())
  const peer={signal:new AbortController().signal,principal:{kind:'owner'}}
  api.desktop(peer)
  const args=verb==='write'?{action:'set-password',password:randomUUID()}:{action:'password-status'}
  return api.rpc({},'rez/mode',{args},peer.signal,peer)
}
const fault=async (mode,verb)=>{
  const write=fs.writeFileSync
  let hit=false
  fs.writeFileSync=function(dest,text,opts){
    hit=true
    write(dest,text.slice(0,7),opts)
    if(mode==='kill')process.kill(process.pid,'SIGKILL')
    throw Object.assign(Error('full'),{code:'ENOSPC'})
  }
  try{assert.equal((await owner(verb)).ok,false)}
  finally{fs.writeFileSync=write}
  assert(hit)
}
if(process.argv[3]==='child'){
  assert(process.cwd().startsWith(join(tmpdir(),'rez-first-')))
  assert.equal(fs.readdirSync('.').length,0)
  process.env.DSH_HOME=process.cwd()
  await fault('kill','read')
  process.exit(1)
}
for(const mode of ['full','kill']){
  const dir=fs.mkdtempSync(join(tmpdir(),'rez-first-'))
  process.env.DSH_HOME=dir
  try{
    if(mode==='kill'){
      const res=spawnSync(process.execPath,[process.argv[1],source.pathname,'child'],{cwd:dir})
      assert.equal(res.signal,'SIGKILL')
    }
    if(mode==='full')await fault(mode,'read')
    const path=join(dir,'rez-mobile-host.v1')
    console.log(mode,'publishedBytes',fs.existsSync(path)?fs.statSync(path).size:0)
    let status=await owner('read')
    assert(status.ok,'first mobile setup blocked after interruption')
    const id=status.value.hostId
    assert.equal(id,fs.readFileSync(path,'utf8'))
    assert.equal(fs.statSync(path).mode&0o777,0o600)
    assert.equal((await owner('read')).value.hostId,id)
    if(mode==='full')assert.deepEqual(fs.readdirSync(dir),['rez-mobile-host.v1'])
    if(mode==='full'){
      assert((await owner('write')).value.done)
      const policy=join(dir,'rez-private-permits.v1.json'),before=fs.readFileSync(policy)
      await fault(mode,'write')
      assert(before.equals(fs.readFileSync(policy)))
      assert.equal(fs.readdirSync(dir).length,2)
      assert.equal((await owner('read')).value.configured,true)
    }
    fs.writeFileSync(path,'broken')
    assert(!(await owner('read')).ok)
    assert.equal(fs.readFileSync(path,'utf8'),'broken')
    console.log('PASS',mode,'restart, stable identity, no replacement of invalid state')
  }finally{fs.rmSync(dir,{recursive:true,force:true})}
}
