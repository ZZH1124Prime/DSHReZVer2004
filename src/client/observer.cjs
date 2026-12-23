// Schedule desktop refresh checks only. The existing session helper is still
// the sole authority for login, PID, listener and cookie validation.
const fs=require('node:fs/promises'),path=require('node:path')

function observer(id,home,runtime,clock=process.uptime){
 const dir=runtime&&path.join(runtime,id)
 const pending=home&&path.join(home,'.local/state',id,'connections-pending.json')
 let prior,until=0
 async function stamp(pid){
  if(process.platform!=='linux'||!dir||!pending||typeof pid!=='string'||!/^[1-9]\d*$/.test(pid))return
  try{
   const [exe,log,cookie,active,work]=await Promise.all([
    fs.readlink('/proc/'+pid+'/exe'),
    ...['host.log','owner-cookie.json','effective.json'].map(n=>fs.lstat(path.join(dir,n),{bigint:true})),
    fs.lstat(pending).then(()=>true,e=>e.code!=='ENOENT')
   ])
   if(work||path.basename(exe)!=='node')return
   const key=[pid,exe]
   for(const file of [log,cookie,active]){
    if(!file.isFile()||file.uid!==BigInt(process.getuid())||(file.mode&0o077n))return
    key.push(file.dev,file.ino)
    if(file!==log)key.push(file.ctimeNs,file.mtimeNs)
   }
   return key.join(':')
  }catch{return}
 }
 return async function inspect(login,verify){
  const seen=login&&await stamp(login.pid)
  const now=clock()
  if(seen&&seen===prior&&now<until)return null
  // A failed check must be retried on the very next tick. A successful one
  // can suppress only redundant polls for the same, already open workspace.
  prior=null
  const result=await verify()
  if(seen&&result.pid===login.pid&&result.cookie===login.cookie){
   prior=seen;until=now+30
  }
  return result
 }
}
module.exports={observer}

