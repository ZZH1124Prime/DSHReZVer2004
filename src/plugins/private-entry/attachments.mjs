// Phone staging deliberately never accepts an upstream receipt, URL, or path.
// A reconnect with the same verified device can resume the same bounded upload.
// On restart only file bytes may have to be retransmitted, never a prompt.
import {createHash} from 'node:crypto'
const CHUNK=96*1024, MAX=8*1024*1024
const pending=new Map()
const cleanName=n=>typeof n==='string'&&n.trim()===n&&n.length>0&&Buffer.byteLength(n)<=180&&
  !/[\p{Cc}\p{Cf}\\/:]/u.test(n)&&!n.startsWith('.')
const formats={
 'image/jpeg':/\.jpe?g$/i,'image/png':/\.png$/i,'image/webp':/\.webp$/i,
 'application/pdf':/\.pdf$/i,
 'text/plain':/\.(txt|log|md|markdown|csv|tsv|json|jsonl|toml|ya?ml|xml|tex|py|js|ts|java|kt|go|rs|sql|c|cc|cpp|h|hpp|css|html)$/i
}
function check(x){if(!x)throw Error('Invalid attachment')}
function drop(item){
 if(pending.get(item.key)===item)pending.delete(item.key)
 item.data=null
}
export function discard(device){
 for(const item of pending.values())if(item.owner===device)drop(item)
}
function sweep(){
 for(const item of pending.values())if(item.until<Date.now()&&!item.busy)drop(item)
}
setInterval(sweep,30000).unref()
function contentOK(bytes,kind){
 if(kind==='text/plain'){
   const text=new TextDecoder('utf-8',{fatal:true}).decode(bytes)
   return !text.includes('\0')
 }
 // Native image admission performs full image validation and normalization.
 return kind!=='application/pdf'||bytes.subarray(0,5).equals(Buffer.from('%PDF-'))
}
export async function stage(owner,a,service,signal,vision){
 const {sid,id,name,size,mime,sha256,offset,chunk}=a
 const key=owner.device+':'+id
 sweep()
 let item=pending.get(key)
 if(a.action==='attachment'){
   check(cleanName(name)&&Object.hasOwn(formats,mime)&&typeof mime==='string'&&formats[mime].test(name)&&
     Number.isInteger(size)&&size>0&&size<=MAX&&typeof sha256==='string'&&/^[a-f0-9]{64}$/.test(sha256))
   if(mime.startsWith('image/')&&!await vision())return {error:'image'}
   check(!owner.revoked&&!signal.aborted)
   item=pending.get(key)
   if(item){
     check(item.owner===owner&&item.sid===sid&&item.name===name&&item.mime===mime&&item.size===size&&item.sha256===sha256)
   }else{
     const records=[...pending.values()],mine=records.filter(f=>f.owner===owner)
     const bytes=rows=>rows.reduce((n,f)=>n+f.size,0)
     if(mine.length>=8||bytes(mine)+size>MAX*2||bytes(records)+size>64*1024*1024||records.length>=240)return {error:'busy'}
     item={key,owner,sid,sha256,name,size,mime,data:Buffer.alloc(size),offset:0}
     pending.set(key,item)
   }
   item.until=Date.now()+300000
   return {offset:item.offset,ready:!!item.receipt}
 }
 if(!item)return {error:'expired'}
 check(item.sid===sid&&item.owner===owner&&!item.busy)
 if(a.action==='discard'){drop(item);return {removed:true}}
 check(!item.receipt&&Number.isSafeInteger(offset)&&offset===item.offset&&typeof chunk==='string'&&chunk.length>0&&chunk.length<=CHUNK*4/3)
 const part=Buffer.from(chunk,'base64')
 check(part.toString('base64')===chunk&&part.length===Math.min(CHUNK,item.size-offset))
 part.copy(item.data,offset);item.offset+=part.length;item.until=Date.now()+300000
 if(item.offset!==item.size)return {offset:item.offset,ready:false}
 item.busy=true
 try{
   const data=item.data
   check(createHash('sha256').update(data).digest('hex')===item.sha256&&contentOK(data,item.mime))
   const input={sessionId:sid,name:item.name,signal,data:(async function*(){for(let i=0;i<data.length;i+=CHUNK)yield data.subarray(i,i+CHUNK)})()}
   const result=item.mime.startsWith('image/')?await service.uploadImageStream({...input,mediaType:item.mime}):await service.uploadStream(input)
   check(!owner.revoked&&!signal.aborted&&typeof result.receiptId==='string')
   item.data=null;item.receipt=result.receiptId
   return {offset:item.offset,ready:true}
 }catch{
   drop(item);return {error:'invalid'}
 }finally{item.busy=false}
}
export function bind(owner,request){
 sweep()
 const held=new Set()
 const content=request.content.map(p=>{
   if(p.type==='text')return p
   const f=pending.get(owner.device+':'+p.upload)
   check(f?.owner===owner&&f.sid===request.sessionId&&f.receipt&&!f.busy&&!held.has(f))
   held.add(f)
   return {type:'file',receiptId:f.receipt}
 })
 check([...held].reduce((n,f)=>n+f.size,0)<=MAX)
 for(const f of held)f.busy=true
 return {request:{...request,content},release(ok){
   for(const f of held){f.busy=false;if(ok)drop(f)}
 }}
}
