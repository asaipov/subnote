from pathlib import Path
import numpy as np,pyarrow.parquet as pq,soundfile as sf
import hashlib,io,sys,tarfile,struct,zipfile,xml.etree.ElementTree as ET,re
from difflib import SequenceMatcher
w,q=map(Path,sys.argv[1:3])
def sha(b):return hashlib.sha256(b).hexdigest()
key=lambda s:sha(('subnote-en2/'+s).encode())
prev=[s.split('\t') for s in (w/'en.words').read_text().splitlines()]
used={s[1] for s in prev}
seen={s[3].casefold() for s in prev}
rows={}
for line in (w/'en_us.train').read_text().splitlines():
    f=line.split('\t')
    if f[0] not in used:rows.setdefault(f[0],f[2])
picks=[]
for i in sorted(rows,key=key):
    words=rows[i].split()
    if not 6<=len(words)<=26:continue
    tokens=[(j,t.strip('.,?!"„“()[]:;')) for j,t in enumerate(words)]
    eligible=[(j,t) for j,t in tokens if t.isalpha() and len(t)>=4 and t.casefold() not in seen]
    if not eligible:continue
    j,word=min(eligible,key=lambda v:key(i+'/'+str(v[0])))
    seen.add(word.casefold())
    picks.append('\t'.join(['EN',i,str(j),word,' '.join(words)]))
    if len(picks)==100:break
(q/'en.words').write_text('\n'.join(picks)+'\n')
def save(group,rows):
    folder=q/group;folder.mkdir(exist_ok=True)
    total=0
    with (folder/'en.ref').open('w') as f:
        for i,(ident,text,pcm) in enumerate(rows):
            name=group+str(i)+'.raw'
            (folder/name).write_bytes(pcm)
            print(name,i,ident,' '.join(text.split()),len(pcm)//4,sha(pcm),sep='\t',file=f)
            total+=len(pcm)/64000
    print(group,len(rows),total,flush=True)
rows=[r for r in pq.read_table(w/'ami4.parquet',filters=[('meeting_id','=','TS3004d')]).to_pylist()]
used={s for r in (w/'spoken/en.ref').read_text().splitlines() for s in r.split('\t')[2].split(',')}
batch=[]; raw=bytearray(); groups=[]
for r in sorted(rows,key=lambda a:(a['begin_time'],a['audio_id'])):
    assert r['audio_id'] not in used
    y,hz=sf.read(io.BytesIO(r['audio']['bytes']),dtype='float32')
    assert hz==16000 and y.ndim==1
    batch.append(r);raw.extend(y.astype('<f4').tobytes()+bytes(16000))
    if len(raw)>=340*64000:
        groups.append((','.join(a['audio_id'] for a in batch),' '.join(a['text'] for a in batch),bytes(raw)))
        raw.clear();batch=[]
        if len(groups)==2:break
save('meeting',groups)
used={r.split('\t')[1] for g in ['pilot','held'] for r in (w/g/'en.ref').read_text().splitlines()}
refs={r[1]:r for line in (w/'en_us.tsv').read_text().splitlines() if (r:=line.split('\t'))[0] not in used}
rec=[]
with tarfile.open(w/'en_us.tar.gz','r|gz') as f:
    for entry in f:
        name=Path(entry.name).name
        if name not in refs:continue
        row=refs[name]
        data=f.extractfile(entry).read()
        p=data.index(b'data')+8
        pcm=data[p:p+int.from_bytes(data[p-4:p],'little')]
        assert len(pcm)==int(row[5])*4
        rec.append((name,row[3],pcm))
save('read',sorted(rec))
