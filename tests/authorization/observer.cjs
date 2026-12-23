// No service or network access. Exercise only scheduling with private temp metadata.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),os=require('node:os')
const {observer}=require(path.resolve(process.argv[2],'client/observer.cjs'))
async function run(){
 const home=fs.mkdtempSync(path.join(os.tmpdir(),'rez-observe-'))
 const id='dshrezver2004',dir=path.join(home,id),conf=path.join(home,'.local/state',id)
 try{
  fs.mkdirSync(dir);fs.mkdirSync(conf,{recursive:true})
  const replace=file=>{
   const tmp=path.join(dir,'tmp')
   fs.writeFileSync(tmp,'synthetic',{mode:0o600})
   fs.renameSync(tmp,path.join(dir,file))
  }
  for(const f of ['host.log','effective.json','owner-cookie.json'])replace(f)
  const login={pid:String(process.pid),cookie:'fixture'}
  let now=0,calls=0
  const check=observer(id,home,home,()=>now)
  const verify=async()=>{calls++;return login}
  const tick=()=>check(login,verify)
  for(let i=0;i<12;i++){now=5*i;await tick()}
  assert.equal(calls,2)
  assert.equal(await tick(),null)
  for(const f of ['host.log','effective.json','owner-cookie.json']){
   replace(f);assert.equal(await tick(),login)
   assert.equal(await tick(),null)
  }
  const pending=path.join(conf,'connections-pending.json')
  fs.writeFileSync(pending,'{}')
  assert.equal(await tick(),login);assert.equal(await tick(),login)
  fs.unlinkSync(pending);assert.equal(await tick(),login)
  const cookie=path.join(dir,'owner-cookie.json')
  fs.chmodSync(cookie,0o640);assert.equal(await tick(),login);assert.equal(await tick(),login)
  replace('owner-cookie.json');assert.equal(await tick(),login)
  fs.unlinkSync(cookie);fs.symlinkSync('host.log',cookie);assert.equal(await tick(),login)
  fs.unlinkSync(cookie);assert.equal(await tick(),login)
  replace('owner-cookie.json');assert.equal(await tick(),login)
  now+=31
  await assert.rejects(check(login,async()=>{throw Error('fixture failure')}))
  assert.equal(await tick(),login)
  assert.equal(await check(null,verify),login)
  assert.equal(await check({pid:'0'},verify),login)
  const changed={pid:login.pid,cookie:'rotated'}
  assert.equal(await check(login,async()=>changed),changed)
  assert.equal(await tick(),login)
  console.log('PASS idle 12 ticks / 2 full probes, three generations, pending config, missing/unsafe files, probe error, re-login')
 }finally{fs.rmSync(home,{recursive:true,force:true})}
}
run().catch(e=>{console.error(e.name,e.stack);process.exitCode=1})

