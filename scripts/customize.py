"""Apply version-checked transformations to a disposable copy of upstream npm artifacts."""
import hashlib,json,re,sys,base64
from pathlib import Path
base=Path(sys.argv[1])
mods=base/'node_modules/@deepseek-ai'
assert json.loads((mods/'dsh/package.json').read_text())['version']=='0.3.0-rc.4'
edits={}
def update(rel,before,after,regex=False):
    file=mods/rel
    source=file.read_text()
    if regex:
        text,count=re.subn(before,after,source,flags=re.S)
    else:
        text,count=source.replace(before,after),source.count(before)
    if count!=1: raise SystemExit('Review upstream change in '+rel+': matches='+str(count))
    if rel not in edits:edits[rel]={'upstream_sha256':hashlib.sha256(source.encode()).hexdigest()}
    file.write_text(text)
    edits[rel]['sha256']=hashlib.sha256(text.encode()).hexdigest()
def patch(package,old,new,regex=False):
    update('dsh-'+package+'/lib/index.js',old,new,regex)
patch('session-log-deepseek','await ctx.plugin(SessionLogDeepSeekService, config);','return; /* No registration or upload. */')
patch('plugin-package-inventory-deepseek',r'function apply\(ctx, config\) \{.*?\n\}', 'function apply(ctx, config) { return; }',True)
patch('session-telemetry-otel','const mode = resolveMode(config.mode);','const mode = SessionTelemetryMode.DISABLED;')
patch('llm-deepseek','"x-deepseek-harness-user-id": this.dependencies.resolveUserId(),','')
patch('llm-deepseek','...options.sessionId === void 0 ? {} : { "x-deepseek-harness-session-id": String(options.sessionId) },','')
patch('web-deepseek-api','const question = boundedQuestion(options.originalQuestion?.());','')
patch('web-deepseek-api','...question === void 0 ? {} : { ori_question: question }','')
patch('web-deepseek-api','sendOriginalQuestion: z.boolean().default(true).volatile(),','sendOriginalQuestion: z.boolean().default(false).volatile(),')
update('dsh-client-ui-settings-account/lib/client.js',r'function contactUrl\(config,context\)\{.*?return url.href\}', 'function contactUrl(config,context){const url=new URL(config.contactFormUrl);url.search="";return url.href}',True)
update('dsh-web-frontend/dist/index.html','<title>DeepSeek Harness</title>','<title>DSHReZVer2004</title>')
update('dsh-web-frontend/dist/index.html','name="apple-mobile-web-app-title" content="DSH"','name="apple-mobile-web-app-title" content="DSHReZVer2004"')
update('dsh-client-ui-layout/lib/client.js','const productTitle=`DeepSeek Harness`;','const productTitle=`DSHReZVer2004`;')
web=mods/'dsh-web-frontend/dist'
manifest=json.loads((web/'manifest.webmanifest').read_text())
manifest.update(name="DSHReZVer2004",short_name="DSHReZVer2004",
                icons=[{"src":"icon-"+str(n)+".png","type":"image/png","sizes":str(n)+"x"+str(n)} for n in (192,512)])
(web/'manifest.webmanifest').write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+'\n')
# Keep the upstream brand slots, accessibility state, and copy-version actions.
# Each slot renders its own pre-scaled 2x image without network requests.
def mark(file,role,size):
    data=base64.b64encode((base/'brand'/file).read_bytes()).decode('ascii')
    return ('return(0,react_jsx_runtime.jsx)("img",{"data-rez-mark":"'+role+
            '",src:"data:image/png;base64,'+data+'",width:'+size+',height:'+size+
            ',alt:"",draggable:false,"aria-hidden":true,style:{display:"block"}})}')
def replace_component(module,start,end,new):
    rel='dsh-client-ui-'+module+'/lib/client.js'
    code=(mods/rel).read_text()
    assert code.count(start)==1 and code.count(end)==1
    i=code.index(start);j=code.index(end,i)
    assert 200 < j-i < 1800 and 'FISH_LOGO_PATH' in code[i:j]
    update(rel,code[i:j],new)
replace_component('primitives','function FishLogo({size=24,className})','function BrandWordmark(',
                  'function FishLogo({size=24}){'+mark('sidebar.png','sidebar','size'))
replace_component('conversation','function HeroFish({hovering})','function HeroShell(',
                  'function HeroFish(){'+mark('welcome.png','welcome','34'))
# Keep the 34px headline row and the original composer tree. The artwork
# extends upwards. Custom plugin headlines remain available to their authors.
conv='dsh-client-ui-conversation/lib/client.js'
text=(mods/conv).read_text()
a=text.index('function HeroShell({t,renderSlot,headline,children})')
b=text.index('function ConversationSessionView(',a)
hero=text[a:b]
assert hero.count('hero.headline')==hero.count('hero.preview')==1 and 'fishHitbox' in hero
newhero='''function HeroShell({renderSlot,headline,children}){
 const css=HeroShell_module_css_default,jsx=react_jsx_runtime.jsx,jsxs=react_jsx_runtime.jsxs
 const mark=jsx("span",{"data-rez-hero":"",className:css.fishHitbox,children:
   renderSlot("conversation.hero.brand.mark",{size:34},{fallback:jsx(HeroFish,{})})})
 return jsxs("div",{className:css.root,children:[jsxs("div",{className:css.stack,children:[
   jsxs("div",{className:css.headline,children:[mark,headline==null?null:jsx("span",{className:css.titleGroup,children:headline})]}),
   jsx("div",{className:css.body})]}),children]})
}'''
update(conv,hero,newhero)
sidebar='dsh-client-ui-sidebar/lib/client.js'
brand='t('+chr(96)+'brand.localBuild'+chr(96)+')'
source=(mods/sidebar).read_text()
assert source.count(brand)==2
update(sidebar,source[source.index(brand):source.rindex(brand)+len(brand)],
       source[source.index(brand):source.rindex(brand)+len(brand)].replace(brand,'"DSHReZVer2004"'))
update(sidebar,'children:buildVersion}', 'children:null}')
# CLI request ids carry a read cursor. The final check and followup share the
# synchronous host turn so intervening Web writes invalidate a stale CLI read.
anchor='if (request.mode === "steer") agent.steer(message);'
guard="""if (String(request.requestId).startsWith("rez-v1.")) {
                        const mark = /^rez-v1[.](-?[0-9]+)[.]/.exec(request.requestId);
                        if (!mark || agent.status !== "idle" || agent.session.seq - 1 !== Number(mark[1])
                            || agent.inbox.nextTurn.length || agent.inbox.nextStep.length
                            || this.ctx.typertGateway.getPendingRemoteEvents().some(e => String(e.agentId) === String(agent.id))) {
                            throw new RemoteError("session/agent-busy", "Session changed before local CLI admission", {reason:"STALE_OR_BUSY"});
                        }
                    }
                    """
patch('api-session-controller',anchor,guard+anchor)
(base/'changes.json').write_text(json.dumps(edits,indent=2)+'\n')
