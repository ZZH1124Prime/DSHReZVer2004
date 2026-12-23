// Windows geometry from upstream apps/desktop/src/preload-windows.ts (MIT).
// This isolated preload publishes no privileged API to the renderer.
const {ipcRenderer}=require('electron')
const desktopFrame=process.isMainFrame && location.origin==='http://127.0.0.1:32084'
let toolbar
function shortcuts() {
  if(!desktopFrame||!document.body)return
  if(toolbar?.isConnected && toolbar.childElementCount===3)return
  toolbar?.remove()
  document.getElementById('rez-workspace-actions')?.remove()
  const bar=document.createElement('div')
  bar.id='rez-workspace-actions'
  bar.setAttribute('role','group')
  bar.setAttribute('aria-label','本机快捷操作')
  const ns='http://www.w3.org/2000/svg'
  for(const [action,label,d] of [
    ['direct','模型直连','M6 2H14L18 6V14L14 18H6L2 14V6ZM10 2L7 7V13L10 18L13 13V7ZM2 10H18'],
    ['phone','手机连接','M5 1.5H13L14 2.5V17.5L13 18.5H5L4 17.5V2.5ZM8 15.6H10M8 4H10'],
    ['cli','CLI','M2.5 2.5H17.5L19 4V16L17.5 17.5H2.5L1 16V4ZM5 6.5L8.5 10L5 13.5M11 13.5H15']
  ]){
    const button=document.createElement('button')
    button.type='button'
    button.title=label
    button.setAttribute('aria-label',label)
    const svg=document.createElementNS(ns,'svg')
    for(const [attr,value] of Object.entries({width:19,height:19,viewBox:'0 0 20 20',fill:'none',stroke:'currentColor','stroke-width':1.55,'stroke-linecap':'square','stroke-linejoin':'bevel','aria-hidden':'true'}))svg.setAttribute(attr,value)
    const path=document.createElementNS(ns,'path')
    path.setAttribute('d',d)
    svg.append(path)
    button.append(svg)
    button.addEventListener('click',event=>{
      if(event.isTrusted && button.isConnected)ipcRenderer.send('rez-shortcut',action)
    })
    bar.append(button)
  }
  toolbar=bar
  document.body.append(bar)
}
function mark() {
  document.documentElement.dataset.windowsTitlebar=''
  document.documentElement.style.setProperty('--dsh-windows-titlebar-height','40px')
}
if(document.documentElement)mark()
window.addEventListener('DOMContentLoaded',()=>{
  mark()
  const probe=document.createElement('span')
  probe.style.cssText='position:fixed;visibility:hidden;pointer-events:none;background:var(--dsw-specific-sidebar-fill);color:var(--dsw-alias-label-primary)'
  document.body.append(probe)
  let previous=''
  function update() {
    const computed=getComputedStyle(probe)
    const pair=[computed.backgroundColor,computed.color]
    if(pair.join(' ')!==previous){
      previous=pair.join(' ')
      ipcRenderer.send('caption-colors',...pair)
    }
  }
  const colors=new MutationObserver(update)
  colors.observe(document.body,{attributes:true,attributeFilter:['style','data-ds-dark-theme']})
  colors.observe(document.head,{childList:true,subtree:true,characterData:true})
  window.addEventListener('pagehide',()=>colors.disconnect(),{once:true})
  update()
  // Title-bar actions belong to the desktop shell, independently of
  // both the SPA's first frame and the arrival of its theme stylesheet.
  if(desktopFrame){
    // rc.4 persists only the active session identity in this local key.
    // Project a changed identity, never the rest of the desktop storage.
    let selected=null,pending
    const sync=()=>{
      pending=null
      try{
        const sid=JSON.parse(localStorage.getItem('dsh.sessions.current')||'{}').sessionId||''
        if(typeof sid==='string'&&sid!==selected&&/^[a-zA-Z0-9_.-]{0,160}$/.test(sid)){
          selected=sid
          ipcRenderer.send('rez-current',sid)
        }
      }catch{}
    }
    const selection=new MutationObserver(()=>{if(!pending)pending=setTimeout(sync,160)})
    selection.observe(document.body,{subtree:true,childList:true,attributeFilter:['aria-current','aria-selected']})
    window.addEventListener('pagehide',()=>{selection.disconnect();clearTimeout(pending);sync()})
    window.addEventListener('pageshow',sync)
    sync()
    const keep=new MutationObserver(()=>{if(!toolbar?.isConnected||toolbar.childElementCount!==3)mount()})
    const mount=()=>{
      keep.disconnect()
      shortcuts()
      keep.observe(document.body,{childList:true})
      keep.observe(toolbar,{childList:true})
    }
    mount()
    window.addEventListener('pagehide',()=>keep.disconnect())
    window.addEventListener('pageshow',mount)
  }
  const ready=new MutationObserver(checkReady)
  function checkReady(){
    if( document.querySelector('#root button') && document.querySelector('#root [contenteditable],#root textarea,#root input,#root [role="textbox"]')){
      ready.disconnect()
      ipcRenderer.send('first-frame')
    }
  }
  ready.observe(document.body,{childList:true,subtree:true,attributes:true,attributeFilter:['contenteditable']})
  checkReady()
},{once:true})
// Issue one single-use desktop handoff per real user gesture on the local main frame.
// No credentials, external navigation API, or raw IPC endpoints are exposed.
if(desktopFrame){
 const {contextBridge}=require('electron')
 let gesture=0,pending='',until=0
 for(const event of ['click','pointerdown','keydown']){
  window.addEventListener(event,e=>{if(e.isTrusted)gesture=performance.now()+1250},true)
 }
 function notice(code){
  const errors={missing:'未找到默认 HTTPS 浏览器。请设置默认浏览器，或复制登录链接。',failed:'无法打开浏览器。请复制登录链接，在本机浏览器中打开。',invalid:'授权地址未通过校验。请取消后重试。',legacy:'旧版 Host 暂不支持自动打开授权页。请复制登录链接，或在任务空闲后切换新版服务。'}
  if(!errors[code])return
  document.getElementById('rez-account-error')?.remove()
  const el=document.createElement('div')
  el.id='rez-account-error'
  el.setAttribute('role','alert')
  el.style.cssText='position:fixed;z-index:2147483647;bottom:32px;left:50%;transform:translateX(-50%);max-width:80%;padding:12px 18px;background:#fffaf2;color:#812e25;border:1px solid #cbb7a7;border-radius:10px;pointer-events:none;font-size:14px'
  el.textContent=errors[code];document.body.append(el)
  setTimeout(()=>el.remove(),12000)
 }
 ipcRenderer.on('rez-account-old',()=>notice('legacy'))
 contextBridge.exposeInMainWorld('rezAccount',{
  begin(){
   pending=''
   if(gesture<=performance.now()||!navigator.userActivation.isActive)return ''
   gesture=0
   until=performance.now()+60000
   pending=crypto.randomUUID()
   return pending
  },
  cancel(id){if(id===pending)pending=''},
  open(id,value){
   if(!id||id!==pending||typeof value!=='string'||value.length>8192)return
   pending=''
   if(performance.now()>until){notice('failed');return}
   ipcRenderer.invoke('rez-account-authorize',value).then(notice,()=>notice('failed'))
  }
 })
}
