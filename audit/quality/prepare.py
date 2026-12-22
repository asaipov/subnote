"""Freeze disjoint FLEURS dev prompts across languages, before decoding.
Input is the public dev.tsv renamed <locale>.tsv and audio/dev.tar.gz
renamed <locale>.tar.gz. No model predictions or phrase filtering.
"""
from pathlib import Path
import hashlib,sys,tarfile,struct,collections
h=lambda b:hashlib.sha256(b).hexdigest()
expected={'ko_kr':'496edcb5323e75b4a2830f5b5623684a0baf86d3728101853fd4fe503372157c',
          'de_de':'72cac13bbddbddf674d8102a9e7b90a3b1db5d777ed92e88eccc5ae69cb8fc9d',
          'en_us':'2658fda72f199e12676ecac9415094667a4e14e149b146e568ea00b2a2f0954c'}
def freeze(root,l):
    code=l[:2]
    archive=root/(l+'.tar.gz')
    if not archive.exists():
        with archive.with_suffix('.partial').open('wb') as out:
            for path in sorted(root.glob(l+'.part[0-9]*')):out.write(path.read_bytes())
        archive.with_suffix('.partial').replace(archive)
    if h(archive.read_bytes())!=expected[l]:raise ValueError('Check archive '+l)
    refs=[line.split('\t') for line in (root/(l+'.tsv')).read_text().splitlines() if line.strip()]
    names={}
    for group,duration in [('pilot',90),('held',1800)]:
        path=root/group
        path.mkdir(exist_ok=True)
        seen=collections.Counter()
        rows=[]
        for r in sorted(refs,key=lambda r:h(('subnote-dev-v1/'+r[1]).encode())):
            if (int(h(('group/'+r[0]).encode()),16)%6==0)!=(group=='pilot'):continue
            rows.append((seen[r[0]],r))
            seen[r[0]]+=1
        total=0
        for _,r in sorted(rows,key=lambda t:t[0]):
            if total>=duration*16000:break
            names[r[1]]=(group,r)
            total+=int(r[5])
        if total<duration*16000:raise ValueError((l,group,total/16000))
    byfile={}
    with tarfile.open(archive,'r|gz') as f:
        for entry in f:
            name=Path(entry.name).name
            if name not in names:continue
            group,r=names[name]
            wave=f.extractfile(entry).read()
            if struct.unpack_from('<HHI',wave,20)!=(3,1,16000):raise ValueError(name)
            p=wave.index(b'data')+8
            raw=wave[p:p+int.from_bytes(wave[p-4:p],'little')]
            if len(raw)!=int(r[5])*4:raise ValueError(name)
            file=code+Path(name).stem+'.raw'
            (root/group/file).write_bytes(raw)
            byfile[name]='\t'.join([file,r[0],name,r[3],r[5],h(raw)])
    for group in ('pilot','held'):
        values=[byfile[n] for n,(g,r) in names.items() if g==group]
        (root/group/(code+'.ref')).write_text('\n'.join(values)+'\n')
        print(l,group,len(values),len({x.split('\t')[1] for x in values}),sum(int(x.split('\t')[4]) for x in values)/16000,flush=True)
if __name__=='__main__':
    for l in sys.argv[2:] or expected:freeze(Path(sys.argv[1]),l)
