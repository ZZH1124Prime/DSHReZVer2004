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
def submit(text,*args):
    previous=sys.stdin
    try:
        sys.stdin=io.StringIO(text)
        return invoke(*args)
    finally:sys.stdin=previous
def new():return submit('合成测试','new','--workspace',workspace,'--request-id','console-synthetic-25')
first=new();duplicate=new()
assert first['state']=='accepted' and duplicate['duplicate'] and duplicate['session']==first['session']
assert invoke('wait',first['session'],'--seconds','6')['reason']=='idle'
print('PASS caller-selected existing workspace, accepted exactly once')

# The only tool proposed by this local model fixture is printf of a constant.
# Explicit approvals below are limited to this exact temporary test session.
target=first['session']
def observe(predicate):
    for _ in range(100):
        view=invoke('show',target)
        if predicate(view):return view
        time.sleep(.08)
    raise AssertionError('Unexpected synthetic task state')
idle=lambda v:not v['busy']
assert observe(idle)['finish']=='completed'
submit('Android stop','send',target,'--request-id','console-stop-25')
observe(lambda v:v['busy'])
try:submit('another','send',target,'--request-id','console-race-25');raise AssertionError()
except Refused:pass
assert invoke('cancel',target)['pending_queue_retained']
assert observe(idle)['finish']!='completed'
print('PASS Send to an existing conversation, concurrent write refused, cancel and durable state')
for allow in (True,False):
    decision='allow' if allow else 'deny'
    submit('Android permission '+decision,'resume',target,'--checked','--request-id','console-'+decision+'-25')
    observe(lambda v:'approval' in v['pending'])
    row,=invoke('approvals',target)['pending']
    assert row['toolName']=='bash' and row['event']
    if allow:
        assert invoke('approve',target,row['event'],'--once')['submitted']
        previous_event=row['event']
    else:
        assert row['event']!=previous_event
        assert invoke('deny',target,row['event'])['submitted']
    view=observe(idle)
    assert [e['outcome'] for e in view['approval_decisions']]==(['allowed-once'] if allow else ['allowed-once','rejected'])
print('PASS explicit continuation, pending approval inspection, allow once and separate denial')
messages=[]
args=[]
for _ in range(20):
    page=invoke('history',target,'--limit','2',*args)
    messages=page['messages']+messages
    if page['before'] is None:break
    args=['--through',str(page['through']),'--before',str(page['before'])]
assert [m['text'] for m in messages if m['role']=='user']==['合成测试','Android stop','Android permission allow','Android permission deny']
print('PASS paged history preserves exactly four intended prompts')
