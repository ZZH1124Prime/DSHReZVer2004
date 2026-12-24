"""Optional DSH password enrollment on restricted native links and optional private HTTPS."""
from pathlib import Path
from urllib.parse import urlsplit
import ipaddress
import json
import re

def private_args(config: Path):
    if not config.exists():
        return []
    data = json.loads(config.read_text(encoding="utf-8"))
    if not isinstance(data, dict) or set(data) - {"enabled", "private_https_root", "approved_host", "links", "p2p"}:
        raise ValueError("Invalid private entry configuration")
    if data.get("enabled", False) is False:
        return []
    if data["enabled"] is not True:
        raise ValueError("enabled must be boolean")
    mode=data.get("links","https")
    if mode not in ("both","lan","bluetooth","https","all","relay"):raise ValueError("Unsupported transport")
    rendezvous=data.get("p2p","direct")
    if rendezvous not in ("direct","off") and (not isinstance(rendezvous,str) or len(rendezvous)>261 or
        not re.fullmatch(r'https://(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?[.])+[a-z]{2,63}',rendezvous)):
        raise ValueError("Invalid Iroh rendezvous origin")
    if mode=="relay":
        parsed=urlsplit(data["private_https_root"])
        name=parsed.hostname or ""
        if (not name or parsed.netloc!=data["approved_host"] or parsed.netloc!=name or
            data["private_https_root"]!="https://"+name or len(name)>253 or "." not in name or
            not re.fullmatch("[a-z]{2,63}",name.split(".")[-1]) or
            not all(re.fullmatch("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?",x) for x in name.split("."))):
            raise ValueError("A dedicated TLS relay hostname is required")
        return ["--public-url","https://nearby.home.arpa/","--trusted-host","nearby.home.arpa"]
    if mode not in ("https","all"):
        if "private_https_root" in data or "approved_host" in data:raise ValueError("Ambiguous authority")
        return ["--public-url","https://nearby.home.arpa/","--trusted-host","nearby.home.arpa"]
    url = data["private_https_root"]
    origin = urlsplit(url)
    host = origin.hostname or ""
    if origin.scheme != "https" or origin.username is not None or origin.password is not None or origin.fragment or origin.query or origin.path not in ("","/"):
        raise ValueError("A private HTTPS origin without credentials or extra parameters is required")
    if origin.netloc != data["approved_host"] or not host or origin.port == 0:
        raise ValueError("Host does not match the approved private ingress")
    try:
        ip = ipaddress.ip_address(host)
    except ValueError:
        if not (host.endswith((".ts.net", ".internal", ".home.arpa")) and all(re.fullmatch(r"[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?", part) for part in host.split("."))):
            raise ValueError("Use an approved private name or private IP")
    else:
        if not any(ip in ipaddress.ip_network(block) for block in ["10.0.0.0/8","172.16.0.0/12","192.168.0.0/16","100.64.0.0/10","fc00::/7"]):
            raise ValueError("A private address is required")
    # This only advertises the address and trusts its Host header. It never
    # publishes a listener or establishes that the upstream enforces access.
    return ["--public-url", "https://"+origin.netloc+"/", "--trusted-host", origin.netloc]

def configure(config, folder, plan):
    args = private_args(config)
    if args:
        mode=json.loads(config.read_text()).get('links','https')
        if mode=='relay':
            plan['env']['DSHREZ_RELAY']=json.loads(config.read_text())['private_https_root']
        if mode!='https':
            plan['env']['DSHREZ_LINKS']='both' if mode in ('all','relay') else mode
            if mode!='bluetooth':
                plan['env']['DSHREZ_P2P']=json.loads(config.read_text()).get('p2p','direct')
            plan['node'].extend(['--import',str(folder/'nearby.mjs')])
        plan['web'].extend(args)
        plan['env']['DSHREZ_PRIVATE_ORIGIN'] = args[1].rstrip('/').lower()
        if plan['env']['DSHREZ_PRIVATE_ORIGIN'].endswith(':443'):
            plan['env']['DSHREZ_PRIVATE_ORIGIN'] = plan['env']['DSHREZ_PRIVATE_ORIGIN'][:-4]
    else:
        plan['patches'].append(str(folder/'off.yml'))
