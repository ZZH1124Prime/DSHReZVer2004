// Synthetic public presentation chunks only. No model connection or credential.
import '../../tests/loopback.mjs'
import http from 'node:http'
import {writeFileSync,renameSync} from 'node:fs'
// Read-only telemetry for the isolated admission queue, never loaded by the package.
if(process.env.QA_ADMISSION){
 const {Admission}=await import(process.env.QA_ADMISSION)
 const take=Admission.prototype.take,path=process.env.QA_QUEUE
 let gate,peakWaiting=0,peakRunning=0
 Admission.prototype.take=function(...args){
  const ticket=take.apply(this,args)
  gate=this
  const u=this.usage
  peakWaiting=Math.max(peakWaiting,u.waiting);peakRunning=Math.max(peakRunning,u.running)
  return ticket
 }
 setInterval(()=>{
  if(!gate)return
  writeFileSync(path+'.tmp',JSON.stringify({...gate.usage,peakWaiting,peakRunning}))
  renameSync(path+'.tmp',path)
 },1000).unref()
}
if(process.env.QA_DETAIL){
 const path=process.env.QA_DETAIL
 setInterval(()=>{
  const {heapUsed,external}=process.memoryUsage()
  writeFileSync(path+'.tmp',JSON.stringify([heapUsed,external]))
  renameSync(path+'.tmp',path)
 },250).unref()
}
const sleep=ms=>new Promise(done=>setTimeout(done,ms))
const server=http.createServer(async(req,res)=>{
 if(req.method!=='POST'||req.url!=='/anthropic/v1/messages'||req.headers['x-api-key']!=='qa-fake-only'){res.writeHead(403);res.end();return}
 let body=''
 for await(const part of req)body+=part
 const latest=JSON.stringify(JSON.parse(body).messages.at(-1))
 const asking=latest.includes('Android 一')||latest.includes('Android 二'), cancel=latest.includes('Android stop')
 const permission=latest.includes('Android permission')&&!latest.includes('tool_result')
 const thought=asking&&!body.includes('Android 二')||latest.includes('电脑端的新问题')
 const emit=f=>res.write('event: '+f.type+'\ndata: '+JSON.stringify(f)+'\n\n')
 res.writeHead(200,{'content-type':'text/event-stream'})
 emit({type:'message_start',message:{type:'message',role:'assistant',id:'msg_preview',model:'preview',usage:{input_tokens:2,output_tokens:0},content:[]}})
 if(permission){
  const params={command:'printf QA-SYNTHETIC-OK',description:'Print inert fixture text only',sandbox_permissions:'workspace-write',justification:'Check single-use authorization within an isolated synthetic session.'}
  emit({type:'content_block_start',index:0,content_block:{type:'tool_use',id:'toolu_'+(latest.includes('allow')?'first':'second'),name:'bash',input:{}}})
  emit({type:'content_block_delta',index:0,delta:{type:'input_json_delta',partial_json:JSON.stringify(params)}})
  emit({type:'content_block_stop',index:0})
  emit({type:'message_delta',delta:{stop_reason:'tool_use'},usage:{output_tokens:7}})
  emit({type:'message_stop'})
  res.end()
  return
 }
 let index=0
 async function block(kind,fragments){
  const key=kind==='thinking'?'thinking':'text'
  emit({type:'content_block_start',index,content_block:{type:kind,[key]:''}})
  for(const text of fragments){
   if(res.destroyed)return
   emit({type:'content_block_delta',index,delta:{type:kind+'_delta',[key]:text}})
   await sleep(asking||cancel?300:latest.includes("Android 带宽")?45:25)
  }
  emit({type:'content_block_stop',index:index++})
 }
 if(process.env.QA_STRESS&&latest.includes('长答压力')){
  await block('thinking',Array.from({length:16},(_,i)=>'公开思考样例'+i+'。'.repeat(1000)))
  const short=process.env.QA_FENCE==='short',type=short?'js':process.env.QA_FENCE||'js', fence=type==='raw'?'':'\u0060'.repeat(3)
  await block('text',['分批返回\n\n'+fence+(fence?type:'')+'\n',...Array.from({length:short?4:72},(_,i)=>('console.log('+i+') // synthetic sample\n').repeat(38)),'\n'+fence+'\n长答结束'])
  await sleep(24000)
 }else if(latest.includes('Android 带宽')){
   await block('text',Array.from({length:160},(_,i)=>String(i)+':'+('示例-x'.repeat(1024))+'。'))
 }else if(process.env.QA_STRESS)await block('text',['本地预览 · '+('可滚动的合成消息。'.repeat(18))])
 else{
 if(thought)await block('thinking',['公开摘要一','、公开摘要二'])
 await block('text',['本地预览','分段一','分段二','完成'])
 if(cancel)await sleep(6400)
 }
 if(res.destroyed)return
 emit({type:'message_delta',delta:{stop_reason:'end_turn',stop_sequence:null},usage:{output_tokens:1}})
 emit({type:'message_stop'})
 res.end()
})
await new Promise((done,reject)=>server.once('error',reject).listen(0,'127.0.0.1',done))
server.unref()
process.env.DEEPSEEK_BASE_URL='http://127.0.0.1:'+server.address().port+'/anthropic'
process.env.DEEPSEEK_API_KEY='qa-fake-only'
