// Never show a top-level window or mount a tray icon. No client secrets in argv.
const {app,BrowserWindow,Menu,nativeImage,ipcMain}=require('electron')
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict')
const [base,out,temp,port]=process.argv.slice(2)
const appearance=require(path.join(base,'client/appearance.cjs'))
const origin='http://127.0.0.1:'+port
app.enableSandbox()
if(fs.existsSync(path.join(base,'client/graphics.cjs')))require(path.join(base,'client/graphics.cjs')).configure(app)
app.commandLine.appendSwitch('disable-background-networking')
app.commandLine.appendSwitch('disable-component-update')
app.setPath('userData',path.join(temp,'preview'))
const cookie=fs.readFileSync(0,'utf8').trim()
const log=(...args)=>console.log('TEST',...args)
const wait=t=>new Promise(resolve=>setTimeout(resolve,t))
const screen=async(win,file)=>fs.writeFileSync(path.join(out,file+'.png'),(await win.capturePage()).resize({width:Math.min(win.getSize()[0],1060)}).toPNG())
const hidden=(width,height,extra={})=>{
 const win=new BrowserWindow({show:false,width,height,...extra,webPreferences:{
  sandbox:true,contextIsolation:true,nodeIntegration:false,webSecurity:true,backgroundThrottling:false,
  ...extra.webPreferences}})
 win.removeMenu()
 assert(!win.isVisible())
 return win
}
let stage='start'
app.whenReady().then(async()=>{
 const win=hidden(1280,820,{icon:appearance.appIcon,titleBarStyle:'hidden',titleBarOverlay:{height:40,color:'#f0eee9',symbolColor:'#302e2d'},
  webPreferences:{preload:path.join(base,'client/preload.cjs')}})
 const wc=win.webContents
 const actions=[]
 ipcMain.on('rez-shortcut',(event,action)=>{
  if(event.sender===wc && event.senderFrame===wc.mainFrame && wc.getURL().startsWith(origin+'/'))actions.push(action)
 })
 const js=code=>wc.executeJavaScript(code)
 wc.session.webRequest.onBeforeSendHeaders((req,cb)=>{
  if(!req.url.startsWith(origin+'/')&&!req.url.startsWith(origin.replace('http','ws')+'/'))return cb({cancel:true})
  req.requestHeaders.Cookie=cookie;cb({requestHeaders:req.requestHeaders})
 })
 stage='first frame'
 await win.loadURL(origin+'/')
 for(let i=0;i<100&&!await js('!!document.querySelector("button.uV2eYG_primary")');i++)await wait(90)
 await wait(3000)
 const b='document.querySelector("button.uV2eYG_primary")'
 const inspect=()=>js('(()=>{const b='+b+'; if(!b)return null;const s=getComputedStyle(b);return {label:b.ariaLabel,disabled:b.disabled,w:b.offsetWidth,h:b.offsetHeight,busy:b.ariaBusy,color:s.color,bg:s.backgroundImage,shadow:s.boxShadow}})()')
 const init=await js('({title:document.querySelector("[data-slot=\\"sidebar.brand.name\\"]")?.innerText,glyphs:document.querySelectorAll("symbol[data-rez-glyph]").length,all:document.querySelectorAll("symbol").length,settings:!!document.querySelector("[data-slot=\\"sidebar.settings\\"] button"),main:getComputedStyle(document.body).backgroundColor,actions:document.querySelectorAll("button").length,edit:!!document.querySelector("[contenteditable=true]")})')
 log('first',JSON.stringify(init),JSON.stringify(await inspect()))
 if(await js('document.body.innerText.includes("预览版说明")')){
  await screen(win,'intro')
  await js('[...document.querySelectorAll("button")].find(x=>x.innerText==="继续")?.click()')
  await wait(650)
 }
 stage='native and rendered brand artwork'
 const logo=async (role,expected,size)=>{
  const src=await js('(()=>{const img=document.querySelector("img[data-rez-mark='+role+']");if(!img||!img.complete||img.naturalWidth!=='+(size*2)+'||!img.getClientRects().length)return null;return img.currentSrc})()')
  assert(src&&src.startsWith('data:image/png;base64,'))
  assert(Buffer.from(src.split(',')[1],'base64').equals(fs.readFileSync(path.join(base,'brand',expected))))
 }
 await logo('sidebar','sidebar.png',24)
 await logo('welcome','welcome.png',116)
 assert(await js('document.querySelectorAll("[data-slot*=brand] svg").length===0'))
 assert.equal(nativeImage.createFromPath(appearance.appIcon).getSize().width,256)
 const tray=appearance.trayImage(nativeImage)
 assert(tray.getScaleFactors().includes(1)&&tray.getScaleFactors().includes(2))
 assert.deepEqual(tray.getSize(),{width:24,height:24})
 assert(tray.toBitmap({scaleFactor:1}).equals(nativeImage.createFromPath(path.join(base,'brand/tray-24.png')).toBitmap()))
 log('brand verified: application 256, sidebar 48, welcome 232, tray 24 + 48')
 const region=async(role,file)=>{
  const rect=await js('(()=>{const r=document.querySelector("img[data-rez-mark='+role+']").getBoundingClientRect();return {x:Math.max(0,Math.round(r.x)-12),y:Math.round(r.y)-12,width:310,height:60}})()')
  fs.writeFileSync(path.join(out,file+'.png'),(await win.capturePage(rect)).toPNG())
 }
 await region('sidebar','sidebar')
 const hero=await js('(()=>{const img=document.querySelector("img[data-rez-mark=welcome]"); const r=img.getBoundingClientRect(), slot=document.querySelector("[data-rez-hero]"),card=document.querySelector(".uV2eYG_card").getBoundingClientRect(); return {x:Math.round(r.x)-12,y:Math.round(r.y)-12,width:Math.round(r.width)+24,height:Math.round(r.height)+24,caption:slot.parentElement.innerText,below:card.top-r.bottom,rowHeight:slot.offsetHeight}})()')
 log('main hero',JSON.stringify(hero))
 assert(!!hero.width&&hero.caption.trim()===''&&hero.below>0&&hero.rowHeight===34)
 const {x,y,width,height}=hero
 fs.writeFileSync(path.join(out,'welcome.png'),(await win.capturePage({x,y,width,height})).toPNG())
 const resumed=await js('document.querySelector("[contenteditable=true]").textContent.includes("合成输入")')
 await screen(win,resumed?'resumed':'desktop')
 stage='titlebar shortcuts'
 const positions=await js('Array.from(document.querySelectorAll("#rez-workspace-actions button"), b=>{const r=b.getBoundingClientRect();return {label:b.ariaLabel,x:Math.round(r.x+16),y:Math.round(r.y+16)}})')
 assert.deepEqual(positions.map(p=>p.label),['模型直连','手机连接','CLI'])
 await js('document.querySelector("#rez-workspace-actions button").click()')
 await wait(50)
 assert.deepEqual(actions,[])
 for(const {x,y} of positions){
  wc.sendInputEvent({type:'mouseMove',x,y})
  wc.sendInputEvent({type:'mouseDown',button:'left',clickCount:1,x,y})
  wc.sendInputEvent({type:'mouseUp',button:'left',clickCount:1,x,y})
 }
 await wait(120)
 assert.deepEqual(actions,['direct','phone','cli'])
 log('trusted desktop clicks',actions.join(','))
 if(resumed){
  await js('document.querySelector("[contenteditable=true][role=textbox]").focus()')
  wc.selectAll()
  await wait(100)
  wc.delete()
  await wait(380)
  log('restored local draft',resumed)
 }
 const nativeFont=await js('getComputedStyle(document.querySelector("[contenteditable=true]")).font')
 await js('document.getElementById("rez-theme").sheet.disabled=true')
 const plain=await inspect()
 assert.equal(nativeFont,await js('getComputedStyle(document.querySelector("[contenteditable=true]")).font'))
 await js('document.getElementById("rez-theme").sheet.disabled=false')
 assert(plain.w===32&&plain.h===32)
 assert(init.glyphs===234 && init.all===236 && init.actions>5)
 assert(init.title==='DSHReZVer2004')
 stage='composer'
 const baseline=await js('(()=>{const b=document.querySelector("button.uV2eYG_primary"), s=document.getElementById("rez-workspace").sheet, p=()=>[b.getBoundingClientRect().x,b.getBoundingClientRect().y,getComputedStyle(document.querySelector("[contenteditable=true]")).font],before=p(), bar=document.getElementById("rez-workspace-actions");bar.style.display="none";s.disabled=true;const initial=p();s.disabled=false;bar.style.removeProperty("display");return {initial,before}})()')
 log("composer positions",baseline.initial.slice(0,2),baseline.before.slice(0,2));assert.deepEqual(baseline.initial,baseline.before)
 assert(await js('!!document.querySelector("[data-rez-arrow=face]")'))
 const disabled=await inspect()
 const saveControl=async(file,selector="button.uV2eYG_primary")=>{
  const r=await js('(()=>{const r=document.querySelector("'+selector+'").getBoundingClientRect();return {x:Math.round(r.x)-6,y:Math.round(r.y)-6,width:44,height:44}})()')
  fs.writeFileSync(path.join(out,file+'.png'),(await win.capturePage(r)).toPNG())
 }
 await saveControl('disabled')
 assert(disabled.disabled &&disabled.w===32 && disabled.h===32)
 await js('document.querySelector("[contenteditable=true][role=textbox]").focus()')
 await wc.insertText('合成输入 · 仅验证按钮状态')
 await wait(350)
 const regular=await inspect()
 log('active',JSON.stringify(regular),await js('JSON.stringify({focus:document.activeElement.tagName,count:document.querySelector("[contenteditable=true]")?.textContent.length,roles:[...document.querySelectorAll("[role=dialog]")].map(x=>x.innerText.slice(0,35))})'))
 assert(!regular.disabled && regular.label===disabled.label)
 assert(regular.color==='rgb(171, 48, 32)')
 log('button shadow',await js('getComputedStyle([...document.querySelectorAll("button")].find(b=>b.innerText.includes("新会话"))).textShadow'))
 const target=await js('(()=>{const r='+b+'.getBoundingClientRect();return {x:Math.round(r.x+r.width/2),y:Math.round(r.y+r.height/2)}})()')
 const crop=async file=>fs.writeFileSync(path.join(out,file+'.png'),(await win.capturePage({x:target.x-70,y:target.y-54,width:120,height:101})).toPNG())
 await crop('send')
 wc.sendInputEvent({type:'mouseMove',...target})
 await wait(280)
 const over=await inspect()
 await crop('hover')
 wc.sendInputEvent({type:'mouseDown',button:'left',clickCount:1,...target})
 await wait(200)
 const down=await inspect()
 await crop('press')
 wc.sendInputEvent({type:'mouseMove',x:1,y:60})
 wc.sendInputEvent({type:'mouseUp',button:'left',x:1,y:60,clickCount:1})
 assert(over.bg!==regular.bg && down.shadow!==over.shadow)
 assert(await js('document.querySelector("[contenteditable=true]").textContent.includes("合成输入")'))
 assert.equal(await js('document.querySelector("button.uV2eYG_primary").ariaLabel'),regular.label)
 log('send button','disabled, enabled, hover, press, no submit')
 if(process.env.QA_BUTTONS==='1'){
  stage='actual submit, pending and stop'
  // Only delay this test renderer's loopback session messages, never a real profile.
  wc.session.webRequest.onBeforeRequest((req,cb)=>{
   if(req.method==='POST' && req.url.startsWith(origin+'/api/session/'))setTimeout(()=>cb({}),490)
   else cb({})
  })
  await js('document.querySelector("[contenteditable=true][role=textbox]").focus()')
  wc.sendInputEvent({type:'keyDown',keyCode:'Enter'})
  wc.sendInputEvent({type:'keyUp',keyCode:'Enter'})
  let busy=false,stopping=false
  for(let i=0;i<250;i++){
   const state=await js('JSON.stringify([...document.querySelectorAll("button.uV2eYG_primary")].map(b=>({aria:b.ariaLabel,busy:b.ariaBusy,disabled:b.disabled,spin:!!b.querySelector("circle"),stop:!!b.querySelector("rect")})))')
   const buttons=JSON.parse(state)
   if(!busy&&buttons.some(s=>s.busy==='true'&&s.spin&&s.disabled)){
    busy=true;log('sending',state);await saveControl('sending','button[data-sending]')
   }
   if(buttons.some(s=>s.stop&&!s.disabled)&&fs.existsSync(path.join(temp,'model-hit'))){
    stopping=true
    log('stop',state)
    await wait(960)
    await screen(win,'stop-full')
    log('stop style',await js('JSON.stringify((()=>{const b=document.querySelector("button.uV2eYG_primary:has(svg rect)"),s=getComputedStyle(b),r=b.getBoundingClientRect();return [s.color,s.background,r.x,r.y, b.innerHTML.slice(0,280)]})())'))
    await saveControl('stop','button.uV2eYG_primary:has(svg rect)')
    const pos=await js('(()=>{const b=document.querySelector("button.uV2eYG_primary:has(svg rect)"),r=b.getBoundingClientRect();return {x:Math.round(r.x+16),y:Math.round(r.y+16)}})()')
    wc.sendInputEvent({type:'mouseMove',...pos})
    wc.sendInputEvent({type:'mouseDown',button:'left',clickCount:1,...pos})
    wc.sendInputEvent({type:'mouseUp',button:'left',clickCount:1,...pos})
    break
   }
   await wait(32)
  }
  assert(stopping)
  for(let i=0;i<100&&await js('!!document.querySelector("button.uV2eYG_primary:has(svg rect)")');i++)await wait(60)
  assert(!await js('!!document.querySelector("button.uV2eYG_primary:has(svg rect)")'))
  log('actual stop accepted, pending state captured',busy)
  app.quit()
  return
 }
 stage='settings'
 await js('document.querySelector("[data-slot=\\"sidebar.settings\\"] button")?.click()')
 await wait(650)
 await screen(win,'settings-menu')
 log('settings',await js('JSON.stringify([...document.querySelectorAll("[role=menuitem],[role=dialog],[role=menu]")].map(x=>x.tagName+":"+x.innerText.slice(0,24)).slice(0,8))'))
 await js('[...document.querySelectorAll("[role=menuitem]")].find(b=>b.innerText.trim()==="设置")?.click()')
 await wait(800)
 await screen(win,'settings')
 log('dialog',await js('JSON.stringify([...document.querySelectorAll("[role=dialog]")].map(d=>d.innerText.slice(0,85)))'))
 stage='settings and dark palette'
 assert(await js('!!document.querySelector("[role=dialog]")'))
 const unaffected=await js('(()=>{const b=document.querySelector("[role=dialog] button"), s=document.getElementById("rez-workspace").sheet,p=()=>[getComputedStyle(b).font,getComputedStyle(b).textShadow,getComputedStyle(b).boxShadow],before=p();s.disabled=true;const after=p();s.disabled=false;return JSON.stringify(before)===JSON.stringify(after)})()')
 assert(unaffected)
 await js('[...document.querySelectorAll("[role=dialog] button")].find(b=>b.innerText.trim()==="深色")?.click()')
 await wait(350)
 log("dark",await js('document.body.hasAttribute("data-ds-dark-theme")'))
 await screen(win,'settings-dark')
 await js('[...document.querySelectorAll("[role=dialog] button")].find(b=>b.innerText.trim()==="浅色")?.click()')
 await wait(350)
 await js('[...document.querySelectorAll("[role=dialog] button")].find(b=>b.innerText.trim()==="远程连接")?.click()')
 await wait(470)
 const remote=await js('!!document.querySelector("[role=dialog] section [class*=linkPreview]")')
 log('remote panel',remote)
 assert(remote)
 if(remote){
  await wc.insertCSS('[class*=linkPreview] code, [role=dialog] canvas,[role=dialog] img,[role=dialog] [class*=qr] svg{visibility:hidden!important}')
  await js('document.querySelectorAll("[role=dialog] code, [role=dialog] [class*=linkPreview]").forEach(e=>e.textContent="https://fixture.test.internal/ …")')
  await wait(720)
  assert(!await js('document.body.innerText.includes("?token=")'))
  await screen(win,'remote')
 }
 stage='phone'
 const mobile=hidden(390,844,{webPreferences:{partition:'rez-qa-pair'}})
 mobile.webContents.session.webRequest.onBeforeRequest((r,cb)=>cb({cancel:!(r.url.startsWith('data:')||r.url===origin+'/'||r.url===origin+'/pairing/client.js')}))
 await mobile.loadURL(origin+'/')
 await wait(500)
 log('mobile',await mobile.webContents.executeJavaScript('JSON.stringify([getComputedStyle(document.body).backgroundColor,!!document.querySelector("#auth-card"),document.querySelectorAll("button").length])'))
 assert(await mobile.webContents.executeJavaScript('!!document.querySelector(".rez-pair #auth-card")'))
 await screen(mobile,'pair')
 assert(await mobile.webContents.executeJavaScript('document.querySelectorAll("#auth-card button").length>=2'))
 mobile.webContents.debugger.attach('1.3')
 await mobile.webContents.debugger.sendCommand('Emulation.setFocusEmulationEnabled',{enabled:true})
 await mobile.webContents.executeJavaScript('document.querySelector("#auth-card input").focus()')
 await wait(130)
 log('focus',await mobile.webContents.executeJavaScript('JSON.stringify([document.hasFocus(),document.activeElement.id,document.activeElement.matches(":focus-visible"),getComputedStyle(document.activeElement).outlineStyle])'))
 assert(await mobile.webContents.executeJavaScript('getComputedStyle(document.querySelector("#auth-card input")).outlineStyle==="solid"'))
 mobile.webContents.debugger.detach()
 stage='error'
 await mobile.loadURL('data:text/html;charset=utf-8,'+encodeURIComponent(appearance.failure('DSHReZVer2004')))
 await wait(250)
 assert.equal(await mobile.webContents.executeJavaScript('document.querySelectorAll(".rez-failure a").length'),5)
 await screen(mobile,'error')
 stage='tray'
 const noop=()=>{}
 const menu=appearance.menu(Menu,nativeImage,{restore:noop,direct:noop,phone:noop,quit:noop,cli:noop},'DSHReZVer2004')
 const items=menu.items.filter(i=>i.type!=='separator')
 assert(items.length===5&&items.every(i=>i.icon&&!i.icon.isEmpty()))
 assert(items[0].icon.toBitmap().equals(nativeImage.createFromPath(path.join(base,'brand/app-16.png')).toBitmap()))
 log('menu',items.map(i=>i.label).join(' / '),'5 icons')
 assert(!win.isVisible()&&!mobile.isVisible())
 app.quit()
}).catch(e=>{log('failed',stage,e.name,e.stack?.split('\n').find(s=>s.includes('theme.cjs:')));app.exit(2)})
setTimeout(()=>app.exit(3),33000)
