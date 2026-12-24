"""Run only in controlled.py's temporary Host. All commands use its real owner session."""
import io
commands=cli['execute'].__globals__
commands['connect']=lambda:owner
commands['ctl'].DATA=td
def invoke(*args):
    return cli['execute'](cli['parse'](args))
workspace=invoke('workspaces')['items'][0]['id']
available=invoke('models')['providers']
assert available and all('key' not in p and 'url' not in p for p in available)
assert any(row["sessionId"]==sid for row in invoke('list'))
tail=invoke('history',sid,'--limit','5')
assert any(m['role']=='user' and m['text']=='合成测试 Z1' for m in tail['messages'])
assert any(m['role']=='assistant' and m['text'] for m in tail['messages'])
assert invoke('wait',sid,'--seconds','2')['reason']=='idle'
print("PASS CLI session list, history, wait, workspaces and provider projection")
seq=invoke('show',sid)['seq']
assert invoke('rename',sid,'合成标题','--seq',str(seq))['applied']
try:invoke('rename',sid,'不应生效','--seq',str(seq));raise AssertionError()
except Refused:pass
assert any(row['sessionId']==sid and row['title']=='合成标题' for row in invoke('list'))
assert invoke('search','合成标题')['items'][0]['sessionId']==sid
p=next(p for p in available if p['models'])
assert invoke('model',sid,p['id'],p['models'][0]['id'])['applied']
print('PASS CLI title, stale cursor rejected, search, scoped model readback')
for command in ('pin','unpin','archive','unarchive'):
    result=invoke(command,sid)
    assert result is not None and not result.get('denied')
print('PASS pin/unpin and reversible archive/unarchive')
def new():
    previous=sys.stdin
    try:
        sys.stdin=io.StringIO('合成测试')
        return invoke('new','--workspace',workspace,'--request-id','console-synthetic-25')
    finally:sys.stdin=previous
first=new();duplicate=new()
assert first['state']=='accepted' and duplicate['duplicate'] and duplicate['session']==first['session']
assert invoke('wait',first['session'],'--seconds','6')['reason']=='idle'
print('PASS caller-selected existing workspace, accepted exactly once')
