"""Private, independent conversation checks. No transcript is sent to ASR."""
from pathlib import Path
import hashlib, io, re, sys
import numpy as np
import pyarrow.parquet as pq
import soundfile as sf

root=Path(sys.argv[1])
dest=root/'spoken'
dest.mkdir(exist_ok=True)
def digest(b):
    return hashlib.sha256(b).hexdigest()

def audio(row):
    x,hz=sf.read(io.BytesIO(row['audio']['bytes']),dtype='float32')
    assert x.ndim==1
    if hz==32000:
        t=np.arange(-64,65)
        fir=np.sinc(.47*t)*np.hamming(len(t))
        x=np.convolve(x,fir/fir.sum(),mode="same")[::2]
    else:
        assert hz==16000
    return np.concatenate((x,np.zeros(4000))).astype('<f4')

def clips(lang):
    path=root/('ami4.parquet' if lang=='en' else 'de-spoken.parquet')
    print(lang,digest(path.read_bytes()))
    table=pq.ParquetFile(path)
    if lang=='de':
        rows=table.read_row_group(0).to_pylist()
        for row in sorted(rows,key=lambda x:digest(x['audio']['path'].encode())):
            yield row['audio']['path'],row['sentence'],audio(row)
        return
    rows=[]
    for group in range(table.num_row_groups):
        rows.extend(r for r in table.read_row_group(group).to_pylist() if r['meeting_id']!='ES2011a')
    batch=[]
    size=0
    for row in sorted(rows,key=lambda x:(x['meeting_id'],x['begin_time'],x['audio_id'])):
        x=audio(row)
        batch.append((row['audio_id'],row['text'],x))
        size+=len(x)
        if size>=320000:
            yield ','.join(r[0] for r in batch),' '.join(r[1] for r in batch),np.concatenate([r[2] for r in batch])
            size=0
            batch=[]

for lang in sys.argv[2:] or ['en']:
    total=0
    with (dest/(lang+'.ref')).open('w') as f:
        for i,(ident,text,pcm) in enumerate(clips(lang)):
            name=lang+str(i)+'.raw'
            data=pcm.tobytes()
            (dest/name).write_bytes(data)
            print(name,i,ident,' '.join(text.split()),len(pcm),digest(data),sep='\t',file=f)
            total+=len(pcm)
            if total>=1800*16000:break
        print(lang,i+1,total/16000)
