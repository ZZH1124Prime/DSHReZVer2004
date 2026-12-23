// Linux integration of the DSH workspace with the rc.4 Windows caption layout.
// MIT, derived from upstream apps/desktop/src/main.ts and tray.ts.
const {app,BrowserWindow,Menu,Tray,nativeImage,ipcMain,shell,nativeTheme}=require('electron')
const path=require('node:path')
const {execFile,spawn}=require('node:child_process')
const {promisify}=require('node:util')
const run=promisify(execFile)
const name='DSHReZVer2004', id='dshrezver2004', port=32084
const origin='http://127.0.0.1:'+port, ws='ws://127.0.0.1:'+port
const root=__dirname
const appearance=require('./appearance.cjs')
const icon=appearance.appIcon
const home=process.env.HOME
app.setName(name)
app.setDesktopName?.(id+'.desktop')
app.commandLine.appendSwitch('class',name)
app.setPath('userData',path.join(home,'.local/state',id,'desktop'))
app.enableSandbox()
const graphics=require('./graphics.cjs')
graphics.configure(app)
app.commandLine.appendSwitch('disable-background-networking')
app.commandLine.appendSwitch('disable-sync')
app.commandLine.appendSwitch('disable-component-update')
let tray,win,quitting=false,login,ready=false,opening=false,deadline,watching=false
const owned=url=>url.startsWith(origin+'/')||url.startsWith(ws+'/')
function external(exe,args) {
  const child=spawn(exe,args,{stdio:'ignore',detached:true})
  child.on('error',()=>{if(win)win.setTitle(name+' · 无法启动所选程序')})
  child.unref()
}
// Only desktop-created GTK panels share this private lifetime pipe.
// A standalone CLI, the Host and independently opened windows never join it.
const panels=new Map()
function panel(action){
  if(quitting||!['direct','phone','cli'].includes(action))return
  const prior=panels.get(action)
  if(prior&&prior.stdio[3].writable){
    prior.stdio[3].write('P')
    return
  }
  const child=spawn(path.join(root,'panel'),['--'+action,'--desktop-owned'],
                    {stdio:['ignore','ignore','ignore','pipe']})
  panels.set(action,child)
  const forget=()=>{if(panels.get(action)===child)panels.delete(action)}
  child.once('exit',forget)
  child.on('error',()=>{forget();if(alive())win.setTitle(name+' · 无法启动所选程序')})
  child.stdio[3]?.on('error',()=>{}).resume()
}
function closePanels(){
  for(const child of panels.values()){
    child.stdio[3]?.destroy()
    if(child.exitCode===null&&child.signalCode===null)child.kill()
  }
  panels.clear()
}
function consoleWindow(){external('x-terminal-emulator',['-e',path.join(root,id),'shell'])}
// Only the first presentation and explicit user actions may take focus.
// A service reconnect still reloads the authenticated renderer in place.
let presented=false,visibilityIntent=0
function alive(){return !!win&&!quitting&&!win.isDestroyed()}
function restore(){
 if(!alive())return
 presented=true;visibilityIntent++
 if(win.isMinimized())win.restore()
 win.show()
 win.focus()
}
function quit(){
 quitting=true;closePanels()
 if(tray){tray.destroy();tray=null}
 win?.destroy()
 app.quit()
}
async function trayReady(){
 if(!tray||tray.isDestroyed())return false
 try{
  const {stdout}=await run('busctl',['--user','get-property','org.kde.StatusNotifierWatcher',
   '/StatusNotifierWatcher','org.kde.StatusNotifierWatcher','RegisteredStatusNotifierItems'],{timeout:1500})
  return stdout.includes('StatusNotifierItem-'+process.pid+'-') || stdout.includes('/'+id+'"') ||
         stdout.includes('/'+id+'_') || stdout.includes('NotifierItem/'+id+' ')
 }catch{return false}
}
async function hide(){
 const intent=++visibilityIntent
 presented=true
 const available=await trayReady()
 if(!alive()||intent!==visibilityIntent)return
 if(available)win.hide()
 else win.minimize()
}
let recoveryPage=null
function fail(){
 clearTimeout(deadline)
 if(!alive())return
 ready=false
 const page=appearance.failure(name)
 recoveryPage='data:text/html;charset=utf-8,'+encodeURIComponent(page)
 win.loadURL(recoveryPage).catch(()=>{})
 if(!presented)restore()
}
async function identity(){
 const {stdout}=await run(path.join(root,'session'),[],{timeout:4800,maxBuffer:16384})
 return JSON.parse(stdout)
}
async function connect(verified){
 if(opening||!alive())return
 opening=true;ready=false
 clearTimeout(deadline)
 try{
  login=verified||null
  for(let i=0;!login&&i<35&&alive();i++){
   try{login=await identity();break}catch{login=null}
   await new Promise(done=>setTimeout(done,240))
  }
  if(!alive())return
  if(!login)throw Error()
  deadline=setTimeout(()=>{if(!ready)fail()},16000)
  await win.loadURL(origin+'/')
 }catch{fail()}finally{opening=false}
}
function menu(){
 return appearance.menu(Menu,nativeImage,{
  restore,direct:()=>panel('direct'),phone:()=>panel('phone'),cli:()=>panel('cli'),quit
 },name)
}
function main(){
 const dark=nativeTheme.shouldUseDarkColors
 const colors=appearance.palette(dark)
 const fill=colors?.stone||(dark?'#191b1f':'#f8f9fb')
 const glyph=colors?.ink||(dark?'#f9fafb':'#0f1115')
 win=new BrowserWindow({
  width:1280,height:820,minWidth:520,minHeight:600,show:false,title:name,icon,backgroundColor:fill,
  titleBarStyle:'hidden',titleBarOverlay:{height:40,color:fill,symbolColor:glyph},
  webPreferences:{preload:path.join(root,'preload.cjs'),nodeIntegration:false,contextIsolation:true,
   sandbox:true,webSecurity:true,webviewTag:false,partition:'rez-workspace',devTools:false}
 })
 win.removeMenu()
 win.on('page-title-updated',(event)=>event.preventDefault())
 const wc=win.webContents
 wc.session.setPermissionRequestHandler((_wc,_permission,done)=>done(false))
 wc.session.webRequest.onBeforeSendHeaders((req,cb)=>{
  // Chromium also runs this hook on a top-level data: navigation. The
  // generated local fallback is the only exception and needs no Host cookie.
  if(recoveryPage&&req.webContentsId===wc.id&&req.resourceType==='mainFrame'&&req.url===recoveryPage)
   return cb({requestHeaders:{}})
  if(!owned(req.url)||!login)return cb({cancel:true})
  const headers=req.requestHeaders
  for(const key of Object.keys(headers))if(key.toLowerCase()==='cookie')delete headers[key]
  headers.Cookie=login.cookie
  cb({requestHeaders:headers})
 })
 const auth=require('./authorization.cjs')
 auth.install(wc,ipcMain,origin)
 wc.setWindowOpenHandler(({url})=>{
  if(!wc.getURL().startsWith(origin+'/'))return {action:'deny'}
  if(url==='about:blank')wc.send('rez-account-old')
  try{
   const parsed=new URL(url)
   if(parsed.protocol==='https:'&&!parsed.username&&!parsed.password&&
      ['platform.deepseek.com','www.deepseek.com','api-docs.deepseek.com','docs.deepseek.com','harness.deepseek.com','chat.deepseek.com'].includes(parsed.host)&&
      !parsed.pathname.startsWith('/dsh/authorize'))void shell.openExternal(parsed.href).catch(()=>{})
  }catch{}
  return {action:'deny'}
 })
 wc.on('will-navigate',(event,url)=>{
  if(owned(url))return
  event.preventDefault()
  if(!recoveryPage||wc.getURL()!==recoveryPage)return
  if(url==='rez:retry')void connect()
  if(url==='rez:browser')external(path.join(root,'open'),['--browser'])
  if(url==='rez:phone')panel('phone')
  if(url==='rez:direct')panel('direct')
  if(url==='rez:cli')consoleWindow()
 })
 wc.on('will-redirect',(ev,url)=>{if(!owned(url))ev.preventDefault()})
 wc.on('render-process-gone',()=>{if(!quitting)fail()})
 wc.on('before-input-event',(e,key)=>{
  if(key.type!=='keyDown'||!key.control)return
  if(key.key.toLowerCase()==='w'){e.preventDefault();win.close()}
  if(key.key.toLowerCase()==='q'){e.preventDefault();quit()}
  if(key.key===','){e.preventDefault();panel('phone')}
 })
 ipcMain.on('rez-current',(e,sid)=>{
  if(e.sender!==wc||e.senderFrame!==wc.mainFrame||!owned(wc.getURL()))return
  if(typeof sid!=='string'||!/^[a-zA-Z0-9_.-]{0,160}$/.test(sid))return
  const fs=require('node:fs'),file=path.join(home,'.local/state',id,'desktop','selected-session.v1')
  const temp=file+'.'+require('node:crypto').randomUUID()
  try{
   fs.writeFileSync(temp,sid,{mode:0o600,flag:'wx'})
   fs.renameSync(temp,file)
  }catch{try{fs.unlinkSync(temp)}catch{}}
 })
 ipcMain.on('rez-shortcut',(e,action)=>{
  if(e.sender!==wc||e.senderFrame!==wc.mainFrame||!owned(wc.getURL()))return
  panel(action)
 })
 ipcMain.on('first-frame',e=>{
  if(e.sender!==wc||e.senderFrame!==wc.mainFrame||!owned(wc.getURL()))return
  clearTimeout(deadline);ready=true;recoveryPage=null
  if(!presented)restore()
 })
 ipcMain.on('caption-colors',(e,bg,fg)=>{
  if(e.sender!==wc||e.senderFrame!==wc.mainFrame||!owned(wc.getURL()))return
  if([bg,fg].every(c=>typeof c==='string' && /^rgb\(\d{1,3}, \d{1,3}, \d{1,3}\)$/.test(c))){
   try{win.setTitleBarOverlay({height:40,color:bg,symbolColor:fg})}catch{}
  }
 })
 win.on('close',e=>{if(!quitting){e.preventDefault();void hide()}})
 win.on('enter-full-screen',()=>wc.insertCSS('html[data-windows-titlebar]{--dsh-windows-titlebar-height:0px!important}').then(k=>win.once('leave-full-screen',()=>wc.removeInsertedCSS(k))))
 try{
  tray=new Tray(appearance.trayImage(nativeImage))
  tray.setToolTip(name);tray.on('click',restore);tray.setContextMenu(menu())
 }catch{tray=null}
 const inspect=require('./observer.cjs').observer(id,home,process.env.XDG_RUNTIME_DIR)
 void connect()
 setInterval(async()=>{
  if(watching||quitting||opening)return
  watching=true
  try{
   if(ready&&!win.isVisible()&&!win.isMinimized()&&!(await trayReady())&&alive()&&!win.isVisible()){
    win.showInactive();win.minimize()
   }
   if(!alive())return
   const next=await inspect(ready?login:null,identity)
   if(next&&(!login||next.pid!==login.pid||next.cookie!==login.cookie))await connect(next)
  }catch{}finally{watching=false}
 },5000)
}
app.on('before-quit',()=>{quitting=true;closePanels()})
if(process.argv.slice(2).includes('--gpu-check')){
 setTimeout(()=>app.exit(2),20000)
 app.whenReady().then(()=>graphics.check(app,BrowserWindow)).catch(()=>app.exit(1))
}else if(!app.requestSingleInstanceLock())app.quit()
else{app.on('second-instance',restore);app.whenReady().then(main)}
