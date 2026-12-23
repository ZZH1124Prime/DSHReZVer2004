"""Patch only the pinned rc.4 UI module in the disposable Debian payload."""
from pathlib import Path
import sys, hashlib, json
base=Path(sys.argv[1]).resolve()
assert base.name=='payload' and base.parents[3].name.startswith('ubuntu-root.')
mods=base/'node_modules/@deepseek-ai'
assert json.loads((mods/'dsh/package.json').read_text())['version']=='0.3.0-rc.4'
rel='dsh-client-ui-settings-account/lib/client.js'
meta=base/'changes.json'
checks=json.loads(meta.read_text())
p=mods/rel
assert hashlib.sha256(p.read_bytes()).hexdigest()==checks[rel]['sha256']
s=p.read_text()
for old,new in [
 ('begin(){this.dispose();this.popup=window.open(',
  'begin(){this.dispose();if(globalThis.rezAccount){this.rezTicket=globalThis.rezAccount.begin();return}this.popup=window.open('),
 ('this.navigated=true;if(this.popup&&!this.popup.closed)this.popup.location.replace(this.destination(attempt.authorizeUrl))',
  'this.navigated=true;if(globalThis.rezAccount){if(attempt.phase==="waiting-browser")globalThis.rezAccount.open(this.rezTicket,this.destination(attempt.authorizeUrl));return}if(this.popup&&!this.popup.closed)this.popup.location.replace(this.destination(attempt.authorizeUrl))'),
 ('dispose(){this.popup?.close();this.popup=null;this.attempt=void 0;this.navigated=false',
  'dispose(){if(this.rezTicket)globalThis.rezAccount?.cancel(this.rezTicket);this.rezTicket=void 0;this.popup?.close();this.popup=null;this.attempt=void 0;this.navigated=false')
]:
    assert s.count(old)==1, 'Review account handoff against pinned upstream'
    s=s.replace(old,new)
p.write_text(s)
checks[rel]['sha256']=hashlib.sha256(p.read_bytes()).hexdigest()
meta.write_text(json.dumps(checks,indent=2)+'\n')
