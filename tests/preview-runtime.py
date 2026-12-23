"""Verify a temporary preview runtime and CLI without installing or displaying it."""
from pathlib import Path
import http.client,os,re,runpy,socket,subprocess,sys,tempfile,time
base=Path(sys.argv[1]).resolve()
port=32284
assert base.parent.parent.name.startswith('brand-preview-')
assert 'runtime/preview-model.mjs' in (base/'runtime/host').read_text()
assert not (base/'client/dshrezver2004').exists()
with socket.socket() as sock:sock.bind(('127.0.0.1',port))
with tempfile.TemporaryDirectory() as td:
    home=Path(td)
    os.environ.clear()
    os.environ.update(HOME=td,XDG_RUNTIME_DIR=td,PATH='/usr/bin:/bin',LANG='zh_CN.UTF-8')
    runtime=home/'dshrezver2004brand'
    log=runtime/'host.log'
    proc=subprocess.Popen([str(base/'runtime/host')],cwd=td,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
    try:
        for _ in range(180):
            if proc.poll()!=None:raise RuntimeError('Temporary trial host stopped before readiness')
            time.sleep(.08)
            if not log.is_file():continue
            auth=re.search(rb'\?token=([a-zA-Z0-9_~.%-]+)',log.read_bytes())
            if auth:break
        else:raise TimeoutError('No preview readiness')
        binding=subprocess.check_output(['ss','-Hltpn','sport = :'+str(port)],text=True)
        assert 'pid='+str(proc.pid)+',' in binding and binding.split()[3]=='127.0.0.1:'+str(port)
        conn=http.client.HTTPConnection('127.0.0.1',port,timeout=5)
        conn.request('GET','/?token='+auth[1].decode('ascii'))
        response=conn.getresponse(); response.read()
        assert response.status==303
        cookie=response.getheader('Set-Cookie').split(';')[0];conn.close()
        cli=runpy.run_path(str(base/'client/dshrezver2004brand'))['Client'](port,cookie,home/'ledger')
        assert not cli.sessions()
        cwd=home/'.local/share/dshrezver2004brand/workspace'
        receipt=cli.submit('new',None,'品牌预览验证','preview-synthetic-only',cwd=cwd)
        for _ in range(80):
            time.sleep(.15)
            state=cli.inspect(receipt['session'])
            if state['finish']=='completed':break
        else:raise TimeoutError('Temporary preview did not finish')
        assert '本地预览' in state['last_reply']
        assert cli.submit('new',None,'品牌预览验证','preview-synthetic-only',cwd=cwd)['duplicate']
        assert not (runtime/'blocked').exists()
        print('隔离 Host 和 CLI 已完成本机模拟对话，重复请求未重发。')
    finally:
        proc.terminate()
        try: proc.wait(timeout=12)
        except subprocess.TimeoutExpired: proc.kill();proc.wait()
