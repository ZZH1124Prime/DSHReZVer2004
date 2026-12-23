const assert=require('node:assert/strict')
const path=require('node:path')
const {valid,install}=require(path.resolve(process.argv[2],'client/authorization.cjs'))
const origin='http://127.0.0.1:32084'
const host='platform.deepseek.com'
const page='/dsh/authorize'
const q='?authorize_id=synthetic'
const accepted='https://'+host+page+q
assert(valid(accepted))
for(const input of [
 'about:blank','javascript:void(0)','file:///etc/passwd','custom://'+host+page+q,
 'http://'+host+page+q,'https://user@'+host+page+q,
 'https://'+host+'.invalid'+page+q,'https://'+host+':8443'+page+q,'https://'+host+'/other'+q,
 'https://'+host+'/dsh/../dsh/authorize'+q,accepted+'#x',accepted+'\n',accepted+'\\x',null,{}
])assert(!valid(input))
const frame={url:origin+'/'},wc={mainFrame:frame,getURL:()=>origin+'/'}
let handler
install(wc,{handle:(_name,f)=>{handler=f}},origin)
for(const event of [{sender:{},senderFrame:frame},{sender:wc,senderFrame:null},{sender:wc,senderFrame:{url:frame.url}}])
 assert.equal(handler(event,accepted),'invalid')
frame.url='https://untrusted.invalid/'
assert.equal(handler({sender:wc,senderFrame:frame},accepted),'invalid')
console.log('destination, scheme, main-frame and sender checks passed')
