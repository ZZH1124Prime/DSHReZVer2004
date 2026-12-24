"""Public build identity only. Compare what the Android package manager sees."""
import hashlib, json, os, re, subprocess, sys, zipfile
from pathlib import Path
project=Path(__file__).resolve().parents[1]
sdk=Path(os.environ.get('ANDROID_HOME',Path.home()/'.local/opt/android-sdk-dshrez'))
jdk=Path(os.environ.get('JAVA_HOME',Path.home()/'.local/opt/zulu17.70.201-ca-jdk17.0.21.1-linux_x64'))
os.environ['JAVA_HOME']=str(jdk)
os.environ['PATH']=str(jdk/'bin')+':'+str(sdk/'build-tools/35.0.0')+':'+os.environ['PATH']
def check(condition,msg):
    if not condition: raise SystemExit(msg)
def output(*argv):
    return subprocess.check_output(argv,text=True,stderr=subprocess.STDOUT)
def snapshot(apk):
    report=output('apksigner','verify','--verbose','--print-certs',apk)
    check('Number of signers: 1' in report,'Requires a single verified signer')
    for method in (2,3):
        check(re.search(r'Verified using v'+str(method)+r' scheme .+: true',report),'Signature scheme missing')
    cert=re.search(r'Signer #1 certificate SHA-256 digest: ([0-9a-f]{64})',report)[1]
    check(cert==(project/'android/release-cert.sha256').read_text().strip(),'Certificate does not match release pin')
    output('zipalign','-c','-p','4',apk)
    info=output('aapt','dump','badging',apk)
    pkg,code,name=re.search(r"package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'",info).groups()
    check(pkg=='io.github.dshrezver2004.phone','Unexpected package')
    check("sdkVersion:'26'" in info and "targetSdkVersion:'35'" in info,'Unexpected SDK requirements')
    check("launchable-activity: name='"+pkg+".Phone'" in info,'No main activity')
    expected=['android.permission.INTERNET']
    if int(code)>=8:expected+=['android.permission.BLUETOOTH','android.permission.BLUETOOTH_CONNECT']
    if int(code)>=16:expected+=['android.permission.BLUETOOTH_ADMIN','android.permission.ACCESS_COARSE_LOCATION','android.permission.ACCESS_FINE_LOCATION','android.permission.BLUETOOTH_SCAN']
    if int(code)>=17:expected+=['android.permission.POST_NOTIFICATIONS']
    if int(code)>=21:expected+=['android.permission.FOREGROUND_SERVICE','android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE','android.permission.FOREGROUND_SERVICE_DATA_SYNC','android.permission.CHANGE_WIFI_MULTICAST_STATE']
    if int(code)>=22:expected+=['android.permission.ACCESS_NETWORK_STATE']
    check(re.findall(r"uses-permission: name='([^']+)'",info)==expected,'Unexpected permissions')
    xml=output('aapt','dump','xmltree',apk,'AndroidManifest.xml')
    check('sharedUserId' not in xml,'Unexpected Android identity')
    for field in ('allowBackup','usesCleartextTraffic','debuggable'):
        check(re.search(r'android:'+field+r'\([^)]*\)=\(type 0x12\)0x0\b',xml),'Unsafe '+field)
    with zipfile.ZipFile(apk) as z:
        check(not any(re.search(r'(^|/)(private|tests|fixture|androidTest)/|\.(pem|p12|pass|key|jks|keystore)$',f,re.I) for f in z.namelist()),'Private material path')
        if int(code)>=22:
            for abi in ('arm64-v8a','armeabi-v7a','x86_64','x86'):
                for lib in ('iroh_ffi','jnidispatch'):
                    check(z.getinfo(f'lib/{abi}/lib{lib}.so').file_size>4096,'Missing native library')
        dex=b''.join(z.read(f) for f in z.namelist() if re.fullmatch(r'classes\d*\.dex',f))
        check(all(x in dex for x in (b'AndroidKeyStore',b'connection.v1',b'dshrez.connection.v1')),'Missing existing paired state identifiers')
        check(not any(x in dex for x in (b'fixture.test.internal',b'qa-fake-only',b'setHostnameVerifier',b'setSSLSocketFactory',b'DEEPSEEK_API_KEY',b'/Smoke;',b'android/webkit/WebView')),'Test or non-native APIs')
        identity=hashlib.sha256(dex).hexdigest()
        launcher,=[f for f in z.namelist() if f.startswith('res/drawable') and f.endswith('/stone.png')]
        icon=hashlib.sha256(z.read(launcher)).hexdigest()
        if int(code)>=19:
            check('android:roundIcon(' in xml and 'res/mipmap-anydpi-v26/ic_launcher.xml' in z.namelist(),'Missing adaptive mask')
            check(all('res/mipmap-'+density+'-v4/ic_launcher.png' in z.namelist() for density in ('mdpi','hdpi','xhdpi','xxhdpi','xxxhdpi')),'Missing density')
            check(all(x in dex for x in (b'providers-v1',b'thinking_delta',b'reasoning_content',b'dshrez.blue.v1')),'Missing backend integration')
        if int(code)>=4:
            check(all(x in dex for x in [b'session/follow',b'WebSocketClient',b'setEndpointIdentificationAlgorithm',b'JLatexMathPlugin',b'TablePlugin',b'reasoning-delta',b'text-delta']), 'Missing streaming or native presentation component')
            check(any(name.endswith('/DefaultTeXFont.xml') for name in z.namelist()),'Missing math assets')
    result=dict(package=pkg,versionCode=int(code),versionName=name,certificateSha256=cert,
        apkSha256=hashlib.sha256(apk.read_bytes()).hexdigest(),dexSha256=identity,launcherSha256=icon)
    print(json.dumps(result,indent=2))
    return result
if __name__=='__main__':
    files=list(map(Path,sys.argv[1:]))
    check(len(files) in (1,2),'Check one release or one ordered pair')
    first=snapshot(files[0])
    if len(files)==2:
        second=snapshot(files[1])
        check(first['versionCode']<second['versionCode'],'Version code must increase')
        check(first['certificateSha256']==second['certificateSha256'] and first['package']==second['package'],'Signing identity changed')
        check(first['launcherSha256']==second['launcherSha256'],'The launcher asset changed')
        print('PASS same package and certificate, increasing versionCode, aligned v2/v3 signatures, API 26–35 manifest checks')
