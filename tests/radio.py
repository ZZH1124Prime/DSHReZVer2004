"""Run only in a fresh dbus-run-session. Never register a real profile or advertise."""
import dbus,dbus.service,dbus.mainloop.glib,json,os,socket,sys,tempfile,threading,time,subprocess
from gi.repository import GLib
from pathlib import Path
assert os.environ.get('REZ_BUS_TEST')=='isolated'
dbus.mainloop.glib.DBusGMainLoop(set_as_default=True)
bus=dbus.SessionBus()
assert not any(n in bus.list_names() for n in ('org.bluez','org.freedesktop.Avahi','org.gnome.Shell'))
names=[dbus.service.BusName(n,bus,do_not_queue=True) for n in ('org.bluez','org.freedesktop.Avahi')]
ok=set();loop=GLib.MainLoop()
spec=json.loads(Path('src/plugins/private-entry/transport.json').read_text())
class Blue(dbus.service.Object):
    @dbus.service.method('org.bluez.ProfileManager1',in_signature='osa{sv}',out_signature='',sender_keyword='sender')
    def RegisterProfile(self,path,id,params,sender=None):
        assert id==spec['rfcomm'] and params['RequireAuthentication'] and int(params['Channel'])==23
        ok.add('auth')
        self.profile=dbus.Interface(bus.get_object(sender,path,introspect=False),'org.bluez.Profile1')
        GLib.timeout_add(100,handshake)
class Paired(dbus.service.Object):
    @dbus.service.method('org.freedesktop.DBus.Properties',in_signature='ss',out_signature='v')
    def Get(self,iface,property):
        assert iface=='org.bluez.Device1' and property=='Paired'
        return dbus.Boolean(True)
class Discovery(dbus.service.Object):
    @dbus.service.method('org.freedesktop.Avahi.Server',in_signature='',out_signature='o')
    def EntryGroupNew(self):return '/probe'
    @dbus.service.method('org.freedesktop.Avahi.Server',in_signature='',out_signature='s')
    def GetHostName(self):return 'mock'
    @dbus.service.method('org.freedesktop.Avahi.EntryGroup',in_signature='iiussssqaay',out_signature='')
    def AddService(self,i,proto,flags,name,type,domain,hostname,port,txt):
        assert type==spec['service'] and port==spec['port'] and i==socket.if_nametoindex('lo') and proto==0
        ok.add('nsd')
    @dbus.service.method('org.freedesktop.Avahi.EntryGroup',in_signature='',out_signature='')
    def Commit(self):ok.add('advertised')
blue=Blue(bus,'/org/bluez')
paired=Paired(bus,'/mock')
ad=Discovery(bus,'/');probe=Discovery(bus,'/probe')
one,two=socket.socketpair()
def handshake():
    def rejected(err):
        print(type(err).__name__,err.get_dbus_name());loop.quit()
    blue.profile.NewConnection(dbus.ObjectPath('/mock'),dbus.types.UnixFd(one.fileno()),dbus.Dictionary({},signature='sv'),reply_handler=connected,error_handler=rejected)
    return False
def connected():
    other,_=server.accept()
    with other:
        other.settimeout(3);two.settimeout(3)
        two.sendall(b'synthetic-up');assert other.recv(64)==b'synthetic-up'
        other.sendall(b'synthetic-down');assert two.recv(64)==b'synthetic-down'
    ok.add('duplex');loop.quit()
with tempfile.TemporaryDirectory() as tmp, socket.socket(socket.AF_UNIX) as server:
    path=tmp+'/local.sock';server.bind(path);server.listen();server.settimeout(3)
    env=dict(PATH='/usr/bin:/bin',LANG='C.UTF-8',DBUS_SYSTEM_BUS_ADDRESS=os.environ['DBUS_SESSION_BUS_ADDRESS'])
    helper=subprocess.Popen(['/usr/bin/python3','-I','src/plugins/private-entry/radio.py',path,'lo'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,env=env)
    try:
        GLib.timeout_add_seconds(8,lambda:loop.quit());loop.run();helper.stdin.close()
        assert helper.wait(timeout=4)==0
        print('mock bus',sorted(ok))
        assert set(helper.stdout.read().splitlines())=={b'BT-OK',b'NSD-OK'}
        assert ok=={'auth','nsd','advertised','duplex'}
    finally:
        if helper.poll() is None:helper.kill();helper.wait()
        one.close();two.close()
