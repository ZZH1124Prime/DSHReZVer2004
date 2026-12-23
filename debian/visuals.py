"""Apply static Ubuntu artwork and GTK assets to the Debian copy only."""
import hashlib,base64,json,sys,tempfile,subprocess,shutil
from pathlib import Path
base=Path(sys.argv[1]).resolve()
assert base.name=='payload' and base.parents[3].name.startswith('ubuntu-root.')
src=Path('src')
stone=src/'themes/stone'
target=base/'ui-theme'
brand=base/'brand'
# Refresh source assets that can predate these overlays in a prepared tree.
shutil.copyfile(stone/'gtk.css',base/'themes/stone/gtk.css')
theme=json.loads((stone/'manifest.json').read_text())
icons=json.loads((stone/'icons.json').read_text())
icons['eye-off']=icons['eye']+'M2 1.5L14 14.5'
assert theme['theme']=='stone' and theme['upstream']=='0.3.0-rc.4'
for light,mode in [(True,'palette'),(False,'dark')]:
    folder=target/('light' if light else 'dark')
    folder.mkdir(exist_ok=True)
    colors=theme[mode]
    (target/('gtk.css' if light else 'gtk-dark.css')).write_text(''.join('@define-color '+k+' '+v+';\n' for k,v in colors.items())+(stone/'gtk.css').read_text())
    with tempfile.TemporaryDirectory() as tmp:
        svg=Path(tmp)/'icon.svg'
        for key in ('gauge','remote-connection','globe','eye','eye-off','layers','list-pen','search','save','clock','info','shield','check','close'):
            if key not in icons:continue
            svg.write_text('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16" fill="none" stroke-linejoin="bevel" stroke-linecap="square" stroke-width="1.25">'
                +'<path d="'+icons[key]+'" transform="translate(0 .7)" stroke="'+colors['highlight']+'" opacity=".70"/>'
                +'<path d="'+icons[key]+'" stroke="'+colors['ink']+'"/></svg>')
            for n in ([16,22] if key in ('gauge','remote-connection','globe') else [16]):
                output=folder/(key+('-large' if n==22 else '')+'.png')
                subprocess.run(['gdk-pixbuf-thumbnailer','-s',str(n),str(svg),str(output)],check=True)
new=(src/'brand/welcome-desktop.png').read_bytes()
assert hashlib.sha256(new).hexdigest()=='48c30f3234e727db516502bd31dcf03e333111395f9767367091c5496ec67f9e'
old=(brand/'welcome.png').read_bytes()
rel='dsh-client-ui-conversation/lib/client.js'
module=base/'node_modules/@deepseek-ai'/rel
checks=json.loads((base/'changes.json').read_text())
s=module.read_bytes()
assert hashlib.sha256(s).hexdigest()==checks[rel]['sha256']
assert s.count(base64.b64encode(old))==1
s=s.replace(base64.b64encode(old),base64.b64encode(new))
module.write_bytes(s)
checks[rel]['sha256']=hashlib.sha256(s).hexdigest()
(base/'changes.json').write_text(json.dumps(checks,indent=2)+'\n')
for name in ('welcome.png','main-welcome.png','welcome-desktop.png'):(brand/name).write_bytes(new)
shutil.copyfile(src/'brand/SOURCE.md',brand/'SOURCE.md')
