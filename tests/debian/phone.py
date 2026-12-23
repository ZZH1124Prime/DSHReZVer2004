"""Exercise Manager --phone and its real menu without touching the user's desktop or service."""
from pathlib import Path
import gi,sys,runpy,time,os,cairo
gi.require_version('Gtk','3.0')
from gi.repository import Gtk,Gdk,GLib
assert os.environ['GDK_BACKEND']=='broadway'
base=Path(sys.argv[1]).resolve()
out=Path(sys.argv[2]).resolve()
style=sys.argv[3]
Gtk.Settings.get_default().set_property('gtk-application-prefer-dark-theme',style=='dark')
ns=runpy.run_path(str(base/'client/panel'),run_name='sample')
import uuid
uid=str(uuid.uuid4());lease=str(uuid.uuid4());sid=str(uuid.uuid4())
cfg={'private-entry':{'enabled':True,'private_https_root':'https://fixture.test.internal','approved_host':'fixture.test.internal'},'direct-outbound':{'enabled':True,'interface':'auto'}}
if style=='light':cfg['private-entry']={'enabled':True,'links':'both'}
opts=dict(cfg=cfg,live=cfg,owner=dict(hostId=uid,configured=True),nearby=dict(pin='0123456789abcdef'*4,bluetooth=True,lan=[{'address':'192.168.223.5'}]),nics={'lan0':True},selected='lan0',evidence={'exit':'unverified'},devices=[{'id':uid,'kind':'phone'}],
        grants=[dict(device=uid,known=uid,label="测试手机",id=lease,sid=sid,permit=True)],configured=True,pending=False,error='')
calls=[]
ns['api'].view=lambda:opts
ns['api'].save=lambda *args:calls.append(args)
def command(*args,**kw):
    if kw.get('entered')=='x':raise ns['api'].ctl.Refused('连接密码至少 12 个字符，最多 256 字节。')
    calls.append(args);return {'done':True}
ns['api'].command=command
mode=sys.argv[4] if len(sys.argv)>4 else 'phone'
def blocked():raise AssertionError("No system terminal in tests")
ns['Manager'].do_activate.__globals__['console_fallback']=blocked
m=ns['Manager'](mode)
def capture(name):
    w=m.panel
    width,height=w.get_allocated_width(),w.get_allocated_height()
    surface=cairo.ImageSurface(cairo.FORMAT_ARGB32,width,height)
    w.draw(cairo.Context(surface))
    surface.write_to_png(str(out/(name+'-'+style+'.png')))
    print(name,style,width,height,flush=True)
done=[]
def widgets(w):
    yield w
    if isinstance(w,Gtk.Container):
        for x in w.get_children():yield from widgets(x)
def opened():
    w=m.panel
    if mode=='cli':
        m.terminal.feed_child(b"version\n")
        GLib.timeout_add(350,checked_terminal);return False
    if mode=='direct':
        assert '等待模型连接验证' in m.details['direct-outbound'].get_text()
        assert not hasattr(m,'channel')
        capture('direct')
        m.nic.set_active_id('lan0')
        GLib.timeout_add(260,end);return False
    assert not hasattr(m,'nic')
    assert m.current and not m.recover.get_visible()
    if style=='light':
        assert m.export.get_visible() and m.pinrow.get_visible() and '0123 4567' in m.pin.get_text() and not m.address.get_visible()
        assert '192.168.223.5' in m.details['private-entry'].get_text()
    else:assert not m.export.get_visible() and not m.pinrow.get_visible() and m.address.get_visible()
    labels=[x.get_label() for x in widgets(w) if isinstance(x,(Gtk.Button,Gtk.Label)) and x.get_mapped()]
    assert all(k in labels for k in ['设备空间','结束接管','撤销许可','解除配对','设置密码','测试手机 · 接管中'])
    assert not set(['服务状态','预检','保存配置','打开 CLI','更多','诊断','允许','拒绝','待配对'])&set(labels)
    capture('phone')
    assert not m.field.get_visible()
    m.rotate_button.clicked();assert m.field.get_visible() and not m.rotate_button.get_visible()
    m.password.set_text('x');m.cancel.clicked();assert not m.field.get_visible() and not m.password.get_text() and not calls
    m.rotate_button.clicked();m.password.set_text('x');m.confirm.clicked()
    GLib.timeout_add(250,invalid_password);return False
def invalid_password():
    assert m.problem.get_visible() and m.field.get_visible() and not calls
    capture('edit')
    assert m.password.get_placeholder_text()=='连接密码' and not m.password.get_visibility()
    m.password.set_text(str(uuid.uuid4()))
    m.eye.clicked()
    assert m.password.get_visibility()
    m.eye.clicked()
    assert not m.password.get_visibility()
    m.eye.clicked()
    m.confirm.clicked()
    GLib.timeout_add(260,checked_password)
    return False
def checked_password():
    assert not m.password.get_text() and not m.field.get_visible() and m.rotate_button.get_visible()
    assert calls==[('password',)]
    next(x for x in widgets(m.panel) if isinstance(x,Gtk.Button) and x.get_label()=='结束接管').clicked()
    GLib.timeout_add(260,check)
    return False
def check():
    assert calls==[('password',),('release',uid)]
    next(x for x in widgets(m.panel) if isinstance(x,Gtk.Button) and x.get_label()=='解除配对').clicked()
    GLib.timeout_add(250,revoked);return False
def revoked():
    assert calls==[('password',),('release',uid),('revoke',uid)]
    return end()
def checked_terminal():
    capture('cli')
    text=m.terminal.get_text(None,None)[0]
    assert 'cli_api' in text and 'DSHReZVer2004' in text
    m.terminal.feed_child(b"exit\n");done.append(True)
    return False
def end():
    if mode=='direct':
        assert len(calls)==1 and calls[-1][0]=='direct-outbound' and calls[-1][2]=='lan0'
        done.append(True);m.quit();return False
    if style=='light':
        # Exercise the button through the packaged CLI control path using
        # an isolated choice, status source and owner response.
        import tempfile, json
        from unittest.mock import patch
        from types import SimpleNamespace
        api=ns['api']
        with tempfile.TemporaryDirectory() as tmp:
            target=Path(tmp)/'public.json'
            peer=SimpleNamespace(rpc=lambda method,args:opts['owner'])
            choose=SimpleNamespace(set_local_only=lambda local:None,set_current_name=lambda name:None,
                run=lambda:Gtk.ResponseType.ACCEPT,get_filename=lambda:str(target),destroy=lambda:None)
            def local(action,id):
                return api.api['phone'](peer,SimpleNamespace(action=action,id=id))
            with patch.object(Gtk.FileChooserNative,'new',return_value=choose),patch.object(api,'command',local),\
                 patch.object(api.ctl,'status',return_value={}),patch.object(api.ctl,'snapshot',return_value=cfg),\
                 patch.object(api.ctl,'nearby',return_value=opts['nearby']),patch.object(m,'act',lambda task:task()):
                m.export.clicked()
                data=json.loads(target.read_text())
                assert data==dict(format='dshrez-link-v1',hostId=uid,sha256=opts['nearby']['pin'],lan=['192.168.223.5'],relay='')
                print('PASS GTK export button via CLI to local file with only public fields')
    done.append(True)
    print('PASS GTK',style,'masked connection password, eye toggle, revoke controls')
    m.quit();return False
GLib.timeout_add(620,opened)
GLib.timeout_add_seconds(4,lambda:m.quit())
m.run([str(base/'client/panel'),'--'+mode])
assert done
