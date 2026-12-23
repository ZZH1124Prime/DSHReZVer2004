const {app,BrowserWindow,ipcMain}=require('electron')
const fs=require('node:fs'),path=require('node:path'),cp=require('node:child_process'),assert=require('node:assert/strict')
const [base,temp,port,mode]=process.argv.slice(2)
const origin='http://127.0.0.1:'+port
const cookie=fs.readFileSync(0,'utf8').trim()
const log=(...args)=>console.log('TEST',...args)
const wait=t=>new Promise(resolve=>setTimeout(resolve,t))
let stage='sandbox'
app.enableSandbox()
if(fs.existsSync(path.join(base,'client/graphics.cjs')))require(path.join(base,'client/graphics.cjs')).configure(app)
app.commandLine.appendSwitch('disable-background-networking')
app.commandLine.appendSwitch('disable-component-update')
app.setPath('userData',path.join(temp,'electron'))
const original=cp.execFile
function isolated(file,args,opts,done){
 assert(['/usr/bin/xdg-mime','/usr/bin/xdg-open'].includes(file))
 const env={PATH:'/usr/bin:/bin',XDG_DATA_HOME:temp+'/xdg',XDG_DATA_DIRS:temp+'/xdg',XDG_CONFIG_HOME:temp+'/cfg',XDG_CONFIG_DIRS:temp+'/cfg',HOME:temp,BROWSER:'/bin/false',DISPLAY:':78984',XDG_CURRENT_DESKTOP:'generic',LANG:'C'}
 if(mode==='missing')env.XDG_DATA_DIRS=env.XDG_DATA_HOME=temp+'/none'
 log('system',path.basename(file))
 return original(file,args,{...opts,env,cwd:temp},done)
}
isolated[require('node:util').promisify.custom]=(file,args,opts)=>new Promise((resolve,reject)=>isolated(file,args,opts,(err,stdout)=>err?reject(err):resolve({stdout})))
cp.execFile=isolated
const auth=mode==='baseline'?null:require(path.join(base,'client/authorization.cjs'))
cp.execFile=original
let win
app.whenReady().then(async()=>{
 const preload=path.join(temp,'preload.cjs')
 fs.writeFileSync(preload,fs.readFileSync(path.join(base,'client/preload.cjs'),'utf8').replace('127.0.0.1:32084','127.0.0.1:'+port))
 win=new BrowserWindow({show:false,width:1280,height:820,webPreferences:{preload,sandbox:true,nodeIntegration:false,webSecurity:true,contextIsolation:true,backgroundThrottling:false}})
 const wc=win.webContents,js=code=>wc.executeJavaScript(code)
 auth?.install(wc,ipcMain,origin)
 wc.setWindowOpenHandler(({url})=>{log('popup',url==='about:blank'?'blank-denied':'other-denied');return {action:'deny'}})
 wc.session.webRequest.onBeforeSendHeaders((req,cb)=>{
  if(!req.url.startsWith(origin+'/')&&!req.url.startsWith(origin.replace('http','ws')+'/'))return cb({cancel:true})
  req.requestHeaders.Cookie=cookie;cb({requestHeaders:req.requestHeaders})
 })
 stage='load'
 await win.loadURL(origin+'/')
 await wait(2100)
 const buttons='[...document.querySelectorAll("button,[role=menuitem],[role=button],a")].filter(e=>e.getBoundingClientRect().width&&e.getBoundingClientRect().height)'
 const show=async()=>log('controls',JSON.stringify(await js(buttons+'.map((e,i)=>[i,(e.ariaLabel||e.innerText||e.title||"").slice(0,28)]).filter(x=>x[1]).slice(-26)')))
 const click=async cond=>{
  const pos=await js('(()=>{const el='+buttons+'.find(e=>'+cond+');if(!el)return null;const r=el.getBoundingClientRect();return {x:Math.round(r.x+r.width/2),y:Math.round(r.y+r.height/2)}})()')
  if(!pos)return false
  for(const type of ['mouseMove','mouseDown','mouseUp'])wc.sendInputEvent({type,...pos,button:'left',clickCount:1})
  await wait(470);return true
 }
 if(await js('document.body.innerText.includes("预览版说明")'))await click('e.innerText==="继续"')
 await wait(600)
 assert(!win.isVisible())
 log('bridge',await js('typeof globalThis.rezAccount'))
 stage='select'
 if(mode==='inspect')return
 if(mode==='decorations'){
  assert(await click('e.ariaLabel==="关闭"'));await wait(550)
  return require('./decorations.cjs')({wc,js,log,wait})
 }
 if(mode==='menu'){
  assert(await click('e.ariaLabel==="关闭"'))
  await wait(520)
  assert(await click('e.ariaLabel==="账号菜单"'))
  assert(await js('!!document.querySelector(\'[role="menuitem"]\') || document.body.innerText.includes("意见反馈")'))
 }
 assert(await click('e.innerText==="登录"'))
 await wait(2350)
 log('activation',await js('navigator.userActivation.hasBeenActive'), 'alert',await js('document.querySelector("#rez-account-error")?.textContent||"none"'))
 const handed=fs.existsSync(path.join(temp,'handoff'))
 log('handoff',handed)
 if(mode==='missing')assert(await js('document.querySelector("#rez-account-error")?.textContent.includes("默认 HTTPS 浏览器")'))
 if(mode==='center'||mode==='menu')assert(handed)
 else assert(!handed)
 assert(!win.isVisible())
}).then(()=>app.exit(0)).catch(e=>{log('error',stage,e.name,e.stack?.match(/decorations[.]cjs:\d+/)?.[0]||'');app.exit(1)})
