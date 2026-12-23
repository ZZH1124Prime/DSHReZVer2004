const {app,BrowserWindow}=require('electron')
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict')
const [base,tmp,port,out]=process.argv.slice(2)
const origin='http://127.0.0.1:'+port
const cookie=fs.readFileSync(0,'utf8').trim()
const log=(...args)=>console.log('TEST',...args)
const sleep=ms=>new Promise(resolve=>setTimeout(resolve,ms))
app.enableSandbox()
require(path.join(base,'client/graphics.cjs')).configure(app)
app.commandLine.appendSwitch('disable-background-networking')
app.commandLine.appendSwitch('disable-component-update')
app.setPath('userData',path.join(tmp,'rez-long'))
let stage='boot',win
app.whenReady().then(async()=>{
 const preload=path.join(tmp,'preload.cjs')
 fs.writeFileSync(preload,fs.readFileSync(path.join(base,'client/preload.cjs'),'utf8').replaceAll('127.0.0.1:32084','127.0.0.1:'+port))
 win=new BrowserWindow({show:false,width:1320,height:880,titleBarStyle:'hidden',titleBarOverlay:{height:40},webPreferences:{offscreen:!process.env.QA_HIDDEN,preload,sandbox:true,nodeIntegration:false,webSecurity:true,contextIsolation:true,backgroundThrottling:false}})
 const wc=win.webContents,js=code=>wc.executeJavaScript(code)
 const detail=!!process.env.QA_DETAIL
 const db=wc.debugger
 const sample=async label=>{
   if(!detail)return
   const {metrics}=await db.sendCommand('Performance.getMetrics')
   const v=Object.fromEntries(metrics.map(x=>[x.name,x.value]))
   const dom=await js('(()=>{const a=[...document.querySelectorAll("pre")];return [document.getElementsByTagName("*").length,a.length,a.reduce((n,e)=>n+e.getElementsByTagName("*").length,0),a.reduce((n,e)=>n+e.textContent.length,0),document.getElementsByTagName("canvas").length,document.body.textContent.length]})()')
   const roles=app.getAppMetrics().map(m=>[m.pid,m.type])
   const ms=['ScriptDuration','TaskDuration','LayoutDuration','RecalcStyleDuration'].map(x=>Math.round(v[x]*1000))
   const stats=[v.Nodes,v.JSEventListeners,v.Documents]
   log('METRIC',JSON.stringify({label,roles,dom,stats,ms,main:Math.round(process.memoryUsage().heapUsed/1048576),heap:Math.round(v.JSHeapUsedSize/1048576)}))
 }
 const screen=async name=>fs.writeFileSync(path.join(out,name+'.png'),(await win.capturePage()).toPNG())
 wc.session.webRequest.onBeforeSendHeaders((req,cb)=>{
  if(!req.url.startsWith(origin+'/')&&!req.url.startsWith(origin.replace('http','ws')+'/'))return cb({cancel:true})
  req.requestHeaders.Cookie=cookie;cb({requestHeaders:req.requestHeaders})
 })
 const click=async exp=>{
  const pos=await js('(()=>{const e='+exp+';if(!e)return null;const r=e.getBoundingClientRect();return{x:Math.round(r.x+r.width/2),y:Math.round(r.y+r.height/2)}})()')
  assert(pos)
  for(const type of ['mouseMove','mouseDown','mouseUp'])wc.sendInputEvent({type,...pos,button:'left',clickCount:1})
  await sleep(340)
 }
 stage='select'
 await win.loadURL(origin+'/');log('dom-ready',Math.round(process.uptime()*1000))
 if(detail){
   db.attach('1.3');await db.sendCommand('Performance.enable')
 }
 await sleep(2650)
 await js('[...document.querySelectorAll("button")].find(x=>x.innerText==="继续")?.click()')
 await sleep(950)
 const history='[...document.querySelectorAll("*")].find(el=>el.childElementCount===0&&el.innerText==="滚动与接管验收")'
 await sample('home');await screen('long-entry')
 await click(history)
 await sleep(1750)
 stage='connections'
 assert(await js('Array.from(document.querySelectorAll("#rez-workspace-actions button"),b=>b.ariaLabel).join(",")==="模型直连,手机连接,CLI" && !document.querySelector("#rez-consent")'))
 log('synced')
 for(let n=0;n<120&&!fs.existsSync(path.join(tmp,'sync-ok'));n++)await sleep(100)
 assert(fs.existsSync(path.join(tmp,'sync-ok')))
 stage='history'
 const sc='[...document.querySelectorAll("div,section,main")].filter(e=>e.scrollHeight>e.clientHeight+400&&["auto","scroll"].includes(getComputedStyle(e).overflowY)).sort((a,b)=>b.scrollHeight-a.scrollHeight)[0]'
 log('idle-start');await sleep(5200)
 log('idle-end');await sample('history')
 log('scroll heights',await js('('+sc+')?.scrollHeight'))
 for(let n=0;n<3;n++){await js('('+sc+').scrollTop=0');await sleep(630)}
 await screen('long-older')
 await js('('+sc+').scrollTop=1e8')
 const textbox='document.querySelector("[contenteditable=true][role=textbox]")'
 await sample('older');stage='send'
 await js(textbox+'.focus()');await wc.insertText('长答压力')
 await sleep(200);wc.sendInputEvent({type:'keyDown',keyCode:'Enter'});wc.sendInputEvent({type:'keyUp',keyCode:'Enter'})
 if(detail)for(let k=0;k<5;k++){await sleep(220);await sample('stream'+k)}else await sleep(1200)
 stage='long input'
 const timing=[]
 for(let i=0;i<11;i++){
  const start=Date.now()
  await js('('+sc+').scrollBy(0,'+(i%2?550:-800)+')')
  if(i===1){await js(textbox+'.focus()');await wc.insertText('本地未发送草稿')}
  await js('new Promise(r=>requestAnimationFrame(()=>r(1)))')
  timing.push(Date.now()-start);if(i%2===0)await sample('frame'+i)
  await sleep(260)
 }
 log('scroll+frame ms',timing.join(','),'draft',await js(textbox+'.textContent.includes("本地未发送草稿")'))
 await screen('long-live')
 const stop='document.querySelector("button.uV2eYG_primary:has(svg rect)")'
 stage='stop'
 assert(await js(textbox+'.textContent.includes("本地未发送草稿")'))
 await js(textbox+'.focus()');wc.selectAll();await sleep(100);wc.delete();await sleep(480)
 await js('('+sc+').scrollTop=1e8');await sleep(420)
 if(detail&&process.env.QA_FENCE!=='raw'){
   stage='verify complete code'
   const count=process.env.QA_FENCE==='short'?4:72
   // All writes stay in this synthetic renderer. Never touch the OS clipboard.
   const inspect=async count=>{
     const expected=Array.from({length:count},(_,i)=>('console.log('+i+') // synthetic sample\n').repeat(38)).join('')
     const pre=document.querySelector('pre')
     if(!pre||pre.textContent!==expected)return {exact:false}
     const card=pre.closest('[data-code-wrap]')||pre.parentElement.parentElement
     const wrap=card.querySelector('button[aria-pressed]')
     const copy=[...card.querySelectorAll('button')].find(b=>/复制|copy/i.test(b.ariaLabel||b.textContent))
     let copied='',wrapped=false
     if(wrap){
       const initial=wrap.getAttribute('aria-pressed')
       wrap.click();await new Promise(r=>setTimeout(r,80))
       wrapped=initial!==wrap.getAttribute('aria-pressed')&&expected===card.querySelector('pre')?.textContent
       wrap.click();await new Promise(r=>setTimeout(r,80))
       wrapped=wrapped&&initial===wrap.getAttribute('aria-pressed')
     }
     if(copy){
       Object.defineProperty(navigator,'clipboard',{value:{writeText:async value=>{copied=value}},configurable:true})
       Object.defineProperty(document,'execCommand',{value:()=>false,configurable:true})
       try{copy.click();await new Promise(r=>setTimeout(r,75))}
       finally{delete navigator.clipboard;delete document.execCommand}
     }
     return {exact:true,copied:copied===expected,wrapped,spans:pre.querySelectorAll('span').length,controls:card.querySelectorAll('button').length}
   }
   const result=await js('('+inspect+')('+count+')')
   log('fence',JSON.stringify(result))
   assert(result.exact&&result.copied&&result.wrapped)
   if(count===4)assert(result.spans>20)
   stage='stop'
 }
 await screen('live-code')
 await click(stop);await sleep(1200);assert(!await js('!!'+stop))
 log('stop',await js('performance.memory.usedJSHeapSize'),'bytes heap')
 await screen('long-stopped');await sample('stop')
 if(detail){
   const other=history.replace('滚动与接管验收','切换参照会话')
   const selected=await js('document.documentElement.dataset.rezSession')
   for(let k=1;k<=Number(process.env.QA_SWAPS||4);k++){
     await click(other);await sleep(510);await sample('away'+k)
     assert.notEqual(await js('document.documentElement.dataset.rezSession'),selected)
     await click(history);await sleep(690);await sample('back'+k)
     assert.equal(await js('document.documentElement.dataset.rezSession'),selected)
   }
   await sleep(5500);await sample('rest')
 }
 stage='resume'
 win.reload()
 await sleep(2950)
 if(!await js('!!document.documentElement.dataset.rezSession'))await click(history)
 await sleep(900);await screen('long-return')
 assert(await js('!!document.documentElement.dataset.rezSession'))
 log('return',await js('performance.memory.usedJSHeapSize'),'bytes heap')
 await sleep(5800)
 log('PASS return',await js('performance.memory.usedJSHeapSize'),'bytes heap')
 await sample('reload');if(detail)await sleep(240);win.destroy();app.exit(0)
}).catch(async e=>{log('failed',stage,e.name);if(win)fs.writeFileSync(path.join(out,'failure.png'),(await win.capturePage()).toPNG());app.exit(1)})
