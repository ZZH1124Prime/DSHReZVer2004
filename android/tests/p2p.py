import secrets
password=secrets.token_urlsafe()
(work/'port').write_text(str(port))
assert owner.rpc('rez/mode',dict(action='set-password',password=password))['done']
for _ in range(80):
    if (work/'ready').exists():break
    time.sleep(.1)
assert (work/'ready').exists(),proc.poll()
meta=json.loads((work/'ready').read_text())
before=len([e for e in events() if e['type']=='user/message'])
lib=root/'build/p2p/iroh-ffi/target/ci'
assert (lib/'libiroh_ffi.so').is_file()
runner=subprocess.Popen(['java','-Djna.library.path='+str(lib),'-cp',sys.argv[1],
    'io.github.dshrezver2004.phone.P2pCheck',str(meta['port']),meta['pin'],meta['actual'],env.get('QA_RENDEZVOUS','')],
    cwd=tmp,text=True,stdin=subprocess.PIPE,stdout=subprocess.PIPE)
try:
    runner.stdin.write(password+'\n');runner.stdin.flush()
    for line in runner.stdout:
        if line.strip()=='ROTATE':
            assert owner.rpc('rez/mode',dict(action='set-password',password=secrets.token_urlsafe()))['done']
            runner.stdin.write('OK\n');runner.stdin.flush()
        else:print(line.strip())
    assert runner.wait(timeout=10)==0
    assert len([e for e in events() if e['type']=='user/message'])==before+1
    paths=[json.loads(line) for line in (work/'paths').read_text().splitlines()]
    assert len({r['id'] for r in paths})>=3
    for i in sorted({r['id'] for r in paths}):
        rows=[r for r in paths if r['id']==i]
        states=[]
        for r in rows:
            if not states or states[-1][0]!=r['path']:states.append((r['path'],r['ms']))
        last=rows[-1]
        assert last['rx'] and last['tx']
        print('QUIC',i,'sampled path/ms',states,'inner TLS rx/tx',last['rx'],last['tx'],
              'QUIC direct/relay inc. overhead',last['direct'],last['relay'])
    if env.get('QA_RENDEZVOUS'):
        print('PASS zero initial IP candidates, local rendezvous')
    else:
        assert all(r['path']=='direct' and not r['relay'] for r in paths)
        print('PASS direct-only, no relay')
finally:
    if runner.poll() is None:runner.kill();runner.wait()
