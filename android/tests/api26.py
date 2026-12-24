"""Report calls newer than the minimum Android level. Review guards with the source."""
from pathlib import Path
import sys,re,subprocess,xml.etree.ElementTree as ET,os
classes=Path(sys.argv[1])/'classes/io/github/dshrezver2004/phone'
jdk=Path(os.environ.get('JAVA_HOME',str(Path.home()/'.local/opt/zulu17.70.201-ca-jdk17.0.21.1-linux_x64')))
sdk=Path(os.environ.get('ANDROID_HOME',str(Path.home()/'.local/opt/android-sdk-dshrez')))
api={x.get('name'):x for x in ET.parse(sdk/'platforms/android-35/data/api-versions.xml').getroot() if x.tag=='class'}
# Accept a final signed APK as well as an intermediate javac output directory.
# Stream the platform references, so this also covers bundled renderers after D8.
apk=Path(sys.argv[1]).suffix=='.apk'
if apk:
    tool=sdk/'build-tools/35.0.0/dexdump'
    ref=re.compile(r' L((?:android|java|javax|org/json|org/xmlpull|org/w3c|dalvik)/[^;]+);\.(\S+) // (?:field|method)@')
    methods=set()
    # kotlinx.coroutines 1.9.0 bundles a JVM-only cache. Keep the API-34
    # exemption local to that constructor and check the final DEX branch.
    owner=''
    cache_init=[]
    cache_callers=[]
    with subprocess.Popen([str(tool),'-d',sys.argv[1]],stdout=subprocess.PIPE,text=True,errors='replace') as dump:
        for line in dump.stdout:
            if 'Class descriptor  :' in line:owner=line.split("'")[1]
            if 'Ljava/lang/ClassValue;.<init>' in line:cache_callers.append(owner)
            if owner=='Lkotlinx/coroutines/internal/ExceptionsConstructorKt;' and '|' in line:cache_init.append(line.split('|',1)[1].strip())
            match=ref.search(line)
            if match:methods.add('.'.join(match.groups()))
        assert dump.wait()==0
    if cache_callers:
        assert cache_callers==['Lkotlinx/coroutines/internal/ClassValueCtorCache$cache$1;']
        index=next(i for i,s in enumerate(cache_init) if 'getANDROID_DETECTED:()Z' in s)
        code=cache_init[index:index+9]
        assert 'move-result' in code[1] and 'if-eqz' in code[2]
        target=code[2].split(', ')[1].split()[0]
        assert 'WeakMapCtorCache;.INSTANCE' in code[3] and ': goto ' in code[5]
        assert code[6].startswith(target+':') and 'ClassValueCtorCache;.INSTANCE' in code[6]
        assert 'WeakMapCtorCache;.INSTANCE' in cache_init[index+9]
        print('DEX verified Android selects WeakMapCtorCache, ClassValue confined to the non-Android cache')
else:
    javap=subprocess.check_output([str(jdk/'bin/javap'),'-verbose',*map(str,classes.glob('*.class'))],text=True)
    methods=set(re.findall(r'(?:Methodref|Fieldref)\s+#[^/]+// ((?:android|java|javax)/[^\s]+)',javap))
def since(cls,member):
    if cls not in api:return 0
    c=api[cls]
    x=next((i for i in c if i.get('name')==member),None)
    if x is not None:return max(int(c.get('since',1)),int(x.get('since',1)))
    inherited=[since(i.get('name'),member) for i in c if i.tag in ('extends','implements')]
    first=min(filter(bool,inherited),default=0)
    return max(int(c.get('since',1)),first) if first else 0
unresolved=set()
higher=set()
for item in sorted(methods):
    cls,mem=item.split('.',1)
    key,signature=mem.split(':',1)
    level=since(cls,key.strip('"')+(signature if '(' in signature else ''))
    if apk and (level,cls,key)==(34,'java/lang/ClassValue','<init>') and cache_callers:continue
    if level>26:higher.add((level,cls,key))
    if not level:unresolved.add((cls,key,signature))
print('Checked',len(methods),'platform references in', 'APK' if apk else 'javac output')
for item in sorted(unresolved):print('Manual review',*item)
for item in sorted(higher):print(*item)
assert methods and all(name in ('setImportantForContentCapture','getInsets','getLeft','getTop','getRight','getBottom','systemBars','ime','displayCutout','setExtras','left','top','right','bottom') or (level,cls,name) in {(29,'android/app/Service','startForeground'),(30,'android/bluetooth/BluetoothDevice','getAlias'),(28,'android/location/LocationManager','isLocationEnabled')} or (apk and (level,cls,name)==(28,'android/widget/TextView','getTextMetricsParams')) for level,cls,name in higher)

src=Path("android/src/io/github/dshrezver2004/phone/Phone.java").read_text()
assert 'if(Build.VERSION.SDK_INT>=30)field.setImportantForContentCapture' in Path('android/src/io/github/dshrezver2004/phone/Stone.java').read_text()
assert 'if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener' in src
assert 'if(Build.VERSION.SDK_INT>=33)' in src
folder=Path('android/src/io/github/dshrezver2004/phone')
for method,guard in [('.getAlias(', 'SDK_INT>=30?'),('.isLocationEnabled(', 'SDK_INT>=28&&')]:
    calls=[line for f in folder.glob('*.java') for line in f.read_text().splitlines() if method in line]
    assert calls and all(guard in line.split(method)[0] for line in calls),method
print('App source guards present. Review library guards in DEX. Static check only.')
