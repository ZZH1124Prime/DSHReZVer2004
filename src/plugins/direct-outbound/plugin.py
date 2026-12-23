"""Direct v1. Read-only discovery and per-socket binding, entirely inside this plug-in."""
import json,re,socket
from pathlib import Path
SYS=Path('/sys/class/net')
ROUTES=Path('/proc/net/route')

def interfaces():
    """Offer physical devices only. No probing other hosts or changing any network setting."""
    out={}
    for p in SYS.iterdir():
        if not re.fullmatch(r'[a-zA-Z0-9_-]{1,15}',p.name) or not (p/'device').exists():continue
        try:out[p.name]=(p/'operstate').read_text().strip()=='up'
        except OSError:continue
    return out

def resolve(value):
    available=interfaces()
    if value!='auto':
        if not available.get(value):raise ValueError('Physical interface is absent or down')
        return value
    routes=[]
    for line in ROUTES.read_text().splitlines()[1:]:
        row=line.split()
        if len(row)<8 or row[1]!='00000000' or row[7]!='00000000' or not available.get(row[0]):continue
        if not int(row[3],16)&1 or not row[6].isdecimal():continue
        routes.append((int(row[6]),row[0]))
    if not routes:raise ValueError('No active physical default IPv4 route')
    cost=min(routes)[0]
    best={k for metric,k in routes if metric==cost}
    if len(best)!=1:raise ValueError('Ambiguous physical route')
    return best.pop()

def configure(config,folder,plan):
    if not config.exists():return
    obj=json.loads(config.read_text(encoding='utf-8'))
    if not isinstance(obj,dict) or set(obj)-{'enabled','interface'} or type(obj.get('enabled',False)) is not bool:
        raise ValueError('Invalid direct-outbound parameters')
    if not obj.get('enabled',False):return
    iface=resolve(obj['interface'])
    with socket.socket(socket.AF_INET,socket.SOCK_STREAM) as sock:
        sock.setsockopt(socket.SOL_SOCKET,socket.SO_BINDTODEVICE,iface.encode()+b'\0')
        if sock.getsockopt(socket.SOL_SOCKET,socket.SO_BINDTODEVICE,16).rstrip(b'\0')!=iface.encode():
            raise ValueError('Direct binding is unavailable')
    plan['env']['DSHREZ_BOUND_INTERFACE']=iface
    plan['node'].extend(['--import',str(folder/'direct.mjs')])
