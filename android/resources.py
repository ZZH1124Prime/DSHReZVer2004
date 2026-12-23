"""Derive native resources from the desktop stone palette. Never alter desktop files."""
import json,pathlib,re,sys,xml.etree.ElementTree as ET
stage=pathlib.Path(sys.argv[1])
pal=json.loads(pathlib.Path('src/themes/stone/manifest.json').read_text())['palette']
assert all(re.fullmatch('[a-z]+',k) and re.fullmatch('#[0-9a-f]{6}',v) for k,v in pal.items())
fields={'ink':'INK','muted':'DIM','accent':'RED','moss':'MOSS','stone':'STONE','paper':'PAPER','edge':'EDGE','highlight':'WHITE',
        'focus':'FOCUS','selected':'PRESSED','shadow':'SHADOW','chalk':'CHALK'}
(stage/'Palette.java').write_text('package io.github.dshrezver2004.phone;\nfinal class Palette {\n'+
    ''.join('  static final int '+name+'=0xff'+pal[key][1:]+';\n' for key,name in fields.items())+'}\n')
(stage/'res/values/colors.xml').write_text('<resources>'+''.join('<color name="stone_'+k+'">'+v+'</color>' for k,v in pal.items())+'</resources>')
tree=ET.parse('android/AndroidManifest.xml')
ns='http://schemas.android.com/apk/res/android'
ET.register_namespace('android',ns)
manifest=tree.getroot()
assert manifest.get('package')=='io.github.dshrezver2004.phone'
code=int(manifest.get('{'+ns+'}versionCode'))
version=manifest.get('{'+ns+'}versionName')
assert 1<code<2100000000 and re.fullmatch('[0-9]+[.][0-9]+[.][0-9]+',version)
if sys.argv[2]=='--upgrade-check':
    code+=1
    major,minor,patch=map(int,version.split('.'))
    version=f'{major}.{minor}.{patch+1}-upgrade-check'
    manifest.set('{'+ns+'}versionCode',str(code))
    manifest.set('{'+ns+'}versionName',version)
tree.write(stage/'AndroidManifest.xml',encoding='utf-8',xml_declaration=True)
print(code,version)
# Same carved send glyph as the desktop theme, rasterized by Android's vector renderer.
drawable=stage/'res/drawable'
drawable.mkdir(exist_ok=True)
arrow=re.search(r"^shape='([MLHVZ0-9. ]+)'",pathlib.Path('scripts/theme.py').read_text(),re.M)[1]
vector=['<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="19dp" android:height="19dp" android:viewportWidth="16" android:viewportHeight="16">']
for offset,color in [(.70,'#fff9f0'),(-.52,'#671c17'),(0,'#ab3020')]:
    vector.append('<group android:translateY="'+str(offset)+'"><path android:fillColor="'+color+'" android:pathData="'+arrow+'"/></group>')
(drawable/'send_arrow.xml').write_text(''.join(vector)+'</vector>')
