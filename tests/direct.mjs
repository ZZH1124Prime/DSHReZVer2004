import assert from 'node:assert/strict'
import net from 'node:net'
import {createRequire} from 'node:module'
import {once} from 'node:events'
import {pathToFileURL} from 'node:url'
const dir=process.argv[2]
const require=createRequire(import.meta.url)
const {connectBound}=require(dir+'/socket.node')
const server=net.createServer(socket=>socket.end('QA loopback'))
server.listen(0,'127.0.0.1')
await once(server,'listening')
try {
  const fd=await connectBound('lo','127.0.0.1',server.address().port)
  const sock=new net.Socket({fd,readable:true,writable:true})
  let content=''
  for await(const part of sock)content+=part.toString()
  assert.equal(content,'QA loopback')
  await assert.rejects(connectBound('absent-test0','127.0.0.1',server.address().port))
} finally {server.close()}
globalThis.fetch=async (url,options)=>options
const {validateAddress}=await import(pathToFileURL(dir+'/direct.mjs'))
for(const value of ['198.18.0.52','127.0.0.1','192.168.1.2','10.0.0.3']) assert.throws(()=>validateAddress(value))
assert.equal(validateAddress('1.1.1.1'),'1.1.1.1')
const params=await fetch('https://api.deepseek.com/anthropic/v1/messages')
assert.equal(typeof params.dispatcher.dispatch,'function')
assert.equal(params.redirect,'error')
assert.equal(await fetch('https://example.org'),undefined)
await assert.rejects(fetch('http://api.deepseek.com/'))
console.log('Native loopback, fake-IP refusal, HTTPS-only dispatcher and fail-closed checks passed')
