// Exercise only the three static desktop elements. Do not touch the real clipboard.
const assert=require('node:assert/strict')
module.exports=async function({wc,js,wait,log}){
 await js('('+function(){
   window.__checks={writes:0,button:0,keys:0}
   Object.defineProperty(navigator.clipboard,'writeText',{value:async()=>{window.__checks.writes++}})
   document.execCommand=()=>{window.__checks.writes++;return true}
   document.addEventListener('click',e=>{if(e.target.closest('button,a,[role=button]'))window.__checks.button++},true)
   document.addEventListener('keydown',()=>{window.__checks.keys++},true)
   document.activeElement.blur()
 }.toString()+')()')
 // The Debian sidebar uses the same static asset as the welcome area.
 const header=await js('('+function(){
    const brand=document.querySelector('[data-rez-brand]')
    const icon=brand.querySelector('img[data-rez-mark=sidebar]')
    const title=brand.querySelector('[class$="_localBuildTitle"]')
    const l=icon.getBoundingClientRect(),t=title.getBoundingClientRect(),b=brand.getBoundingClientRect()
    return {same:icon.currentSrc===document.querySelector('img[data-rez-mark=welcome]').currentSrc,
        size:l.width,font:getComputedStyle(title).fontSize,gap:t.left-l.right,dy:t.y+t.height/2-l.y-l.height/2,
        full:icon.naturalWidth>0&&icon.complete&&title.textContent==='DSHReZVer2004'&&b.right>=t.right}
 }.toString()+')()')
 assert(header.full&&header.same&&header.size===30&&header.font==='15px')
 assert(Math.abs(header.dy)<=1&&header.gap===7)
 const shot=async r=>(await wc.capturePage(r,{stayHidden:true})).toBitmap()
 for(const query of ['img[data-rez-mark=welcome]','img[data-rez-mark=sidebar]','[data-rez-brand] [class$="_localBuildTitle"]']){
   const sample=()=>js('('+function(q){
     const e=document.querySelector(q),r=e.getBoundingClientRect()
     const x=Math.ceil(r.x),y=Math.ceil(r.y),width=Math.floor(r.width)-1,height=Math.floor(r.height)-1
     const hit=document.elementFromPoint(x+width/2,y+height/2)
     e.focus()
     return {rect:{x,y,width,height},focused:e===document.activeElement,selection:getSelection().containsNode(e,true),
       active:!!e.closest('button,a,[role=button],[tabindex],[data-copy-version]'),cursor:getComputedStyle(hit).cursor,
       isValid:getComputedStyle(e).userSelect==='none'&&e.getAnimations().length===0,
       sid:document.documentElement.dataset.rezSession??'',count:window.__checks}
   }.toString()+')('+JSON.stringify(query)+')')
   const before=await sample()
   assert(before.isValid&&!before.active&&!before.focused&&before.cursor==='default')
   const r=before.rect,bitmap=await shot(r)
   assert(r.width>8&&r.height>8&&bitmap.length&&new Set(bitmap).size>10)
   const xy={x:r.x+Math.floor(r.width/2),y:r.y+Math.floor(r.height/2),button:'left'}
   wc.sendInputEvent({type:'mouseMove',...xy});await wait(90)
   for(let i=1;i<=3;i++){
     for(const type of ['mouseDown','mouseUp'])wc.sendInputEvent({type,...xy,clickCount:i})
     await wait(70)
     const after=await sample()
     assert(!after.selection&&!after.focused&&!after.active&&after.sid===before.sid)
     assert((await shot(r)).equals(bitmap))
   }
   for(const keyCode of ['Enter','Space'])for(const type of ['keyDown','keyUp'])wc.sendInputEvent({type,keyCode})
   await wait(100)
   const after=await sample()
   assert(!after.selection&&!after.focused&&!after.active&&after.sid===before.sid)
   assert.equal(after.count.writes,0);assert.equal(after.count.button,0)
   assert(after.count.keys>=before.count.keys+2)
   assert((await shot(r)).equals(bitmap))
   log('PASS',query,'mouse x1/2/3, Enter and Space, identical pixels, no selection, focus, copy or button action')
 }
 const controls=await js('Array.from(document.querySelectorAll("button")).filter(e=>e.getBoundingClientRect().width>0).map(e=>(e.ariaLabel||e.innerText||"").trim())')
 assert(controls.some(x=>/新建会话|新对话|新建对话|新会话|New chat|New session/.test(x)))
 log('PASS separate new-session control remains')
}
