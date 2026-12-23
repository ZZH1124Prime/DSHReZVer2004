// Test-only. No ordinary network calls or real credentials are permitted.
import net from 'node:net'
import fs from 'node:fs'
const real = net.Socket.prototype.connect
net.Socket.prototype.connect = function (...args) {
  const o = Array.isArray(args[0]) ? args[0][0] : args[0]
  if (o && typeof o==='object' && !o.path && !['127.0.0.1','::1','localhost'].includes(o.host||o.hostname)){
    fs.appendFileSync(process.env.QA_LOG,'unexpected network request\n')
    throw Error('Nonlocal request in QA')
  }
  return real.apply(this,args)
}
