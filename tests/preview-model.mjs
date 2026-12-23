// Only used by the explicitly launched local brand preview. No model connection.
import './loopback.mjs'
import http from 'node:http'
const service=http.createServer((req,res)=>{
 req.resume()
 if (req.method!=='POST'||req.url!=='/anthropic/v1/messages'||req.headers['x-api-key']!=='qa-fake-only') {
  res.writeHead(404);res.end();return
 }
 const frames=[
  {type:'message_start',message:{type:'message',role:'assistant',id:'msg_preview',model:'preview',usage:{input_tokens:1,output_tokens:0},content:[]}},
  {type:'content_block_start',index:0,content_block:{type:'text',text:''}},
  {type:'content_block_delta',index:0,delta:{type:'text_delta',text:'已收到测试消息。这是本地预览，未连接真实模型。'}},
  {type:'content_block_stop',index:0},
  {type:'message_delta',delta:{stop_reason:'end_turn',stop_sequence:null},usage:{output_tokens:1}},
  {type:'message_stop'}]
 res.writeHead(200,{'content-type':'text/event-stream'})
 for (const frame of frames)res.write('event: '+frame.type+'\ndata: '+JSON.stringify(frame)+'\n\n')
 res.end()
})
await new Promise((done,reject)=>service.once('error',reject).listen(0,'127.0.0.1',done))
service.unref()
process.env.DEEPSEEK_BASE_URL='http://127.0.0.1:'+service.address().port+'/anthropic'
process.env.DEEPSEEK_API_KEY='qa-fake-only'
