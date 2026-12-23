// Only this authorization page may be opened through the desktop account bridge.
// The Host owns the attempt, callback state, code exchange and credential storage.
const {promisify}=require('node:util')
const run=promisify(require('node:child_process').execFile)
function valid(value) {
 if(typeof value!=='string'||value.length>8192||!value.startsWith('https://platform.deepseek.com/dsh/authorize?')||
    /[\x00-\x20\x7f#\\]/.test(value))return false
 try{
  const url=new URL(value)
  return url.origin==='https://platform.deepseek.com'&&url.pathname==='/dsh/authorize'&&
   !url.username&&!url.password&&!url.hash&&!!url.search
 }catch{return false}
}
async function handoff(value){
 if(!valid(value))return 'invalid'
 const opts={timeout:8000,maxBuffer:8192}
 try{
  const {stdout}=await run('/usr/bin/xdg-mime',['query','default','x-scheme-handler/https'],opts)
  if(!/^[a-zA-Z0-9_.+-]+\.desktop$/.test(stdout.trim()))return 'missing'
 }catch{return 'missing'}
 try{
  await run('/usr/bin/xdg-open',[value],opts)
  return 'sent'
 }catch{return 'failed'}
}
function install(wc,ipcMain,origin){
 ipcMain.handle('rez-account-authorize',(event,value)=>{
  if(event.sender!==wc||!event.senderFrame||event.senderFrame!==wc.mainFrame||
     !wc.getURL().startsWith(origin+'/')||!event.senderFrame.url.startsWith(origin+'/'))return 'invalid'
  return handoff(value)
 })
}
module.exports={valid,handoff,install}
