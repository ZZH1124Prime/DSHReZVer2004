"""Version checked overlay for copied packages. The upstream checkout stays clean."""
import hashlib,json,re,base64,subprocess,sys,tempfile
from pathlib import Path

base=Path(sys.argv[1]).resolve()
source=Path(__file__).resolve().parents[1]/'src/themes/stone'
theme=json.loads((source/'manifest.json').read_text())
icons=json.loads((source/'icons.json').read_text())
mods=base/'node_modules/@deepseek-ai'
assert theme['theme']=='stone' and theme['api']==1
assert theme['upstream']=='0.3.0-rc.4'==json.loads((mods/'dsh/package.json').read_text())['version']
assert theme['title']=='DSHReZVer2004'
assert all(re.fullmatch('[a-z-]+',k) and re.fullmatch('[MLVHZ0-9 .,]+',d) for k,d in icons.items())
assert set(theme['palette'])==set(theme['dark'])
for mode in ('palette','dark'):
    assert all(re.fullmatch('[a-z]+',k) and re.fullmatch('#[0-9a-f]{6}',v) for k,v in theme[mode].items())
assert all((base/'brand'/v).is_file() for v in theme['icons'].values())
assert not any(base==p or p in base.parents for p in (Path.home()/'.local',Path('/opt'),Path('/usr'),Path('/etc'))), 'Only theme a disposable staging tree'
out=base/'ui-theme'
out.mkdir(exist_ok=True)
(out/'manifest.json').write_text(json.dumps(theme,indent=2)+'\n')
def variables(mode):
    return '{'+''.join('--rez-'+k+':'+v+';' for k,v in theme[mode].items())+'}'
css=('html[data-rez-theme] body'+variables('palette')+
     'html[data-rez-theme] body[data-ds-dark-theme]'+variables('dark')+
     '@media(prefers-color-scheme:dark){html[data-rez-theme] body:is(.rez-pair,.rez-failure)'+variables('dark')+'}\n'+
     (source/'theme.css').read_text())
assert all(k not in css for k in ('</',chr(96),chr(36)+'{','\\','@import','url(','animation:','filter:'))
(out/'theme.css').write_text(css)
(out/'gtk.css').write_text(''.join('@define-color '+k+' '+v+';\n' for k,v in theme['palette'].items())+(source/'gtk.css').read_text())
with tempfile.TemporaryDirectory() as tmp:
    svg=Path(tmp)/'icon.svg'
    for k in ('panel-left','terminal','remote-connection','power','refresh','save','check','settings','gauge','clock','arrow','info','play','shield','layers','eye','search','close','window','list-pen','globe'):
        if k not in icons: continue
        svg.write_text('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16" fill="none" stroke-linejoin="bevel" stroke-linecap="square" stroke-width="1.25">'
          +'<path d="'+icons[k]+'" transform="translate(0 .7)" stroke="#ffffff" opacity=".65"/>'
          +'<path d="'+icons[k]+'" stroke="'+theme['palette']['ink']+'"/></svg>')
        subprocess.run(['gdk-pixbuf-thumbnailer','-s','16',str(svg),str(out/(k+'.png'))],check=True)
edits=json.loads((base/'changes.json').read_text())
def patch(rel,before,after,n=1):
    file=mods/rel
    text=file.read_text()
    if text.count(before)!=n: raise ValueError('Check upstream theme hook: '+rel)
    digest=hashlib.sha256(text.encode()).hexdigest()
    if rel in edits:assert digest==edits[rel]['sha256']
    else:edits[rel]={'upstream_sha256':digest}
    text=text.replace(before,after)
    file.write_text(text)
    edits[rel]['sha256']=hashlib.sha256(text.encode()).hexdigest()
web='dsh-web-frontend/dist/index.html'
patch(web,'<html lang="en">','<html lang="en" data-rez-theme="stone">')
main_css=(source/'main.css').read_text()
assert not any(x in main_css for x in ('</','url(','filter:','animation:','@import','font-family:'))
patch(web,'</head>','<style id="rez-theme">'+css+'</style><style id="rez-workspace">'+main_css+'</style></head>')
auth='dsh-client-remote-connection/lib/index.js'
patch(auth,'<html lang="en"><head>','<html lang="en" data-rez-theme="stone"><head>')
mobile_icon=base64.b64encode((base/'brand/app-32.png').read_bytes()).decode('ascii')
patch(auth,'<head><meta charset="utf-8">','<head><meta charset="utf-8"><link rel="icon" type="image/png" href="data:image/png;base64,'+mobile_icon+'">')
patch(auth,'</style></head><body><main class="page">',css+'</style></head><body class="rez-pair"><main class="page">')
# Reuse the existing theme/change machinery. User widget overrides still win.
primitives='dsh-client-ui-primitives/lib/client.js'
assert all(name in (mods/primitives).read_text() for name in ('D8qCfW_primary','D8qCfW_outline'))
hook='const ICON_SYMBOLS=Object.freeze('
impl='''const REZ_PATHS=%s;
function rezArtwork(glyph,weight,artwork){
 const key=glyph.replace(/-(outline|fill)$/,"")
 const d=REZ_PATHS[key]
 if(!d)return artwork.svg(STROKES[weight])
 const width=weight==="medium"||glyph.endsWith("-fill")?"1.5":"1.18"
 return '<svg xmlns="http://www.w3.org/2000/svg" data-rez-glyph="'+key+'" viewBox="0 0 16 16" fill="none" stroke-linejoin="bevel" stroke-linecap="square" stroke-width="'+width+'"><path d="'+d+'" transform="translate(0 .6)" stroke="var(--rez-highlight)" opacity=".7"/><path d="'+d+'" stroke="currentColor"/></svg>'
}
'''%json.dumps(icons,separators=(',',':'))
patch(primitives,'artwork.svg(STROKES[weight])','rezArtwork(glyph,weight,artwork)')
patch(primitives,hook,impl+hook)
# Only the arrow path changes. JSX, busy indicator, queue, stop and labels remain native.
composer='dsh-client-ui-conversation/lib/client.js'
text=(mods/composer).read_text()
assert 'uV2eYG_primary' in text and 'uV2eYG_card' in text
arrow=re.search(r'M8[.]3125 0[.]980183C[0-9. A-Z]+Z',text)[0]
# Bevel only the send glyph. Keep the actual button, busy, stop and retry branches.
q=chr(96)
anchor='children:(0,react_jsx_runtime.jsx)('+q+'path'+q+',{d:'+q+arrow+q+',fill:'+q+'currentColor'+q+'})'
shape='M7.25 1.15H8.75L14.5 6.9L13.05 8.35L9.1 4.4V14.55H6.9V4.4L2.95 8.35L1.5 6.9Z'
paths=[]
for k,offset,fill in [('highlight',.7,'var(--rez-sheen,transparent)'),('cut',-.52,'var(--rez-cut,transparent)'),('face',0,'currentColor')]:
    attrs={'d':shape,'transform':'translate(0 '+str(offset)+')','fill':fill,'data-rez-arrow':k}
    paths.append('(0,react_jsx_runtime.jsx)("path",'+json.dumps(attrs)+',"'+k+'")')
patch(composer,anchor,'children:['+','.join(paths)+']')
(base/'changes.json').write_text(json.dumps(edits,indent=2)+'\n')
print('Theme',theme['theme'],len(icons),'paths, overlay applied to',base.name)
