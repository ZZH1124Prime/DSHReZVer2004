"""Wire a fail-closed, version-pinned pairing boundary into the disposable payload."""
import sys, json, hashlib, shutil
from pathlib import Path
base=Path(sys.argv[1]).resolve()
assert base.name=='payload' and base.parents[3].name.startswith('ubuntu-root.')
mods=base/'node_modules/@deepseek-ai'
meta=base/'changes.json'
changes=json.loads(meta.read_text())
for part in ['scope.mjs','attachments.mjs','admission.mjs','providers.mjs','posix-state.mjs','plugin.py','plugin.json','nearby.mjs','iroh.mjs','link.mjs','relay.mjs','radio.py','transport.json']:
    shutil.copyfile(Path('src/plugins/private-entry')/part,base/'plugins/private-entry'/part)
def stamp(path):return hashlib.sha256(path.read_bytes()).hexdigest()
def edit(name,expected,pairs,ui=False):
    rel='dsh-'+name+'/lib/'+('client' if ui else 'index')+'.js'
    p=mods/rel
    assert stamp(p)==expected,rel
    s=p.read_text()
    if not ui:s='import * as rezScope from "../../../../plugins/private-entry/scope.mjs";\n'+s
    for before,after in pairs:
        assert s.count(before)==1,(rel,before)
        s=s.replace(before,after)
    if name=='client-remote-connection' and not ui:
        start=s.index('const input = ticketInput.safeParse(value);')
        stop=s.index('} catch (error) {',start)
        s=s[:start]+s[stop:]
    p.write_text(s)
    changes.setdefault(rel,{'upstream_sha256':expected})['sha256']=stamp(p)
edit('client-remote-connection','211e40e2d8cc8f7940b1c636e3c2e0439e5dac8cdfc55aa48569bed666d4d786',[
 ('consume: (token) => !this.isStopped() && this.tickets.consume(token),','consume: () => false,'),
 ('const knownId = credentials.admit(fingerprint, device.id, expiresAt, session.renewed);',
  'if (!rezScope.privateOrigin(request.headers.host,ctx.webApp.getAdvertisedUrl()) || !rezScope.admit(device.id)) return; const knownId = credentials.admit(fingerprint, device.id, expiresAt, session.renewed);'),
 ('const body = await readBody(request, AbortSignal.any([lifetime, disconnected.signal]));',
  'const body = await readBody(request, AbortSignal.any([lifetime, disconnected.signal, AbortSignal.timeout(10000)]));'),
 ('const input = ticketInput.safeParse(value);', """if (!rezScope.privateOrigin(host,ctx.webApp.getAdvertisedUrl()) ||
            request.headers.cookie || request.headers.authorization || request.headers.origin ||
            request.url !== '/pairing/'+operation) {
            send(response,403,{status:'denied'});return;
        }
        const {code,cookie,...reply}=await rezScope.authenticate(operation,value,async()=>{
            const device=newBrowserIdentity(request,ctx.webServer.protocol==='https:');
            const issued=await issueCookie(request,device);
            return {device:device.id,cookie:issued&&!issued.includes('; Secure')?issued+'; Secure':issued};
        },()=>!stopped()&&!disconnected.signal.aborted&&!response.destroyed);
        send(response,code,reply,cookie?{'set-cookie':cookie}:{});
        return;
        const input = ticketInput.safeParse(value);"""),
 ('ctx.logger.warn("Pairing login could not complete; the applicant can retry the same request", error);',
  'ctx.logger.warn("Private authentication unavailable");'),
 ('credentials.identify(login.fingerprint, deviceId);', 'credentials.identify(login.fingerprint, deviceId); rezScope.identify(login.fingerprint,deviceId);'),
 ('const login = active.get(id);','rezScope.revoke(id); const login = active.get(id);'),
 ('owners.set(peer, login);','owners.set(peer, login); rezScope.pair(login);'),
 ('const session = verify(request);','if (!rezScope.allowed(request)) return; const session = verify(request);')])
edit('host-authentication-token','f70255ffe4c006212f6c09f55612dab95043639f13189e1b00ba713479b9b7aa',[
 ('this.logins.set(fingerprint, login);','this.logins.set(fingerprint, login); rezScope.desktop(peer);')])
edit('client-connection','afb7e16a34fa8fb4f765cf2dbe0775eaabe1cafb62b9f1bbe91a9690b2d57987',[
 ('if (route?.methods.has(request.method) === true) {','if (route?.methods.has(request.method) === true) { if(rezScope.mobile(peer))return Promise.resolve(new Response("forbidden",{status:403}));')])
edit('api-gateway','9040b94bf15da33ff8a0756e7cd408b269c149657d5ca3a1b1692892a22bf1b0',[
 ('claimsEndpoint(endpoint) {','claimsEndpoint(endpoint) { if(endpoint==="rez/mode")return true;'),
 ('async dispatchRpc(endpoint, payload, signal, peer) {','''async dispatchRpc(endpoint, payload, signal, peer) {
        if(endpoint==="rez/mode"||rezScope.mobile(peer))return rezScope.rpc(this,endpoint,payload,signal,peer,(e,p)=>this.dispatchInternal(e,p,signal,peer));
        return this.dispatchInternal(endpoint,payload,signal,peer);
    }
    async dispatchInternal(endpoint,payload,signal,peer){'''),
 ('async openWireStream(endpoint, payload, uplink, peer, signal, control, uplinkWindow) {','''async openWireStream(endpoint, payload, uplink, peer, signal, control, uplinkWindow) {
        const open=p=>this.rezInternalStream(endpoint,p,uplink,peer,signal,control,uplinkWindow);
        if(rezScope.mobile(peer))return rezScope.stream(peer,endpoint,payload,open);
        return open(payload);
    }
    async rezInternalStream(endpoint,payload,uplink,peer,signal,control,uplinkWindow){'''),
 ('client.queue.push(wire);','if(!rezScope.mobile(client.peer))client.queue.push(wire);'),
 ('deliverRemoteEvent(pending, client) {','deliverRemoteEvent(pending, client) { if(!rezScope.approveFrame(client.peer,pending.frame))return;')])
edit('api-session-controller','7c5555747126eabf1b225f6a259f7e3b5992447b8bb0dd4f8a79c4588322ad79',[
 ('agent.model.select(selected);','const scoped=rezScope.guard(agent,true); agent.model.select(selected);'),
 ('this.ctx.agentDefaultModel.saveSelection(selected).catch','if(!scoped)this.ctx.agentDefaultModel.saveSelection(selected).catch'),
 ('const accepted = titles.rename(agent.session, request.title);','rezScope.guard(agent,true); const accepted = titles.rename(agent.session, request.title);'),
 ('if (String(request.requestId).startsWith("rez-v1.")) {','rezScope.guard(agent); if (String(request.requestId).startsWith("rez-v1.")) {'),
 ('agent.cancel({ kind: "user" }, { keepInbox: true });','rezScope.guard(agent); agent.cancel({ kind: "user" }, { keepInbox: true });')])
# Show all source immediately. Only activate grammar work after the first
# quiet interval in a growing fence. Preserve the original settled branch,
# diff rendering, selection, wrap, copy and the 32 KiB plain-text threshold.
edit('client-ui-primitives','c3e53a5708503e464beed0b7a35eff86b30e750fda0a8634434adcdec215d325',[
 ('const highlighting=useViewportHighlighting(rootRef,diffRows===void 0?lang:'+chr(96)+'diff'+chr(96)+');',
  '''const rezEligible=useViewportHighlighting(rootRef,diffRows===void 0?lang:`diff`)&&trimmed.length<=32768;
 const [rezReady,rezActivate]=(0,react.useState)(false);
 (0,react.useEffect)(()=>{
   if(!rezEligible||streaming!==true||diffRows!==void 0||rezReady)return;
   const timer=setTimeout(()=>rezActivate(true),200);
   return ()=>clearTimeout(timer)
 },[rezEligible,streaming,diffRows,rezReady,trimmed]);
 const highlighting=rezEligible&&(diffRows!==void 0||streaming!==true||rezReady);''')],True)
edit('client-ui-conversation','f62091e5e13a21726d4193bd8277b518bcfea0b526f2a646bd7a550ef44f31a1',[
 ('const session=useSession(snapshot=>snapshot);const Views=useFactorySlot(','''const session=useSession(snapshot=>snapshot);
 (0,react.useLayoutEffect)(()=>{const doc=document.documentElement;doc.dataset.rezSession=sessionId??"";
 return ()=>{delete doc.dataset.rezSession}},[sessionId]);const Views=useFactorySlot(''')],True)
edit('client-remote-connection','901d3747ac2000d2de5d71e2a13b83755e1a0fc5c24bc31e54a1698ac124281f',[('批准后，该浏览器将获得此应用的完整访问权限，也可以批准其他设备', '允许后，设备可使用受限会话功能。接管需在手机连接中单独授权。'), ('Approval gives that browser full access to this app, including approving other devices.', 'Allow restricted session access. Takeover requires separate device permission.'), ('allow or deny full owner access for the requesting browser.', 'allow or deny restricted session access for this device.')],True)
meta.write_text(json.dumps(changes,indent=2)+'\n')
