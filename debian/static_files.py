"""Coalesce immutable assets only in a freshly prepared dpkg payload."""
import os, stat, sys
from pathlib import Path

base=Path(sys.argv[1]).resolve(strict=True)
assert base.name=='payload' and base.parents[3].name.startswith('ubuntu-root.')
assert base.parents[4]==Path(__file__).resolve().parents[1]/'build'
seen={}
count=total=0
for line in (base/'manifest.sha256').read_text().splitlines():
    digest,relative=line.split('  ',1)
    if not relative.startswith(('./node_modules/','./licenses/','./brand/')):continue
    file=base/relative
    if not (file.name.endswith(('.png','.jpg','.gif','.webp','.svg','.ico','.woff','.woff2','.ttf','.md','.txt','.d.ts','.d.mts','.d.cts'))
            or file.name in ('LICENSE','NOTICE','COPYING')):continue
    info=file.lstat()
    if not stat.S_ISREG(info.st_mode) or info.st_mode&0o111:continue
    assert file.resolve()==file and base in file.parents
    first=seen.setdefault((digest,info.st_mode,info.st_size),file)
    if file.samefile(first):continue
    assert file.read_bytes()==first.read_bytes()
    total+=info.st_blocks*512
    count+=1
    file.unlink()
    os.link(first,file)
print('Identical static assets:',count,'bytes of duplicate disk blocks:',total)
