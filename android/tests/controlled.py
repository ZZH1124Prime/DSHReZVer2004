"""Real bundled Host with synthetic data. A private test CA exists only in our temp dir."""
from pathlib import Path
import http.client,http.server,threading,os,sys,tempfile,subprocess,time,json,re,runpy,ssl
root=Path(__file__).resolve().parents[2]
rev=int(os.getenv('QA_BASE_REVISION') or (root/'debian/revision').read_text())
stamp=root/f'build/ubuntu-tree-{rev}'
if os.getenv('QA_RELEASE'):release=Path(os.environ['QA_RELEASE']).resolve()
elif stamp.is_file() and Path(stamp.read_text().strip()).is_dir():
    release=Path(stamp.read_text().strip())/'usr/lib/dshrezver2004/payload'
else:
    # Fresh disposable extraction if the build staging tree was reclaimed.
    import hashlib
    pkg=root/f'dist/ubuntu/dshrezver2004_0.3.0~rc.4+z1.5-{rev}_amd64.deb'
    with pkg.open('rb') as stream:
        h=hashlib.sha256()
        for chunk in iter(lambda:stream.read(1024*1024),b''):h.update(chunk)
    assert h.hexdigest()==Path(str(pkg)+'.sha256').read_text().split()[0]
    extracted=tempfile.TemporaryDirectory(prefix='rez-qa-',dir=root/'build')
    subprocess.run(['dpkg-deb','--extract',str(pkg),extracted.name],check=True)
    release=Path(extracted.name)/'usr/lib/dshrezver2004/payload'
assert (release/'VERSION').read_text().strip()==f'0.3.0-rc.4-z1.5.{rev}'
os.umask(0o077)
if os.getenv("QA_FLEET")=="suite":
    exec((root/'android/tests/fleet.py').read_text())
    sys.exit(0)
with tempfile.TemporaryDirectory(prefix='rez-android-') as tmp:
    td=Path(tmp)
    tls=http.server.ThreadingHTTPServer(('127.0.0.1',0),http.server.BaseHTTPRequestHandler)
    tls.daemon_threads=True
    domain='fixture.test.internal'
    host=domain+':'+str(tls.server_port)
    origin='https://'+host
    (td/'private-entry.json').write_text(json.dumps({'enabled':True,'private_https_root':origin,'approved_host':host}))
    plan=runpy.run_path(str(release/'runtime/loader.py'))['load'](release,td)
    if os.getenv('QA_PARTS') and os.getenv('QA_INDEX'):
        # Isolated in-memory fixture only. Never alter the operator's indexing policy.
        search=td/'index.patch.yml'
        search.write_text("- id: session-query-sqlite\n  config:\n    path: ':memory:'\n    openAt: first-search\n")
        plan['patches']=[*plan['patches'],str(search)]
    work=td/'workspace'
    work.mkdir()
    env=dict(HOME=tmp,DSHREZ_DESKTOP_SELECTION=str(td/'test-desktop/.local/state/dshrezver2004/desktop/selected-session.v1'),DSH_HOME=str(td/'home'),PATH=str(release/'bin')+':/usr/bin:/bin',LANG='zh_CN.UTF-8',
             DSH_PERMISSION_MODE='read-only',DSH_TELEMETRY_DISABLED='1',DSH_TELEMETRY_MODE='DISABLED',QA_LOG=str(td/'egress'),**plan['env'])
    if os.getenv('QA_MULTI'):
        env.update(QA_ADMISSION=str(release/'plugins/private-entry/admission.mjs'),
                   QA_QUEUE=str(td/'queue.json'),QA_TICKS=str(os.sysconf('SC_CLK_TCK')))
    if os.getenv('QA_STRESS'):env['QA_STRESS']='1'
    if os.getenv('QA_DETAIL'):
        env['QA_DETAIL']=str(td/'sample.json')
        env['QA_FENCE']=os.getenv('QA_FENCE','js')
    if os.getenv('QA_NEARBY'):env['DSHREZ_RELAY']='https://bridge.fixture.internal'
    argv=[str(release/'bin/node'),'--import',str(root/'android/tests/stream-model.mjs'),str(release/'node_modules/@deepseek-ai/dsh/lib/bin.js'),'web',
          *[x for p in plan['patches'] for x in ('--patch',p)],'--host','127.0.0.1','--port','0','--no-open',*plan['web']]
    if os.getenv('QA_P2P'):
        env['QA_MODULES']=str(release/'plugins/private-entry')
        relay=os.getenv('QA_RENDEZVOUS','')
        if relay:
            assert re.fullmatch('http://127[.]0[.]0[.]1:[0-9]{1,5}',relay)
            env['QA_RENDEZVOUS']=relay
        argv[1:1]=['--import',str(root/'android/tests/p2p-host.mjs')]
    started=time.monotonic()
    with (td/'startup').open('wb') as log:
        proc=subprocess.Popen(argv,cwd=work,env=env,stdin=subprocess.DEVNULL,stdout=log,stderr=log)
    try:
        for _ in range(150):
            time.sleep(.1)
            match=re.search(r'\?token=([a-zA-Z0-9_.~%-]+)',(td/'startup').read_text())
            if match:break
            assert proc.poll() is None
        else:raise TimeoutError()
        listing=[s for s in subprocess.check_output(['ss','-Hltpn'],text=True).splitlines() if 'pid='+str(proc.pid)+',' in s]
        assert len(listing)==2 and all('127.0.0.1:' in x for x in listing)
        for item in listing:
            port=int(item.split()[3].split(':')[-1])
            conn=http.client.HTTPConnection('127.0.0.1',port,timeout=3)
            conn.request('GET','/')
            resp=conn.getresponse(); resp.read();conn.close()
            if resp.status==401:break
        assert resp.status==401
        if os.getenv('QA_BOOT'):
            stats=Path('/proc',str(proc.pid),'stat').read_text().split(') ')[1].split()
            rss=int(Path('/proc',str(proc.pid),'statm').read_text().split()[1])*os.sysconf('SC_PAGE_SIZE')
            print('isolated Host',rev,'ready_ms',round((time.monotonic()-started)*1000),'cpu_ms',
                 round((int(stats[11])+int(stats[12]))*1000/os.sysconf('SC_CLK_TCK')),'rss_mib',round(rss/2**20,1))
            assert not (td/'egress').exists()
            sys.exit(0)
        conn=http.client.HTTPConnection('127.0.0.1',port,timeout=4)
        conn.request('GET','/?token='+match[1])
        resp=conn.getresponse(); resp.read(); conn.close()
        assert resp.status==303
        cli=runpy.run_path(str(release/'client/dshrezver2004'))
        Refused=cli['Refused']
        owner=cli['Client'](port,resp.getheader('Set-Cookie').split(';')[0],td/'ledger')
        sid=owner.submit('new',None,'合成测试 Z1','android-fixture-chat',cwd=work)['session']
        for _ in range(90):
            time.sleep(.12)
            if owner.inspect(sid)['finish']=='completed':break
        else:raise TimeoutError()
        def events(*,all_pages=False):
            # Time and runtime context also consume the upstream message budget.
            # Keep a single immutable cut when counting across a long session.
            query={'address':{'kind':'session','sessionId':sid},'maxMessages':20}
            pages=[]
            while True:
                page=owner.rpc('page',query)
                rows=[r['event'] for r in page['records'] if r['type']=='event']
                if pages:
                    assert page['cursor']==query['throughSeq']
                    assert rows and rows[-1]['seq']+1==query['beforeSeq']
                pages.append(rows)
                if not all_pages or not page['hasMore']:break
                assert rows and 0<rows[0]['seq']<query.get('beforeSeq',page['cursor']+1)
                query.update(throughSeq=page['cursor'],beforeSeq=rows[0]['seq'])
            return [event for batch in reversed(pages) for event in batch]
        if os.getenv('QA_CONSOLE'):exec((root/'android/tests/console.py').read_text())
        elif os.getenv('QA_P2P'):exec((root/'android/tests/p2p.py').read_text())
        elif os.getenv('QA_MULTI'):
            import secrets
            secret=secrets.token_urlsafe()
            assert owner.rpc('rez/mode',dict(action='set-password',password=secret))['done']
            before=events()
            subprocess.run([release/'bin/node',root/'tests/peers.mjs',release/'plugins/private-entry/nearby.mjs',origin,str(port),str(proc.pid)],
                cwd=tmp,env=dict(env,QA_CYCLES=os.getenv('QA_CYCLES',''),QA_PACE=os.getenv('QA_PACE','')),input=secret,text=True,check=True,timeout=7850 if os.getenv("QA_PACE") else 3600)
            assert [e for e in events() if e['type']=='user/message']==[e for e in before if e['type']=='user/message']
        else:exec((root/('android/tests/fleet.py' if os.getenv('QA_FLEET')=='peer' else 'tests/long.py' if os.getenv('QA_STRESS') else 'android/tests/nearby.py' if os.getenv('QA_NEARBY') else 'android/tests/fixture.py')).read_text())
        assert not (td/'egress').exists()
    finally:
        tls.server_close()
        proc.terminate()
        try:proc.wait(timeout=10)
        except subprocess.TimeoutExpired:proc.kill();proc.wait()
