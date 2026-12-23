"""Desktop and terminal share the existing owner client. No listener or tunnel."""
from pathlib import Path
from types import SimpleNamespace
import sys,runpy,os,subprocess,time,fcntl
from urllib.parse import urlsplit
sys.dont_write_bytecode=True
CLIENT=Path(__file__).resolve().parent
api=runpy.run_path(str(CLIENT/'dshrezver2004'),run_name='control_module')
ctl=api['ctl']
connect=api['connect']
PHONE,DIRECT=ctl.PLUGINS
MARK=ctl.STATE/'connections-pending.json'
def command(action,id=None,entered=None,**options):
    # The device in this panel is always a private grant. Its withdrawal
    # must not depend on the upstream browser-directory login succeeding.
    if action in ('revoke','unpermit'):
        # Read back by grant ID, even after a lost receipt. Only these two
        # monotonic operations can be repeated. A rotated grant has a new ID.
        observed=False
        for attempt in range(3):
            if attempt:time.sleep(.2*attempt)
            try:
                connect(2).rpc('rez/mode',dict(action=action,device=id,exact=True))
            except Exception:pass
            try:
                rows=connect(2).rpc('rez/mode',dict(action='permissions'))['items']
                row=next((item for item in rows if item['device']==id),None)
                if row is None or (action=='unpermit' and row.get('permit') is False):
                    return {'done':True,'remaining':rows}
                observed=True
            except Exception:pass
        if not observed:raise ctl.Refused('暂时无法读取设备状态。')
        raise ctl.Refused('解除配对失败。' if action=='revoke' else '撤销许可失败。')
    return api['phone'](connect(2),SimpleNamespace(action=action,id=id,confirm=True,**options),entered)

def save(pid,prev,value,enabled,confirmed=False,mode=None):
    with ctl.exclusive():
        cfg=ctl.configs()
        if pid not in cfg or cfg[pid]!=prev:raise ctl.Refused('设置已变化，请重新选择。')
        obj=dict(prev,enabled=bool(enabled))
        if pid==PHONE:
            mode=mode or 'https'
            if mode!='https':obj['links']=mode
            else:obj.pop('links',None)
            if mode not in ('https','all','relay'):
                obj.pop('private_https_root',None);obj.pop('approved_host',None)
            elif value:
                root=value.rstrip('/')
                if not root.startswith('https://') or value not in (root,root+'/'):raise ctl.Refused('请输入私有 HTTPS 根地址。')
                obj.update(private_https_root=root,approved_host=urlsplit(root).netloc)
            elif enabled:raise ctl.Refused('请先填写连接地址。')
            else:
                obj.pop('approved_host',None);obj.pop('private_https_root',None)
            if enabled and obj!=prev and not confirmed:raise ctl.Refused('请确认私有接入权限。')
        else:obj.update(interface=value or 'auto')
        if prev==obj:return
        check=dict(cfg)
        check[pid]=dict(obj,enabled=True) if pid==PHONE and value else obj
        try:ctl.validate(check)
        except PermissionError:raise ctl.Refused('网卡绑定权限不足。')
        except (KeyError,ValueError,TypeError,OSError):raise ctl.Refused('连接地址无效。' if pid==PHONE else '未找到可绑定的物理网卡。')
        cfg[pid]=obj
        ctl.atomic(ctl.CONF/(pid+'.json'),obj)
        ctl.atomic(MARK,cfg)
    subprocess.Popen([sys.executable,'-I',str(CLIENT/'connections.py')],stdin=subprocess.DEVNULL,
             stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,start_new_session=True)

def apply_once():
    with ctl.exclusive():
        if not MARK.exists():return True
        cfg=ctl.configs()
        s=ctl.status(probe=False)
        live=ctl.snapshot(s)
        if ctl.jsonfile(MARK)!=cfg or live==cfg:
            MARK.unlink()
            return True
        if not live or s.get('running_release')!=ctl.ROOT.name or s.get('host')!='active':return True
        ctl.validate(cfg)
        peer=connect(2)
        try:ctl.not_busy(lambda *args:peer)
        except ctl.Refused:return False
        if not peer.rpc('rez/mode',dict(action='maintenance')).get('ready'):return False
        try:
            start=time.monotonic()
            ctl.not_busy(lambda *args:peer)
            peer.verify_owner()
            if time.monotonic()-start>6:return False
            if ctl.configs()!=cfg:return False
            # Only one attempt. A failed unit is handled by the bounded user service.
            MARK.unlink()
            ctl.system('restart')
            return True
        finally:
            try:peer.rpc('rez/mode',dict(action='resume'))
            except Exception:pass

def worker():
    with (ctl.STATE/'connections-worker.lock').open('a') as f:
        try:fcntl.flock(f,fcntl.LOCK_EX|fcntl.LOCK_NB)
        except BlockingIOError:return
        for wait in (2,4,8,15,30,45,60,60,60,60,60,60):
            time.sleep(wait)
            if apply_once():break

def view():
    cfg=ctl.configs();status=ctl.status(probe=False);live=ctl.snapshot(status)
    plugin=runpy.run_path(str(ctl.ROOT/'plugins/direct-outbound/plugin.py'))
    nics=plugin['interfaces']()
    try:selected=plugin['resolve'](cfg[DIRECT].get('interface','auto'))
    except ValueError:selected=''
    evidence=ctl.direct_observation(status,live and live[DIRECT])
    owner={};configured=False;devices=[];grants=[];error=''
    if live and live[PHONE]['enabled']:
        try:
            owner=command('password-status');configured=owner['configured']
            grants=command('permissions')
        except Exception:error='设备状态暂时不可用。'
    return dict(cfg=cfg,live=live,nics=nics,selected=selected,evidence=evidence,devices=devices,
                owner=owner,nearby=ctl.nearby(status),grants=grants,configured=configured,error=error,pending=MARK.exists())
if __name__=='__main__':worker()
