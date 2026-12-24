"""Local control plane shared by desktop and terminal. No network management listener."""
import contextlib
import fcntl
import http.client
import json
import os
from pathlib import Path
import re
import runpy
import shutil
import socket
import ssl
import subprocess
import tempfile
import time

APP='dshrezver2004'
UNIT=APP+'.service'
PORT=32084
ROOT=Path(__file__).resolve().parents[1]
HOME=Path.home()
BASE=HOME/'.local/opt'/APP
DATA=HOME/'.local/share'/APP
CONF=HOME/'.config'/APP
STATE=HOME/'.local/state'/APP
RUNTIME=Path(os.environ.get('XDG_RUNTIME_DIR','/run/user/'+str(os.getuid())))/APP
PLUGINS=('private-entry','direct-outbound')
FIELDS={'private-entry':('private_https_root','approved_host','links','p2p'),'direct-outbound':('interface',)}
class Refused(Exception):pass

def jsonfile(path, default=None):
    if not path.exists():return default
    if path.is_symlink() or not path.is_file() or path.stat().st_uid!=os.getuid() or path.stat().st_size>65536:
        raise Refused('本机控制文件的类型、大小或属主不符。')
    return json.loads(path.read_text())

def atomic(path,obj):
    path.parent.mkdir(mode=0o700,parents=True,exist_ok=True)
    f=tempfile.NamedTemporaryFile('w',dir=path.parent,delete=False)
    try:
        with f:
            json.dump(obj,f,ensure_ascii=False,sort_keys=True)
            f.flush()
            os.fsync(f.fileno())
        os.replace(f.name,path)
    except BaseException:
        Path(f.name).unlink(missing_ok=True)
        raise
    fd=os.open(path.parent,os.O_RDONLY|os.O_DIRECTORY)
    try:os.fsync(fd)
    finally:os.close(fd)

@contextlib.contextmanager
def exclusive():
    STATE.mkdir(mode=0o700,parents=True,exist_ok=True)
    with (STATE/'cli.lock').open('a') as f:
        fcntl.flock(f,fcntl.LOCK_EX)
        yield

def run(*args,timeout=12):
    return subprocess.check_output(args,timeout=timeout,text=True,stderr=subprocess.DEVNULL).strip()

def system(verb):
    if verb not in ('start','stop','restart','reset-failed'):raise Refused('不支持此服务操作。')
    run('systemctl','--user',verb,UNIT,timeout=45)

def status(probe=True):
    result={'release':(ROOT/'VERSION').read_text().strip(),'port':PORT,'listener_verified':False,
            'host':'unknown','supervisor':'unavailable'}
    try:
        keys='MainPID,ActiveState,SubState,NRestarts,Result,ExecMainStatus'
        props=dict(line.split('=',1) for line in run('systemctl','--user','show',UNIT,'-p',keys).splitlines() if '=' in line)
        result.update(props,supervisor='systemd',host=props.get('ActiveState','unknown'))
        pid=props.get('MainPID','0')
        if props.get('Result')=='start-limit-hit' or props.get('ActiveState')=='failed':
            result['action']='已停止自动拉起。先检查 doctor、logs 和配置，修复后显式 service recover。'
        if not pid.isdecimal() or int(pid)<2:return result
        exe=Path('/proc',pid,'exe').resolve(strict=True)
        if exe.name!='node' or exe.parent.name!='bin' or exe.parents[2]!=BASE:return result
        result['running_release']=exe.parents[1].name
        rows=run('ss','-Hltpn','sport = :'+str(PORT)).splitlines()
        result['listener_verified']=len(rows)==1 and 'pid='+pid+',' in rows[0] and rows[0].split()[3]=='127.0.0.1:'+str(PORT)
        if probe and result['listener_verified']:
            c=http.client.HTTPConnection('127.0.0.1',PORT,timeout=2)
            try:
                c.request('GET','/')
                r=c.getresponse()
                result['http']=r.status
                r.read(64)
            finally:c.close()
    except (OSError,subprocess.SubprocessError,http.client.HTTPException,IndexError):pass
    return result

def safe_plugin_config(pid,obj):
    if not isinstance(obj,dict) or set(obj)-set(FIELDS[pid])-{'enabled','release'} or type(obj.get('enabled',False)) is not bool:
        raise Refused('配置字段不合法。')
    if any(not isinstance(obj[k],str) or len(obj[k])>300 or not re.fullmatch(r'[a-zA-Z0-9:/_.\[\]-]+',obj[k]) for k in FIELDS[pid] if k in obj):
        raise Refused('仅允许填写插件的非秘密配置项。')
    if 'release' in obj and (not isinstance(obj['release'],str) or not re.fullmatch('[0-9][a-zA-Z0-9._+-]{1,80}',obj['release'])):
        raise Refused('插件版本号不合法。')
    return dict(obj,enabled=obj.get('enabled',False))

def configs():
    # Existing files, including explicit disable and single-link choices, win.
    # On a new install, prepare both carriers. No socket is bound before a
    # connection password exists. The model egress policy remains opt-in.
    defaults={'private-entry':{'enabled':True,'links':'both'}}
    return {pid:safe_plugin_config(pid,jsonfile(CONF/(pid+'.json'),defaults.get(pid,{}))) for pid in PLUGINS}

def validate(cfg,root=ROOT):
    with tempfile.TemporaryDirectory() as temp:
        folder=Path(temp)
        selected={}
        for pid in PLUGINS:
            options=safe_plugin_config(pid,cfg[pid])
            version=options.pop('release',None)
            if version:selected[pid]=version
            atomic(folder/(pid+'.json'),options)
        loader=runpy.run_path(str(root/'runtime/loader.py'))['load']
        if selected:return loader(root,folder,selected)
        return loader(root,folder)

def snapshot(s=None):
    s=s or status()
    if s.get('listener_verified'):
        snap=jsonfile(RUNTIME/'effective.json',{})
        if str(snap.get('pid'))==s.get('MainPID') and snap.get('release')==s.get('running_release'):
            return {k:safe_plugin_config(k,snap['plugins'][k]) for k in PLUGINS}
    return None

def direct_observation(s,live):
    state={'exit':'unverified'}
    if not isinstance(live,dict) or not live.get('enabled') or not s.get('listener_verified'):return state
    try:
        ev=jsonfile(RUNTIME/'outbound.json',{})
        if str(ev.get('pid'))!=s.get('MainPID') or not 0<=int(time.time()*1000)-ev['time']<=300000:return state
        if (RUNTIME/'outbound.json').stat().st_mtime_ns<(RUNTIME/'effective.json').stat().st_mtime_ns:return state
        nic=ev['interface']
        if not re.fullmatch('[a-zA-Z0-9_-]{1,15}',nic) or live.get('interface') not in ('auto',nic):return state
        if ev['stage'] in ('bound-tls','dns','binding-tcp','tls'):return dict(exit=ev['stage'],observed_interface=nic)
    except (OSError,ValueError,KeyError,TypeError,Refused):pass
    return state

def nearby(status):
    try:
        obj=jsonfile(RUNTIME/'nearby.json',{})
        if str(obj.get('pid'))==status.get('MainPID') and status.get('listener_verified'):
            return obj
    except (OSError,ValueError,Refused):pass
    return {}

def connection_info(phone,radio,owner):
    """Export only public, pinned identity and supported address hints. Never serialize a config."""
    from ipaddress import IPv4Address, IPv4Network
    from uuid import UUID
    host=owner.get('hostId','');pin=radio.get('pin','')
    if not (phone.get('enabled') and owner.get('configured') and host and
            re.fullmatch('[0-9a-f]{64}',pin) and phone.get('links') in ('lan','both','bluetooth','all','relay')):
        raise Refused('请先启用附近连接并设置连接密码。')
    if str(UUID(host))!=host:raise Refused('电脑身份无效。')
    private=[IPv4Network(n) for n in ('10.0.0.0/8','172.16.0.0/12','192.168.0.0/16')]
    lan=[]
    for row in radio.get('lan',[]):
        ip=IPv4Address(row['address'])
        if any(ip in net for net in private) and str(ip) not in lan:lan.append(str(ip))
    relay=phone.get('private_https_root','') if phone.get('links')=='relay' else ''
    if relay and (len(relay)>261 or not re.fullmatch(r'https://(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?[.])+[a-z]{2,63}',relay)):
        raise Refused('中继地址无效。')
    return dict(format='dshrez-link-v1',hostId=host,sha256=pin,lan=lan[:16],relay=relay)

def export_connection(path,phone,radio,owner):
    if not path:raise Refused('请选择新文件。')
    data=connection_info(phone,radio,owner)
    try:
        fd=os.open(path,os.O_WRONLY|os.O_CREAT|os.O_EXCL|os.O_NOFOLLOW,0o600)
        with os.fdopen(fd,'w') as stream:
            json.dump(data,stream,separators=(',',':'));stream.write('\n')
    except OSError:raise Refused('无法导出，请选择可写位置和未使用的文件名。')
    return dict(exported=True)

def diagnostics(pid,cfg):
    base=BASE/cfg[pid]['release'] if 'release' in cfg[pid] else ROOT
    spec=json.loads((base/'plugins'/pid/'plugin.json').read_text())
    result={'plugin':pid,'api':spec.get('api'),'upstream':spec.get('upstream'),'configured':cfg[pid]}
    s=status()
    live=snapshot(s)
    result.update(host=s['host'],effective=live[pid] if live else 'unknown',pending=live is None or live[pid]!=cfg[pid])
    try:
        # Test only the requested plug-in. A broken peer must not mask its diagnostics.
        trial={key:{'enabled':False} for key in PLUGINS}
        trial[pid]=dict(cfg[pid],enabled=True)
        validate(trial)
        result['preflight']='local-ok'
    except KeyError:
        result.update(preflight='not-configured',reason='未配置私有地址或网卡')
    except (OSError,ValueError,TypeError,Refused) as exc:
        result.update(preflight='blocked',reason=type(exc).__name__)
    if pid=='private-entry':
        result['requires']='局域网使用同一私有子网，蓝牙使用已配对设备。私有 HTTPS 需要已有的受限入口。'
        if live and live[pid].get('enabled') and live[pid].get('links','https')!='https':
            result['nearby']=nearby(s)
    else:
        result.update(direct_observation(s,result['effective']))
        result['requires']='物理网卡、真实 IPv4 DNS、进程套接字绑定权限和可用路由。绑定失败或 TUN 假地址时拒绝直连。'
    return result

def check_network(direct):
    """Explicit connectivity probe without HTTP, proxy changes or model credentials."""
    details={'dns':'unknown','tcp':'unknown','tls':'unknown','mode':'bound' if direct else 'default'}
    stage='dns'
    try:
        import ipaddress
        address=socket.getaddrinfo('api.deepseek.com',443,socket.AF_INET,socket.SOCK_STREAM)[0][4]
        ip=ipaddress.ip_address(address[0])
        if not ip.is_global or ip.is_multicast:
            return dict(details,dns='non-public-or-fake')
        details['dns']='ok'
        with socket.socket(socket.AF_INET,socket.SOCK_STREAM) as sock:
            sock.settimeout(6)
            if direct:
                stage='binding'
                sock.setsockopt(socket.SOL_SOCKET,socket.SO_BINDTODEVICE,direct.encode()+b'\0')
                if sock.getsockopt(socket.SOL_SOCKET,socket.SO_BINDTODEVICE,16).rstrip(b'\0')!=direct.encode():
                    return dict(details,binding='failed')
                details['binding']='ok'
            stage='tcp'
            sock.connect(address)
            details['tcp']='ok'
            stage='tls'
            with ssl.create_default_context().wrap_socket(sock,server_hostname='api.deepseek.com'):
                details['tls']='ok'
    except (OSError,ValueError,IndexError) as e:
        details[stage]='failed:'+type(e).__name__
    return details

def doctor(connect,network=False):
    s=status()
    result={'service':s,'disk_free_mib':shutil.disk_usage(HOME).free//1048576,
            'commands':{name:bool(shutil.which(name)) for name in ('ss','systemctl','xdg-open','x-terminal-emulator')},
            'ui':{'display':bool(os.environ.get('DISPLAY') or os.environ.get('WAYLAND_DISPLAY')),
                  'gtk':Path('/usr/lib/x86_64-linux-gnu/girepository-1.0/Gtk-3.0.typelib').exists(),
                  'electron':os.access(ROOT/'electron/electron',os.X_OK)},
            'network':'未探测，显式 doctor --network 仅探测 DNS、TCP 和 TLS。',
            'model_credential':'unknown','inference':'not-tested'}
    paths={'config':CONF,'data':DATA,'profile':DATA/'home','state':STATE,'host_log':RUNTIME/'host.log','credentials':DATA/'home/.credentials.yaml'}
    result['storage']={k:({'owner':p.stat().st_uid==os.getuid(),'private':not bool(p.stat().st_mode&0o077),
                              'symlink':p.is_symlink(),'writable':os.access(p,os.W_OK)} if p.exists() else 'missing') for k,p in paths.items()}
    result['dependencies']={part:(ROOT/part).is_file() for part in ('bin/node','bin/pnpm','node_modules/@deepseek-ai/dsh/lib/bin.js',
                           'node_modules/ws/package.json','plugins/direct-outbound/socket.node','runtime/local.patch.yml')}
    result['recent_emergency_stop']=(STATE/'emergency.json').exists()
    result['node_executable']=os.access(ROOT/'bin/node',os.X_OK)
    try:
        cfg=configs()
        validate(cfg)
        result['config']='valid'
    except Exception as error:
        result['config']='invalid:'+type(error).__name__
    if s.get('listener_verified'):
        try:
            c=connect(1)
            result['authenticated']=True
            cred=c.rpc('credentials/describe',{'refs':['DEEPSEEK_API_KEY']})
            result['model_credential']=cred['DEEPSEEK_API_KEY']['configured'] is True
        except Exception as e:result['host_rpc']='unavailable:'+type(e).__name__
    if network:
        live=snapshot(s)
        if live is None:result['network']='无法确认当前生效出口，未发起探测。'
        else:
            opt=live['direct-outbound']
            result['network']=check_network(opt['interface'] if opt['enabled'] else None)
    return result

def logs(n,dest=None):
    if not 1<=n<=500:raise Refused('行数范围为 1 至 500。')
    # Never emit arbitrary log lines. Even aggressive regexp masking leaks secrets in free text.
    counts=[]
    for name in ('host.previous.log','host.log'):
        path=RUNTIME/name
        if not path.is_file() or path.is_symlink() or path.stat().st_uid!=os.getuid():continue
        with path.open('rb') as f:
            f.seek(max(0,os.fstat(f.fileno()).st_size-512*1024))
            for line in f.read().splitlines()[-n:]:
                label='other'
                for pattern,kind in [(b'ENO(SPC|MEM)|EDQUOT','storage'),(b'EPERM|EACCES','permissions'),
                   (b'EADDRINUSE','port-in-use'),(b'TLS|CERT_|SSL','tls'),(b'ENOTFOUND|EAI_AGAIN','dns'),
                   (b'ECONN|ETIMEDOUT|fetch failed','connectivity'),(b'401|403|unauthorized','authentication'),
                   (b'429','rate-limit'),(b'\\?token=','startup'),(b'error|failed|exception','error'),(b'warn','warning')]:
                    if re.search(pattern,line,re.I):label=kind;break
                counts.append({'source':name,'category':label})
    report={'host':status(),'events':counts[-n:],'redaction':'categories-only'}
    if dest:
        with Path(dest).open('x') as f:json.dump(report,f,ensure_ascii=False,indent=2)
        return {'exported':True,'events':len(report['events'])}
    return report

def checkpoint():
    s=status()
    live=snapshot(s)
    if live is None or s.get('running_release')!=ROOT.name or live!=configs():raise Refused('运行版、进程或配置不匹配，不保存快照。')
    validate(live)
    atomic(STATE/'last-ready.json',{'release':ROOT.name,'plugins':live})
    return {'ready':True,'release':ROOT.name}

def ready(connect):
    c=connect()
    c.sessions()
    return checkpoint()

def not_busy(connect):
    s=status()
    if s['host'] in ('failed','inactive') and s.get('MainPID')=='0':return
    if not s.get('listener_verified'):raise Refused('Host 正在恢复或无法核实状态，未打断进程。')
    c=connect(2)
    for row in c.sessions():
        if row.get('running') is not False:raise Refused('存在执行中任务，稍后再操作。')
        if row.get('agentAvailable'):
            state=c.rpc('state',{'sessionId':row['sessionId']})
            if state.get('running') is not False or state.get('queue')!=[] or state.get('pendingInput')!=[]:
                raise Refused('存在活动队列或待审批，暂不重启。')

def service(verb,connect,confirm=False):
    with exclusive():
        s=status()
        if verb=='emergency-stop':
            if not confirm or not s.get('running_release') or s['host']!='active':raise Refused('只允许显式停止身份已核实、无法应答的本包 Host。')
            try:
                peer=connect(2)
                peer.sessions()
            except (OSError,Refused,http.client.HTTPException,subprocess.SubprocessError):
                if status().get('MainPID')!=s.get('MainPID'):raise Refused('进程已变更，取消操作。')
                atomic(STATE/'emergency.json',{'pid':s['MainPID'],'state':'outcome-unknown','time':int(time.time())})
                system('stop')
                return {'stopped':True,'tasks':'结果未知。请核实副作用，恢复服务后只能显式接续。'}
            raise Refused('Host 仍在应答。应使用空闲检查后的正常停止。')
        if verb in ('restart','stop'):
            if not confirm:raise Refused('请先确认已停止提交新任务，再加 --idle。')
            not_busy(connect)
        if verb=='start' and s['host']=='failed':raise Refused('服务处于失败状态。请先排障，再执行 service recover。')
        if verb=='recover':
            if s['host']!='failed' or s.get('MainPID')!='0':raise Refused('仅在服务已失败且没有存活进程时允许恢复。')
            validate(configs(),(BASE/'current').resolve(strict=True))
            system('reset-failed')
            verb='start'
        if verb!='stop':validate(configs(),(BASE/'current').resolve(strict=True))
        system(verb)
        if verb!='stop':connect()
        return status()

def config_op(action,connect):
    with exclusive():
        if action=='check':
            validate(configs())
            return {'valid':True}
        if action=='save':
            return ready(connect)
        prior=jsonfile(STATE/'last-ready.json')
        if not prior:raise Refused('没有经过 Host 就绪确认的配置快照。')
        cfg=prior['plugins']
        validate(cfg,(BASE/'current').resolve(strict=True))
        for pid in PLUGINS:
            if (CONF/(pid+'.json')).is_symlink():raise Refused('配置不可为符号链接。')
        # Validate the whole candidate before touching any file. No automatic restart.
        for pid in PLUGINS:atomic(CONF/(pid+'.json'),safe_plugin_config(pid,cfg[pid]))
        return {'restored_from':prior['release'],'pending_restart':True}

def plugin_op(pid,action,connect,value=None,confirm=False):
    if action=='reconnect':
        if not confirm:raise Refused('复连需要在空闲时显式重启共享 Host，两插件都会短暂断开。请加 --idle。')
        return service('restart',connect,True)
    with exclusive():
        if action=='restore':
            prior=jsonfile(STATE/'last-ready.json')
            if not prior:raise Refused('没有就绪快照。')
            obj=safe_plugin_config(pid,prior['plugins'][pid])
        elif action=='select':
            obj=safe_plugin_config(pid,jsonfile(CONF/(pid+'.json'),{}))
            if value=='bundled':obj.pop('release',None)
            elif value and value in versions()['installed']:obj['release']=value
            else:raise Refused('请指定已安装版本号或 bundled。')
        elif action=='configure':
            if not value:raise Refused('缺少配置值。')
            if pid=='direct-outbound':
                if not re.fullmatch('[a-zA-Z0-9_-]{1,15}',value):raise Refused('请输入物理网卡名。')
                # A disabled candidate can be saved even where the OS blocks binding.
                obj={'enabled':False,'interface':value}
            else:
                from urllib.parse import urlsplit
                if value.startswith('p2p://'):
                    obj=safe_plugin_config(pid,jsonfile(CONF/(pid+'.json'),{'links':'both'}))
                    if obj.get('links','https') not in ('all','both','relay','lan'):
                        raise Refused('请先启用局域网。')
                    value=value[6:]
                    obj.update(enabled=True,p2p=value if value in ('off','direct') else 'https://'+value)
                elif value.startswith('relay://'):
                    dest='https://'+value[8:]
                    obj={'enabled':True,'links':'relay','private_https_root':dest,'approved_host':urlsplit(dest).netloc}
                else:obj={'enabled':True,'links':value} if value in ('lan','bluetooth','both') else {'enabled':True,'private_https_root':value,'approved_host':urlsplit(value).netloc}
            validate({p:(obj if pid==p else {'enabled':False}) for p in PLUGINS})
            obj['enabled']=False
            previous=safe_plugin_config(pid,jsonfile(CONF/(pid+'.json'),{}))
            if 'release' in previous:obj['release']=previous['release']
            if pid=='private-entry' and 'p2p' in previous:obj.setdefault('p2p',previous['p2p'])
        elif action=='disable':
            try:obj=dict(safe_plugin_config(pid,jsonfile(CONF/(pid+'.json'),{})),enabled=False)
            except (ValueError,Refused):obj={'enabled':False}
            obj.pop('release',None)
        else:
            cfg=configs()
            if action in ('status','preflight','diagnose'):
                result=diagnostics(pid,cfg)
                if action=='diagnose' and result['preflight']=='local-ok':
                    if pid=='direct-outbound':
                        plan=validate({k:(cfg[pid] if k==pid else {'enabled':False}) for k in PLUGINS})
                        result['network']=check_network(plan['env']['DSHREZ_BOUND_INTERFACE'])
                    elif isinstance(result['effective'],dict) and result['effective']['enabled']:
                        result['pairing']={k:v for k,v in connect(2).rpc('remoteConnection/status',{'id':None}).items() if k in ('availability','loginUrlAllowed','pollIntervalMs')}
                return result
            if action!='enable':raise Refused('未知插件操作。')
            if pid=='private-entry' and not confirm:raise Refused('须先核实所选通道及设备访问范围，再加 --private-confirmed。')
            obj=dict(cfg[pid],enabled=True)
        try:
            validate({p:(obj if pid==p else {'enabled':False}) for p in PLUGINS})
        except PermissionError:
            raise Refused('套接字绑定权限不足。请单独核对获准的系统策略。未提权或更改路由。')
        except (ValueError,KeyError,TypeError):
            raise Refused('插件预检未通过。请检查版本、授权域名或物理网卡并运行 preflight。')
        atomic(CONF/(pid+'.json'),obj)
        return {'plugin':pid,'configured':obj,'action':'配置已保存。空闲时显式复连才会生效。'}

def versions():
    def name(link):
        return (BASE/link).resolve().name if (BASE/link).is_symlink() else None
    return {'selected':name('current'),'previous':name('previous'),'running':status().get('running_release'),
            'installed':sorted(p.name for p in BASE.iterdir() if not p.is_symlink() and (p/'manifest.sha256').is_file())}

def select_release(version):
    with exclusive():
        s=status()
        if s['host'] not in ('failed','inactive') or s.get('MainPID')!='0':raise Refused('先在无任务时停止 Host 再切版。')
        info=versions()
        if version=='previous':version=info['previous']
        if version not in info['installed'] or not re.fullmatch('[a-zA-Z0-9._+-]+',version):raise Refused('本机无此版本。')
        dest=BASE/version
        if (dest/'VERSION').read_text().strip()!=version:raise Refused('版本目录与标识不符。')
        subprocess.run(['sha256sum','-c','--quiet','manifest.sha256'],cwd=dest,check=True,timeout=180,
                       stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        validate(configs(),dest)
        if version!=info['selected']:
            for link,target in [('previous',info['selected']),('current',version)]:
                tmp=BASE/('.'+link+'-'+str(os.getpid()))
                tmp.symlink_to(target)
                os.replace(tmp,BASE/link)
        return versions()

def receipts():
    import sqlite3
    path=STATE/'cli.sqlite'
    if not path.is_file():return []
    db=sqlite3.connect(path.as_uri()+'?mode=ro',uri=True)
    try:
        return [dict(request=r[0],session=r[1],state=r[2]) for r in db.execute('SELECT rid,sid,state FROM requests ORDER BY rowid DESC LIMIT 100')]
    finally:db.close()
