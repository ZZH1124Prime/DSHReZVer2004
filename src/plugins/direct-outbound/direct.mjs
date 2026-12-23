import fs from 'node:fs'
import path from 'node:path'
import { createRequire } from 'node:module'
import { lookup } from 'node:dns/promises'
import { Socket, BlockList } from 'node:net'
import { connect as tlsConnect } from 'node:tls'
const require = createRequire(import.meta.url)
const { connectBound } = require('./socket.node')
const { Agent } = require('undici')
const iface = process.env.DSHREZ_BOUND_INTERFACE
if (!iface || !/^[A-Za-z0-9_-]{1,15}$/.test(iface)) throw new Error('Missing bound interface')
const forbidden = new BlockList()
for (const range of ['0.0.0.0/8','10.0.0.0/8','100.64.0.0/10','127.0.0.0/8',
  '169.254.0.0/16','172.16.0.0/12','192.0.0.0/24','192.0.2.0/24','192.168.0.0/16',
  '198.18.0.0/15','198.51.100.0/24','203.0.113.0/24','224.0.0.0/3']) {
  const [addr, mask] = range.split('/')
  forbidden.addSubnet(addr, Number(mask))
}
export function validateAddress(address) {
  if (forbidden.check(address)) throw new Error('Direct mode requires a real public IPv4 answer. Check DNS and TUN policy.')
  return address
}
// This is evidence from the actual model transport, not an independent reachability probe.
function evidence(stage) {
  const runtime=process.env.XDG_RUNTIME_DIR
  if(!runtime)return
  const dir=path.join(runtime,'dshrezver2004')
  const file=path.join(dir,'outbound.json')
  const tmp=file+'.'+process.pid
  try{
    const stat=fs.lstatSync(dir)
    if(!stat.isDirectory()||stat.uid!==process.getuid()||(stat.mode&0o077))return
    fs.writeFileSync(tmp,JSON.stringify({pid:process.pid,interface:iface,stage,time:Date.now()}),{mode:0o600,flag:'wx'})
    fs.renameSync(tmp,file)
  }catch{/* Missing evidence stays unknown. No URL, IP, header, or request data is recorded. */}
}
async function connect(opts) {
  if (opts.hostname !== 'api.deepseek.com' || opts.protocol !== 'https:' || Number(opts.port||443)!==443) {
    throw new Error('Unapproved direct destination')
  }
  let fd, stage='dns'
  try{
    const {address}=await lookup(opts.hostname,{family:4})
    validateAddress(address)
    stage='binding-tcp'
    fd=await connectBound(iface,address,443)
  }catch(error){evidence(stage);throw error}
  const sock = new Socket({fd,readable:true,writable:true})
  return new Promise((resolve,reject)=>{
    const tls = tlsConnect({socket:sock,servername:opts.hostname,rejectUnauthorized:true,ALPNProtocols:['http/1.1']})
    const timer=setTimeout(()=>tls.destroy(new Error('Direct TLS handshake timed out')),10000)
    tls.once('error',e=>{clearTimeout(timer);evidence("tls");reject(e)})
    tls.once('secureConnect',()=>{ clearTimeout(timer);if(!tls.authorized){evidence("tls");tls.destroy();reject(new Error("TLS verification failed"));return} evidence("bound-tls");resolve(tls) })
  })
}
const direct = new Agent({connect(opts,callback){connect(opts).then(socket=>callback(null,socket),e=>callback(e,null))}})
const saved = globalThis.fetch
globalThis.fetch = (input, options) => {
  const url = new URL(input?.url ?? input)
  if(url.hostname!=='api.deepseek.com') return saved(input,options)
  if(url.origin!=='https://api.deepseek.com') return Promise.reject(new Error('Direct HTTPS origin required'))
  return saved(input,{...options,dispatcher:direct,redirect:'error'})
}
