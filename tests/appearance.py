"""Use an offscreen GTK container, synthetic host data and a disposable pseudo TTY."""
import gi,json,subprocess,sys,os,tempfile,runpy
from pathlib import Path
gi.require_version('Gtk','3.0')
from gi.repository import Gtk
repo=Path(__file__).resolve().parents[1]
base=Path(sys.argv[1] if len(sys.argv)>1 else repo/'build/carved-pkg/opt/dshrezver2004').resolve()
out=repo/'build/main-proof'
out.mkdir(exist_ok=True)
panel=runpy.run_path(str(base/'client/panel'),run_name='rezpanel')
panel['appearance']()
mgr=panel['Manager']()
layout=mgr.layout()
window=Gtk.OffscreenWindow()
window.set_size_request(510,-1)
window.add(layout)
sample={'host':'active','running_release':'0.3.0-rc.4','release':'0.3.0-rc.4','port':31000,'MainPID':'11111','listener_verified':True,'http':401,'NRestarts':'0','supervisor':'systemd'}
def snapshot(enabled=False,value=None):
    cfg={'enabled':enabled}
    if value:cfg['private_https_root']=value
    return dict(configured=cfg,effective=cfg.copy(),pending=False,preflight='local-ok' if value else 'not-configured')
data={k:snapshot() for k in panel['PLUGINS']}
mgr.render(sample,data)
window.show_all()
def capture(name):
    import time
    for _ in range(10):
        while Gtk.events_pending():Gtk.main_iteration_do(False)
        time.sleep(.02)
    pix=window.get_pixbuf()

    assert pix.get_width()>=510 and pix.get_height()>240
    pix.scale_simple(window.get_size().width,window.get_size().height,2).savev(str(out/(name+'.png')),'png',[],[])
capture('manager')
phone='private-entry'
direct='direct-outbound'
assert not mgr.action['host'].get_visible() and not mgr.reportbox.get_visible()
assert all(not mgr.detail[k].get_visible() and mgr.action[k].get_label()=='配置' for k in data)
assert 'HTTPS' in mgr.entry[phone].get_placeholder_text()
assert '物理' in mgr.entry[direct].get_placeholder_text()
mgr.action[phone].clicked()
assert mgr.detail[phone].get_visible() and not mgr.devices.get_visible()
assert not mgr.save[phone].get_visible()
mgr.entry[phone].set_text('https://fixture.test.internal')
assert mgr.save[phone].get_visible()
mgr.entry[phone].set_text('')
capture('manager-phone')
data[phone]=snapshot(False,'https://fixture.test.internal')
mgr.render(dict(sample,host='inactive'),data)
assert mgr.action['host'].get_label()=='启动' and mgr.action[phone].get_label()=='启用'
record=[]
mgr.command=lambda *args:record.append(args)
mgr.confirm=lambda _:False
mgr.action[phone].clicked()
assert not record
data[phone].update(pending=True,effective={'enabled':True})
mgr.render(sample,data)
assert mgr.action[phone].get_label()=='应用并复连'
mgr.action[phone].clicked()
assert not record
data[phone]=snapshot(True,'https://fixture.test.internal')
mgr.render(sample,data)
assert mgr.action[phone].get_label()=='禁用' and mgr.devices.get_visible()
mgr.action[phone].clicked()
assert record==[(['plugin',phone,'disable'],True)]
mgr.heading[phone].clicked()
assert not mgr.detail[phone].get_visible()
window.destroy()
print('GTK manager icons and both routes OK')
cli=base/'client/dshrezver2004'
with tempfile.TemporaryDirectory() as td:
    env=dict(HOME=td,TERM='xterm-256color',PATH='/usr/bin:/bin',LANG='zh_CN.UTF-8')
    version=subprocess.check_output([str(cli),'version'],env=env)
    assert b'\x1b' not in version and json.loads(version)['cli_api']==1
    for extra,color in [({},True),({'NO_COLOR':'1'},False),({'TERM':'dumb'},False)]:
        data=subprocess.run(['script','-qec',str(cli)+' shell','/dev/null'],input=b'version\nexit\n',env={**env,**extra},capture_output=True,timeout=6,check=True).stdout
        assert (b'\x1b[1;31m' in data)==color and (b'\x1b[32m' in data)==color
        assert b'cli_api' in data
    print('CLI TTY colors, NO_COLOR, TERM=dumb and uncolored JSON OK')
