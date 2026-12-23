"""Optional five-Host fixture run through controlled.py. Private IPC only.
One shared runtime, distinct workspaces, principals, TLS certificates and loopback ports."""
import secrets,contextlib
if os.environ['QA_FLEET']=='peer':
    script="""
    import {pathToFileURL} from 'node:url'
    const {certificate,listener}=await import(pathToFileURL(process.argv[1]))
    const pair=certificate('cert')
    const srv=listener(pair,{origin:process.argv[2],port:Number(process.argv[3])},s=>s.remoteAddress==='127.0.0.1')
    await new Promise(done=>srv.listen(0,'127.0.0.1',done))
    console.log(srv.address().port,pair.pin)
    process.stdin.once('data',async()=>{
      const next=listener(certificate('new-cert'),{origin:process.argv[2],port:Number(process.argv[3])},s=>s.remoteAddress==='127.0.0.1')
      await new Promise(done=>next.listen(0,'127.0.0.1',done))
      console.log(next.address().port)
    })
    process.stdin.on('end',()=>process.exit())
    """
    password=secrets.token_urlsafe()
    assert owner.rpc('rez/mode',dict(action='set-password',password=password))['done']
    owner.rpc('rename',dict(sessionId=sid,title='Host '+sys.argv[1]))
    with subprocess.Popen([release/'bin/node','--input-type=module','-e',script,release/'plugins/private-entry/nearby.mjs',origin,str(port)],
            env=env,cwd=tmp,stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True) as edge:
        bound,pin=edge.stdout.readline().split()
        assert edge.poll() is None
        print(bound,pin,password,sid,flush=True)
        for cmd in sys.stdin:
            if cmd.strip()=='rotate':
                password=secrets.token_urlsafe()
                assert owner.rpc('rez/mode',dict(action='set-password',password=password))['done']
                print(password,flush=True)
            elif cmd.strip()=='cert':
                edge.stdin.write('cert\n');edge.stdin.flush()
                print(int(edge.stdout.readline()),flush=True)
            elif cmd.strip()=='verify':
                sent=[e['data']['source']['rpcId'] for e in events() if e['type']=='user/message' and e['data'].get('source',{}).get('kind')=='user']
                assert len(sent)==len(set(sent))==2
                print('OK',flush=True)
            else:raise AssertionError('Unexpected operation')
else:
    peers=[]
    with contextlib.ExitStack() as children:
        for i in range(5):
            peer=children.enter_context(subprocess.Popen([sys.executable,'-I','-u',str(root/'android/tests/controlled.py'),str(i)],
                env=dict(os.environ,QA_RELEASE=str(release),QA_FLEET='peer'),stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True))
            handshake=peer.stdout.readline()
            assert len(handshake.split())==4
            peers.append((peer,handshake))
        assert all(p.poll() is None for p,_ in peers)
        print('PASS 5 independent Host profiles and pinned loopback TLS listeners')
        with subprocess.Popen(['java','-Xmx96m','-cp',sys.argv[1],'io.github.dshrezver2004.phone.FleetCheck'],
                text=True,stdin=subprocess.PIPE,stdout=subprocess.PIPE) as app:
            for _,hello in peers:app.stdin.write(hello)
            app.stdin.flush()
            for line in app.stdout:
                if line.startswith(('ROTATE ','CERT ')):
                    peer=peers[int(line.split()[1])][0]
                    peer.stdin.write(line.split()[0].lower()+'\n');peer.stdin.flush()
                    app.stdin.write(peer.stdout.readline());app.stdin.flush()
                else:print(line.strip())
            assert app.wait(timeout=5)==0
        for peer,_ in peers:
            peer.stdin.write('verify\n');peer.stdin.flush()
            assert peer.stdout.readline().strip()=='OK'
        print('PASS one seed and exactly one real mobile prompt per Host')
    assert all(p.returncode==0 for p,_ in peers)
