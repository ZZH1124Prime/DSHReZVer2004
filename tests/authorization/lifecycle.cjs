// Real renderer, preload, IPC, menu and desktop handler. Replace only OS
// window visibility, the tray, the service identity response and the timer.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict')
const {createRequire}=require('node:module'),{EventEmitter}=require('node:events')
const electron=require('electron'),{app,ipcMain}=electron
const [base,tmp,port,mode]=process.argv.slice(2)
let online=mode!=='recovery',epoch=0,available=true
const root=path.join(base,'client'),cookie=fs.readFileSync(0,'utf8').trim()
const main=path.join(root,'main.cjs'),load=createRequire(main)
fs.mkdirSync(path.join(tmp,'.local/state/dshrezver2004/desktop'),{recursive:true})
const preload=path.join(tmp,'preload.cjs')
fs.writeFileSync(preload,fs.readFileSync(path.join(root,'preload.cjs'),'utf8').replaceAll('127.0.0.1:32084','127.0.0.1:'+port))
let pid=4,watch,win,visible=false,minimized=false,shows=0,menu,destroyed=false,frames=0
const runtime=path.join(tmp,'run/dshrezver2004')
const observe=mode==='lifecycle'&&process.env.REZ_FIXTURE_PID
let checks=0
if(observe){
 pid=process.env.REZ_FIXTURE_PID
 for(const file of ['owner-cookie.json','effective.json','host.log'])
  fs.writeFileSync(path.join(runtime,file),'fixture',{mode:0o600})
}
class Tray extends EventEmitter{
 setToolTip(){}
 setContextMenu(v){menu=v}
 destroy(){destroyed=true}
 isDestroyed(){return destroyed}
}
function Hidden(options){
 assert.equal(options.show,false)
 win=new electron.BrowserWindow({...options,webPreferences:{...options.webPreferences,preload,offscreen:true,backgroundThrottling:false}})
 win.show=win.showInactive=()=>{visible=true;shows++}
 win.hide=()=>{visible=false}
 win.isVisible=()=>visible
 win.focus=()=>{}
 win.isMinimized=()=>minimized
 win.minimize=()=>{minimized=true}
 win.restore=()=>{minimized=false}
 return win
}
let terminalCalls=0
const panelCalls=[],ownedChildren=[]
const cp={spawn(command,args,opts){
 if(mode==='mobile-close'||mode==='shortcuts'){
   assert.equal(command,path.join(root,'panel'))
   assert.equal(args[1],'--desktop-owned')
   assert.equal(opts.stdio[3],'pipe')
   if(mode==='mobile-close'){
     const runtime=process.env.REZ_PANEL_RUNTIME
     assert(runtime)
     const env={PATH:'/usr/bin:/bin',LANG:'zh_CN.UTF-8',HOME:runtime,XDG_RUNTIME_DIR:runtime,
       GDK_BACKEND:'broadway',BROADWAY_DISPLAY:':106',DBUS_SESSION_BUS_ADDRESS:'unix:path='+runtime+'/unused'}
     const child=require('node:child_process').spawn(command,args,{...opts,env})
     child.stdio[3].on('data',()=>{child.presented=true})
     ownedChildren.push(child)
     return child
   }
   panelCalls.push(args[0])
   const pipe=new (require('node:stream').PassThrough)()
   pipe.on('data',d=>{assert.equal(String(d),'P');panelCalls.push(args[0])})
   return Object.assign(new EventEmitter(),{stdio:[null,null,null,pipe]})
 }
 assert.equal(mode,'mobile-reopen')
 assert.equal(command,'x-terminal-emulator')
 assert.deepEqual(args,['-e',path.join(root,'dshrezver2004'),'shell'])
 terminalCalls++
 return Object.assign(new EventEmitter(),{unref(){}})
},execFile(cmd,args,opts,done){
 if(cmd==='busctl')return done(null,{stdout:available?'StatusNotifierItem-'+process.pid+'-qa':''})
 assert.equal(cmd,path.join(root,'session'))
 checks++
 if(!online)return done(Error('Fixture starting'))
 done(null,{stdout:JSON.stringify({pid,cookie:epoch?cookie+'; fixture=1':cookie})})
}}
const shim={app,BrowserWindow:Hidden,Menu:electron.Menu,Tray,nativeImage:electron.nativeImage,ipcMain,shell:{},nativeTheme:electron.nativeTheme}
const req=id=>id==='electron'?shim:id==='node:child_process'?cp:load(id)
const wait=ms=>new Promise(r=>setTimeout(r,ms))
const until=async test=>{for(let i=0;i<160;i++){if(test())return;await wait(60)}throw Error('deadline')}
ipcMain.on('first-frame',()=>frames++)
const run=new Function('require','__dirname','setInterval',fs.readFileSync(main,'utf8').replace('port=32084','port='+port))
run(req,root,fn=>{watch=fn})
app.whenReady().then(async()=>{
 if(!online){
   await until(()=>visible&&menu)
   assert(!frames)
   win.close();await until(()=>!visible)
   online=true;await watch();await until(()=>frames===1)
   assert(!visible&&shows===1)
   menu.items.find(x=>x.label==='显示界面').click()
   assert(visible)
   console.log('TEST PASS cold Host readiness after initial outage')
 }else await until(()=>frames&&visible&&menu)
 assert.equal(shows,mode==='recovery'?2:1)
 if(mode==='shortcuts'){
   const wc=win.webContents,js=code=>wc.executeJavaScript(code)
   const positions=async()=>js('Array.from(document.querySelectorAll("#rez-workspace-actions button"), b=>{const r=b.getBoundingClientRect();return {label:b.ariaLabel,x:Math.round(r.x+16),y:Math.round(r.y+16)}})')
   const click=async({x,y})=>{
     for(const type of ['mouseMove','mouseDown','mouseUp'])wc.sendInputEvent({type,button:'left',clickCount:1,x,y})
     await wait(120)
   }
   await wait(2750)
   for(const label of ['继续','关闭']){
     const box=await js('(()=>{const b=[...document.querySelectorAll(\'button\')].find(b=>(b.innerText.trim()||b.ariaLabel)==='+JSON.stringify(label)+'&&b.offsetWidth);if(b){const r=b.getBoundingClientRect();return {x:Math.round(r.x+r.width/2),y:Math.round(r.y+r.height/2)}}})()')
     if(box){await click(box);await wait(600)}
   }
   // A delayed theme and SPA replacements must not require another first frame.
   await js('window.testTheme=document.getElementById("rez-workspace");window.testTheme?.remove();document.getElementById("rez-workspace-actions").remove()')
   await wait(100)
   assert.equal((await positions()).length,3)
   await js('if(window.testTheme)document.head.append(window.testTheme);delete window.testTheme;document.querySelector("#rez-workspace-actions button").remove()')
   await wait(100)
   assert.equal(await js('document.querySelectorAll("#rez-workspace-actions").length'),1)
   console.log('TEST PASS independent toolbar before theme, complete replacement and partial replacement')
   const coords=await positions()
   console.log('TEST shortcut labels',coords.map(p=>p.label).join('/'))
   for(let n=0;n<28;n++){
     const ready=await js('Array.from(document.querySelectorAll("#rez-workspace-actions button"), b=>{const r=b.getBoundingClientRect();return b===document.elementFromPoint(r.x+16,r.y+16)}).every(Boolean)')
     if(ready)break
     await wait(100)
   }
   assert.deepEqual(coords.map(v=>v.label),['模型直连','手机连接','CLI'])
   await js('document.querySelector("#rez-workspace-actions button").click()');await wait(100)
   assert.deepEqual(panelCalls,[])
   for(const pt of coords)await click(pt)
   console.log('TEST received',panelCalls.join('/'))
   assert.deepEqual(panelCalls,['--direct','--phone','--cli'])
   for(const name of ['模型直连','手机连接','打开 CLI'])menu.items.find(x=>x.label===name).click()
   assert.deepEqual(panelCalls.slice(3),panelCalls.slice(0,3))
   fs.writeFileSync(path.join(tmp,'workspace.png'),(await win.capturePage()).toPNG())
   console.log('TEST PASS three trusted clicks and tray dispatch',panelCalls.join(','))
   menu.items.find(x=>x.label==='退出').click()
   return
 }
 if(mode==='mobile-reopen'){
   const wc=win.webContents
   wc.on('did-fail-load',(_event,code,category)=>console.log('TEST fail load',code,category))
   wc.session.webRequest.onSendHeaders(req=>{
     if(req.url.startsWith('data:'))assert(!Object.keys(req.requestHeaders).some(k=>k.toLowerCase()==='cookie'))
   })
   wc.forcefullyCrashRenderer()
   await until(()=>wc.getURL().startsWith('data:')&&!wc.isLoading())
   assert(await wc.executeJavaScript('document.body.classList.contains("rez-failure") && document.links.length===5'))
   async function click(action){
     const pt=await wc.executeJavaScript('(()=>{const b=document.querySelector(\'a[href="rez:'+action+'"]\').getBoundingClientRect();return {x:Math.round(b.x+b.width/2),y:Math.round(b.y+b.height/2)}})()')
     for(const type of ['mouseMove','mouseDown','mouseUp'])wc.sendInputEvent({...pt,type,button:'left',clickCount:1})
   }
   await click('cli')
   await until(()=>terminalCalls===1)
   await click('retry')
   await until(()=>frames===2)
   console.log('TEST PASS renderer crash, CLI handoff and authenticated retry')
 }
 if(mode==='lifecycle'||mode==='reopen'||mode==='mobile-crash'||mode==='mobile-reopen'){
   let found=false
   for(let i=0;i<50&&!found;i++){
     found=await win.webContents.executeJavaScript('document.body.innerText.includes("隔离共用会话")')
     if(!found)await wait(100)
   }
   assert(found)
   console.log('TEST PASS CLI-authored session visible on same Host')
   if(mode==='lifecycle'){
     const js=src=>win.webContents.executeJavaScript(src)
     const n=await js('document.querySelectorAll("[data-rez-day]").length')
     assert(n>0,'history day missing')
     await js('document.querySelector("[data-rez-day]").click()')
     await wait(350)
     assert(await js('!document.body.innerText.includes("隔离共用会话")'))
     await js('document.querySelector("[data-rez-day]").click()')
     await wait(350)
     assert(await js('document.body.innerText.includes("隔离共用会话")'))
     console.log('TEST PASS inline calendar day collapse and reopen retained original session')
   }
 }
 const action=label=>menu.items.find(x=>x.label===label).click()
 if(mode==='mobile-close'){
   const current=path.join(tmp,'.local/state/dshrezver2004/desktop/selected-session.v1')
   await until(()=>fs.existsSync(current)&&fs.statSync(current).size>0)
   const sid=await win.webContents.executeJavaScript("JSON.parse(localStorage.getItem('dsh.sessions.current')).sessionId")
   assert.equal(fs.readFileSync(current,'utf8'),sid)
   for(const label of ['模型直连','手机连接','打开 CLI']){action(label);action(label)}
   await until(()=>ownedChildren.length===3&&ownedChildren.every(c=>c.presented&&c.exitCode===null))
   const pids=ownedChildren.map(c=>c.pid)
   assert.equal(new Set(pids).size,3)
   fs.writeFileSync(path.join(tmp,'qa-panels.json'),JSON.stringify(pids))
   win.close();await until(()=>!visible)
   assert(!win.isDestroyed());action('显示界面');await until(()=>visible)
   win.close();await until(()=>!visible)
   assert(ownedChildren.every(c=>c.exitCode===null&&c.signalCode===null))
   action('退出');assert(destroyed&&win.isDestroyed())
   console.log('TEST PASS closed shell with original Host')
   return
 }
 if(mode==='mobile-crash'){
   fs.writeFileSync(path.join(tmp,'renderer-ready'),'ready',{flag:'wx'})
   return // parent kills only this hidden fixture while mobile approval is pending
 }
 if(mode==='reopen'||mode==='mobile-reopen'){
   action('退出');assert(destroyed&&win.isDestroyed())
   console.log('TEST PASS reopened with original Host')
   return
 }
 win.close();await until(()=>!visible)
 assert(!win.isDestroyed())
 action('显示界面');await until(()=>visible)
 win.close();await until(()=>!visible)
 const initial=shows
 if(observe){
   const before=checks
   for(let n=0;n<8;n++)await watch()
   assert.equal(checks,before+1)
   const pending=path.join(tmp,'.local/state/dshrezver2004/connections-pending.json')
   fs.writeFileSync(pending,'{}');await watch();fs.unlinkSync(pending)
   assert.equal(checks,before+2)
   await watch();assert.equal(checks,before+3)
   fs.appendFileSync(path.join(runtime,'owner-cookie.json'),'changed')
   await watch();assert.equal(checks,before+4)
   fs.renameSync(path.join(runtime,'host.log'),path.join(runtime,'old.log'))
   fs.writeFileSync(path.join(runtime,'host.log'),'new',{mode:0o600})
   console.log('TEST PASS idle verification reuse, pending edit, credential metadata and Host restart')
 }
 pid=5;await watch();await until(()=>frames===2)
 console.log('TEST hidden reload presentation delta',shows-initial)
 assert(!visible&&shows===initial)
 action('显示界面');assert(visible)
 win.minimize();pid++;await watch();await until(()=>frames===3)
 assert(minimized)
 app.emit('second-instance');assert(!minimized&&visible)
 epoch++;await watch();await until(()=>frames===4)
 assert(visible&&!minimized)
 available=false
 win.close();await until(()=>minimized)
 action('显示界面');assert(!minimized&&visible)
 console.log('TEST PASS credential generation changed and tray unavailable fallback')
 action('退出')
 assert(destroyed&&win.isDestroyed())
 console.log('TEST PASS close, restore, hidden and minimized reload, second instance and immediate exit')
}).catch(err=>{console.log('TEST failed lifecycle',err.name,frames,err.message==='deadline'?'deadline':err.stack?.match(/lifecycle.cjs:\d+:/)?.[0]||'script');app.exit(1)})
