// Isolated, ephemeral TLS identity. No network interfaces, listener or trusted CA changes.
import assert from 'node:assert/strict'
import fs from 'node:fs'
import {join,resolve} from 'node:path'
import {pathToFileURL} from 'node:url'
import {tmpdir} from 'node:os'
import {createSecureContext} from 'node:tls'
const {certificate}=await import(pathToFileURL(resolve(process.argv[2])))
const base=fs.mkdtempSync(join(tmpdir(),'rez-cert-'))
try{
  if(process.argv[3]){
    const previous=await import(pathToFileURL(resolve(process.argv[3])))
    const oldDir=join(base,'old')
    const old=previous.certificate(oldDir)
    assert.equal(old.pin,certificate(oldDir).pin)
    console.log('PASS existing TLS identity retained across upgrade')
  }
  const dir=join(base,'nearby')
  const write=fs.writeFileSync, rename=fs.renameSync
  let hit=false
  function full(){
    hit=true
    throw Object.assign(Error('synthetic'),{code:'ENOSPC'})
  }
  // Original per-file publish, or the new single commit of the prepared directory.
  fs.writeFileSync=function(file,...args){
    if(file===join(dir,'link.crt'))full()
    return write(file,...args)
  }
  fs.renameSync=function(from,to){
    if(to===dir)full()
    return rename(from,to)
  }
  try{assert.throws(()=>certificate(dir),{code:'ENOSPC'})}
  finally{fs.writeFileSync=write;fs.renameSync=rename}
  assert(hit)
  console.log('published identity files after interruption',fs.existsSync(dir)?fs.readdirSync(dir).length:0)
  const result=certificate(dir)
  createSecureContext({key:result.key,cert:result.cert})
  assert.equal(result.pin,certificate(dir).pin)
  assert.deepEqual(fs.readdirSync(base).sort(),process.argv[3]?['nearby','old']:['nearby'])
  assert.deepEqual(fs.readdirSync(dir).sort(),['link.crt','link.key'])
  for(const n of ['link.key','link.crt'])assert.equal(fs.statSync(join(dir,n)).mode&0o777,0o600)
  fs.unlinkSync(join(dir,'link.crt'))
  assert.throws(()=>certificate(dir))
  assert(result.key.equals(fs.readFileSync(join(dir,'link.key'))))
  console.log('PASS TLS complete pair retry, stable pin, existing incomplete identity left untouched')
}finally{fs.rmSync(base,{recursive:true,force:true})}
