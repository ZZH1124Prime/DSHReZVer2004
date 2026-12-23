"""Test the packaged CLI and launcher using only an isolated profile and fake RPC."""
from pathlib import Path
import errno,json,os,runpy,signal,sqlite3,sys,tempfile
from unittest.mock import patch,MagicMock

root=Path(sys.argv[1] if len(sys.argv)>1 else 'src').resolve()
sys.dont_write_bytecode=True
with tempfile.TemporaryDirectory(prefix='rez-io-') as td:
    os.environ['HOME']=os.environ['XDG_RUNTIME_DIR']=td
    cli=runpy.run_path(str(root/'client/dshrezver2004'))
    ctl=cli['ctl']
    launcher=runpy.run_path(str(root/'client/open'))
    state=Path(td)
    log=state/'test.log'
    log.write_text('?token=synthetic')
    auth=launcher['local_login']
    auth.__globals__['call']=lambda *a:'777'
    fake=MagicMock()
    reply=fake.getresponse.return_value
    reply.getheader.return_value='test; HttpOnly'
    reply.status=302
    old=state/'owner-cookie.json'
    ctl.atomic(old,{'generation':'before'})
    before=set(state.iterdir())
    with patch('http.client.HTTPConnection',return_value=fake):
        for name in ('replace','fsync'):
            with patch('os.'+name,side_effect=OSError(errno.ENOSPC,'synthetic')):
                try:auth(log,'777')
                except OSError as exc:assert exc.errno==errno.ENOSPC
                else:raise AssertionError('cache saved unexpectedly')
                assert json.loads(old.read_text())=={'generation':'before'}
                assert set(state.iterdir())==before
        assert auth(log,'777')==auth(log,'777')=='test; HttpOnly'
        assert fake.request.call_count==3 and fake.close.call_count==3
        assert old.stat().st_mode&0o777==0o600
    print('PASS launcher cache, fsync/rename ENOSPC, previous file intact, no orphan, login recovery',flush=True)
    client=cli['Client'](0,'',state)
    client.inspect=lambda sid:dict(seq=1,busy=False,cold=False,finish='completed',child=False,outcome_unknown=False)
    client.rpc=MagicMock(side_effect=AssertionError('unexpected submit'))
    connect=sqlite3.connect
    def limit(path):
        db=connect(path)
        db.execute('PRAGMA max_page_count=1')
        return db
    with patch('sqlite3.connect',side_effect=limit):
        try:client.submit('send','test','one','before-send')
        except sqlite3.OperationalError as exc:assert 'full' in str(exc)
        else:raise AssertionError('reservation should have failed')
    client.rpc.assert_not_called()
    args=('send','test','two','after-send')
    pid=os.fork()
    if pid==0:
        def sent(name,data):
            assert name=='prompt'
            (state/'once').touch(exist_ok=False)
            os.kill(os.getpid(),signal.SIGKILL)
        client.rpc=sent
        client.submit(*args)
        os._exit(1)
    assert os.waitpid(pid,0)[1]==signal.SIGKILL and (state/'once').exists()
    prior=client.submit(*args)
    assert prior['duplicate'] and prior['state']=='unconfirmed'
    try:client.submit('send','test','three','new-id-001')
    except ctl.Refused:pass
    else:raise AssertionError('ambiguous receipt was ignored')
    client.rpc.assert_not_called()
    print('PASS real SQLite FULL before submit, process death after dispatch, same request no replay, new request blocked')

    # A user service that has exhausted its restart budget. Never touch the
    # user's real manager, credentials, listener or GUI.
    if (root/'VERSION').is_file():
        failed='MainPID=0\nActiveState=failed\nSubState=failed\nResult=start-limit-hit'
        calls=[]
        def manager(cmd,*args,**kwargs):
            assert cmd=='systemctl' and args[0]=='--user' and args[2]==ctl.UNIT
            if args[1]=='show':return failed
            calls.append(args[1])
        ctl.STATE=state
        ctl.BASE.mkdir(parents=True,exist_ok=True)
        (ctl.BASE/'current').symlink_to(root)
        def refused(*args):
            try:cli['execute'](cli['parse'](list(args)))
            except ctl.Refused:return
            raise AssertionError(args)
        with patch.object(ctl,'run',side_effect=manager),patch('http.client.HTTPConnection',side_effect=AssertionError('unexpected connection')):
            result=ctl.status()
            assert result['host']=='failed' and 'service recover' in result['action'] and not result['listener_verified']
            assert ctl.doctor(cli['connect'])['model_credential']=='unknown'
            assert ctl.receipts()==[dict(request='after-send',session='test',state='unconfirmed')]
            refused('show','test')
            refused('service','start')
            assert calls==[]
            refused('service','recover')
            assert calls==['reset-failed','start'] and not ctl.status()['listener_verified']
            failed=failed.replace('MainPID=0','MainPID=1')
            refused('service','recover')
            assert len(calls)==2
        print('PASS simulated service start limit, offline CLI receipt/doctor, no network or automatic recovery, explicit failed restart not counted as ready')
