"""Optional Linux discovery and bonded RFCOMM byte transport. Carries only TLS ciphertext."""
import json,os,socket,sys,threading
from pathlib import Path
import dbus,dbus.service,dbus.mainloop.glib
from gi.repository import GLib
spec=json.loads(Path(__file__).with_name('transport.json').read_text())
dbus.mainloop.glib.DBusGMainLoop(set_as_default=True)
bus=dbus.SystemBus()
loop=GLib.MainLoop()
pipe=sys.argv[1]
links={}
PROFILE='/io/github/dshrezver2004/Serial'
def retired(device,pair):
    # Only remove the transport that actually ended. A later connection may
    # already own the same BlueZ object path by the time GLib dispatches this.
    if links.get(device) is pair:links.pop(device,None)
    return False
def pump(device,pair,src,dst):
    try:
        while True:
            chunk=src.recv(32768)
            if not chunk:break
            dst.sendall(chunk)
    except OSError:pass
    finally:
        for stream in (src,dst):
            try:stream.shutdown(socket.SHUT_RDWR)
            except OSError:pass
            stream.close()
        GLib.idle_add(retired,device,pair)
class Profile(dbus.service.Object):
    @dbus.service.method('org.bluez.Profile1',in_signature='',out_signature='',sender_keyword='sender')
    def Release(self,sender=None):
        if sender==bluez:loop.quit()
    @dbus.service.method('org.bluez.Profile1',in_signature='oha{sv}',out_signature='',sender_keyword='sender')
    def NewConnection(self,device,fd,properties,sender=None):
        if sender!=bluez:raise dbus.exceptions.DBusException('org.bluez.Error.Rejected')
        remote=socket.socket(fileno=fd.take())
        local=socket.socket(socket.AF_UNIX,socket.SOCK_STREAM)
        try:
            if not dbus.Interface(bus.get_object(bluez,device),'org.freedesktop.DBus.Properties').Get('org.bluez.Device1','Paired'):
                raise ValueError()
            local.settimeout(3);local.connect(pipe);local.settimeout(None)
            remote.setblocking(True)
            self.drop(device)
            if len(links)>=spec['limits']['devices']:raise ValueError()
            links[device]=pair=(remote,local)
            for a,b in (pair,(local,remote)):
                threading.Thread(target=pump,args=(device,pair,a,b),daemon=True).start()
        except Exception:
            remote.close();local.close()
            raise dbus.exceptions.DBusException('org.bluez.Error.Rejected')
    def drop(self,device):
        for s in links.pop(device,()):
            try:s.shutdown(socket.SHUT_RDWR)
            except OSError:pass
            s.close()
    @dbus.service.method('org.bluez.Profile1',in_signature='o',out_signature='',sender_keyword='sender')
    def RequestDisconnection(self,device,sender=None):
        if sender==bluez:self.drop(device)
if pipe!='-':
    try:
        bluez=bus.get_name_owner('org.bluez')
        profile=Profile(bus,PROFILE)
        manager=dbus.Interface(bus.get_object(bluez,'/org/bluez'),'org.bluez.ProfileManager1')
        # A vendor-specific SDP record and secure RFCOMM. Never change discoverability or initiate pairing.
        manager.RegisterProfile(PROFILE,spec['rfcomm'],{'Name':'DSHReZ','Role':'server','Channel':dbus.UInt16(23),
                                 'RequireAuthentication':True,'RequireAuthorization':False,
                                 'ServiceRecord':'<record><attribute id="0x0001"><sequence><uuid value="'+spec['rfcomm']+'"/></sequence></attribute>'
                                 '<attribute id="0x0004"><sequence><sequence><uuid value="0x0100"/></sequence>'
                                 '<sequence><uuid value="0x0003"/><uint8 value="23"/></sequence></sequence></attribute>'
                                 '<attribute id="0x0100"><text value="DSHReZ"/></attribute></record>'})
        print('BT-OK',flush=True)
        bus.watch_name_owner('org.bluez',lambda name:None if name==bluez else loop.quit())
    except Exception:
        if len(sys.argv)==2:sys.exit(1)
        # Legacy combined registration.
        if not bus.name_has_owner('org.bluez'):
            bus.watch_name_owner('org.bluez',lambda name:loop.quit() if name else None)
if len(sys.argv)>2:
    try:
        avahi=bus.get_name_owner('org.freedesktop.Avahi')
        server=dbus.Interface(bus.get_object(avahi,'/'),'org.freedesktop.Avahi.Server')
        group=dbus.Interface(bus.get_object(avahi,server.EntryGroupNew()),'org.freedesktop.Avahi.EntryGroup')
        for nic in set(sys.argv[2:]):
            group.AddService(socket.if_nametoindex(nic),0,0,'DSHReZ '+str(server.GetHostName())[:34],spec['service'],'','',
                             dbus.UInt16(spec['port']),[dbus.ByteArray(b'v=1')])
        group.Commit()
        print('NSD-OK',flush=True)
        bus.watch_name_owner('org.freedesktop.Avahi',lambda name:None if name==avahi else loop.quit())
    except Exception:
        if pipe=='-':sys.exit(1)
        if not bus.name_has_owner('org.freedesktop.Avahi'):
            bus.watch_name_owner('org.freedesktop.Avahi',lambda name:loop.quit() if name else None)
GLib.io_add_watch(0,GLib.IO_HUP|GLib.IO_IN|GLib.IO_ERR,lambda *_:loop.quit())
loop.run()
