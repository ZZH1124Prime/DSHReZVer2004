"""Remove only the two decorative brand interactions from the Ubuntu rc.4 payload."""
from pathlib import Path
import sys, hashlib, json, base64
base=Path(sys.argv[1]).resolve()
assert base.name=='payload' and base.parents[3].name.startswith('ubuntu-root.')
mods=base/'node_modules/@deepseek-ai'
manifest=base/'changes.json'
changes=json.loads(manifest.read_text())

def apply(rel,expected,transform):
    file=mods/rel
    body=file.read_text()
    assert hashlib.sha256(body.encode()).hexdigest()==changes[rel]['sha256']==expected,rel
    result=transform(body)
    assert result!=body
    file.write_text(result)
    changes[rel]['sha256']=hashlib.sha256(result.encode()).hexdigest()

def span(body,start,end,insert=''):
    assert body.count(start)==1,start
    a=body.index(start)
    b=body.index(end,a+len(start))
    assert 0<b-a<2800
    return body[:a]+insert+body[b:]

def sidebar(s):
    # Drop the version handler, state and toast, and the duplicate "new chat"
    # button. Keep the separate new-chat action, sidebar toggle, and slots.
    s=span(s,'const buildVersion=localBuildVersion();','const openPanel=')
    s=span(s,'const copyVersion=version=>','const darwinDesktop=')
    toast='copiedToast!==null&&'
    assert s.count(toast)==1 and s.count('},copiedToast),')==1
    s=s[:s.index(toast)]+s[s.index('},copiedToast),')+len('},copiedToast),'):]
    # Use the actual welcome bitmap from visuals.py only in the sidebar
    # fallback. Other slots and the application/tray icons remain independent.
    image=(base/'brand/welcome.png').read_bytes()
    assert hashlib.sha256(image).hexdigest()=='48c30f3234e727db516502bd31dcf03e333111395f9767367091c5496ec67f9e'
    jsx='''wide&&(()=>{
 const css=SidebarRoot_module_css_default,jsx=react_jsx_runtime.jsx,jsxs=react_jsx_runtime.jsxs
 const label=jsx("span",{className:css.localBuildBrand,children:jsx("span",{className:css.localBuildTitle,children:"DSHReZVer2004"})})
 return jsx("span",{className:clsx(css.brand,css.wide),"data-rez-brand":"",style:{cursor:"default",WebkitAppRegion:"no-drag",userSelect:"none"},
  children:jsxs("span",{className:css.brandIdentity,children:[
   jsx("span",{className:css.brandMark,children:renderSlot("sidebar.brand.mark",{size:30},{fallback:jsx("img",{"data-rez-mark":"sidebar",src:"data:image/png;base64,__WELCOME__",width:30,height:30,style:{display:"block"},alt:"",draggable:false,"aria-hidden":true})})}),
   jsx("span",{className:css.brandName,children:renderSlot("sidebar.brand.name",{},{fallback:label})})
  ]})})
})()'''
    jsx=jsx.replace('__WELCOME__',base64.b64encode(image).decode('ascii'))
    s=span(s,'wide&&(()=>{const identity=',',!darwinDesktop&&toggle',jsx)
    assert not any(t in s for t in ('data-copy-version','copiedToast','setCopiedToast','copyVersion(','writeClipboard'))
    assert 'sidebar.session.action' in s and 'openNewSession' in s
    return s

def hero(s):
    old='{"data-rez-hero":"",className:css.fishHitbox,children:'
    assert s.count(old)==1
    return s.replace(old,'{"data-rez-hero":"","aria-hidden":true,style:{display:"inline-flex",flex:"none",alignItems:"center",justifyContent:"center",userSelect:"none"},children:')

def style(s):
    # The old image inherited user-select:auto even through pointer-events:none.
    # Don't change selection for chat text, links or code.
    assert s.count('<style id="rez-workspace">')==1
    # Electron may temporarily expose a zero-width titlebar area on resize.
    s=s.replace('right:max(152px,calc(100vw - env(titlebar-area-width,100vw) + 12px))',
                'right:clamp(152px,calc(100vw - env(titlebar-area-width,100vw) + 12px),min(220px,55vw))')
    s=s.replace('body:has([aria-modal=true]) #rez-workspace-actions{visibility:hidden}',
                'body:has([aria-modal=true]:not([hidden]):not([aria-hidden=true]):not([data-state=closed])) #rez-workspace-actions{visibility:hidden}')
    css='''
[data-rez-hero], [data-rez-hero] *, [data-rez-brand], [data-rez-brand] * {
 user-select:none!important;-webkit-user-drag:none!important;cursor:default!important
}
[data-rez-hero] img[data-rez-mark=welcome] {pointer-events:auto!important}
[data-rez-brand] * {pointer-events:none!important}
#root [data-rez-brand] [class$="_brandIdentity"] {height:30px;gap:7px;transform:none}
#root [data-rez-brand] [class$="_brandMark"] {transform:none}
#root [data-rez-brand] [class$="_localBuildTitle"] {
 font-size:15px;line-height:20px;font-weight:600;letter-spacing:0
}
[data-rez-brand], [data-rez-brand] * {-webkit-app-region:no-drag!important}
[data-rez-hero]::selection,[data-rez-hero] *::selection,[data-rez-brand]::selection,[data-rez-brand] *::selection {background:transparent}
'''
    return s.replace('<style id="rez-workspace">','<style id="rez-workspace">'+css)
apply('dsh-client-ui-sidebar/lib/client.js','6f8857387f952b87c8e1c293aeacd4df9962c7cc7bad693900ad31fb2445fa6b',sidebar)
apply('dsh-client-ui-conversation/lib/client.js','41fd720616e43a079249ebb57850f0e74255c840f68fbb83deb92fd424509997',hero)
apply('dsh-web-frontend/dist/index.html','bc4897f9b695643f3d7bcce9b39ad31e5a1f2309d410099596278e291cc3fda3',style)
manifest.write_text(json.dumps(changes,indent=2)+'\n')
