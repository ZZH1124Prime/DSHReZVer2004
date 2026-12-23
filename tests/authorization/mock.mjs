// Run only with the loopback guard and a disposable profile. No real sign-in.
import fs from 'node:fs'
const mark=s=>fs.appendFileSync('events',s+'\n')
const real=globalThis.fetch
globalThis.fetch=async (dest,init)=>{
 const u=new URL(dest.url||dest)
 if(u.hostname==='127.0.0.1')return real(dest,init)
 if(!['platform.deepseek.com','harness.deepseek.com','api.deepseek.com'].includes(u.hostname))return new Response('',{status:403})
 const ok=data=>Response.json({code:0,data:{biz_code:0,biz_data:data}})
 if(u.pathname==='/auth-api/v0/dsh/auth_init'){
  const data=JSON.parse(init.body)
  const cb=new URL(data.redirect_uri)
  if(cb.hostname!=='127.0.0.1'||cb.pathname!=='/oauth/callback'||data.login_source!=='web')throw Error('Unexpected callback')
  mark('init')
  const poll=setInterval(async()=>{
   if(!fs.existsSync('handoff'))return
   clearInterval(poll)
   cb.searchParams.set('state',data.state)
   cb.searchParams.set('code','fake-code')
   try {
    const response=await real(cb,{redirect:'manual'})
    mark('callback-'+response.status)
    if(new URL(response.headers.get('location')).pathname==='/dsh/authorized')mark('completion')
   }catch{mark('callback-error')}
  },100)
  poll.unref()
  return ok({authorize_url:u.origin+'/dsh/authorize?authorize_id=synthetic',authorize_id:'synthetic',expires_in:300})
 }
 if(u.pathname.endsWith('/auth_exchange')){
  if(JSON.parse(init.body).code!=='fake-code')throw Error('Wrong code')
  mark('exchange')
  return ok({token:'synthetic-profile-only',authorized_url:u.origin+'/dsh/authorized'})
 }
 if(u.pathname.endsWith('/get_user_summary'))return ok({normal_wallets:[{currency:'CNY',balance:'1.00'}],bonus_wallets:[]})
 if(u.pathname.endsWith('/current'))return ok({id:'web-user',email:'',id_profile:{name:'Web User'}})
 return ok({})
}
