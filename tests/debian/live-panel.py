"""Shown only on a fixture's private UNIX Broadway surface, with synthetic owner and endpoint."""
import os,sys,runpy
from pathlib import Path
assert os.environ['GDK_BACKEND']=='broadway' and 'DISPLAY' not in os.environ
root=Path(sys.argv[1])
client=runpy.run_path(str(root/'client/panel'),run_name='testpanel')
api=client['api']; GLib=client['GLib']
owner=api.api['Client'](int(sys.argv[2]),sys.stdin.read(),Path.home())
api.connect=lambda *_:owner
cfg={api.PHONE:dict(enabled=True,links='bluetooth'),api.DIRECT:dict(enabled=False)}
api.ctl.configs=lambda:cfg
api.ctl.snapshot=lambda *_:cfg
api.ctl.status=lambda **_:dict()
api.ctl.nearby=lambda *_:dict(bluetooth=True)
api.ctl.direct_observation=lambda *_:dict()
m=client['Manager']('phone')
opened=[]
def ready():
    if not m.current:return True
    assert m.switch[api.PHONE].get_active() and m.items and len(m.items[1])==1
    assert not m.field.get_visible()
    opened.append(True)
    m.panel.close()
    return False
GLib.timeout_add(100,ready)
GLib.timeout_add(4500,lambda:m.quit())
m.run(['fixture']);assert opened
