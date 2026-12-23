"""Adapt the two rc.4 history renderers, leaving search and session actions intact."""
import hashlib,json,sys
from pathlib import Path
base=Path(sys.argv[1]).resolve()
assert base.name=='payload' and base.parents[3].name.startswith('ubuntu-root.')
rel='dsh-client-ui-workspace/lib/client.js'
f=base/'node_modules/@deepseek-ai'/rel
manifest=base/'changes.json'
changes=json.loads(manifest.read_text())
digest=hashlib.sha256(f.read_bytes()).hexdigest()
assert rel not in changes and digest=='72586b2d0f3f15abe8565846eea854ba69efc78662b6bbc2f05e1b385b3340ce'
s=f.read_text()
def replace(a,b):
    global s
    assert s.count(a)==1,a
    s=s.replace(a,b)
replace('function SessionTree(',Path('src/client/history.js').read_text()+'\nfunction SessionTree(')
replace('const rowKeys=groups.length','const rez=useRezDays();const rowKeys=groups.length')
replace('const collapsed=watermarkRows(group.sessions,baselines.get(group.key)??SESSION_WATERMARK_BASE);const visible=watermarkRows(group.sessions,watermark);',
        'const collapsed={hiddenCount:0};const visible={hiddenCount:0,rows:rezDays(group.sessions,group.key,rez.choices,revealSessionId)};')
replace('for(const node of sessions)rowKeys.push(`session:${node.id}`)','for(const node of sessions)rowKeys.push(node.rezDay?node.key:`session:${node.id}`)')
replace('sessions.map(node=>{const sameGroupDrag','sessions.map(node=>{if(node.rezDay)return rez.header(node);const sameGroupDrag')
replace('const rows=(0,react.useMemo)(()=>deriveFlat','const rez=useRezDays();const rows=(0,react.useMemo)(()=>deriveFlat')
replace('rowKeys:rows.length===0?[`empty`]:rows.map(row=>`session:${row.id}`)','rowKeys:rows.length===0?[`empty`]:rezFlat.map(row=>row.rezDay?row.key:`session:${row.id}`)')
replace('rows.map(node=>{const active=drag','rezFlat.map(node=>{if(node.rezDay)return rez.header(node);const active=drag')
i=s.index('const now=Date.now();return',s.index('function FlatList('))
s=s[:i]+'const rezFlat=rezDays(rows,"flat",rez.choices,revealSessionId);'+s[i:]
f.write_text(s)
changes[rel]=dict(upstream_sha256=digest,sha256=hashlib.sha256(f.read_bytes()).hexdigest())
manifest.write_text(json.dumps(changes,indent=2)+'\n')
