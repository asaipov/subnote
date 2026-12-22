"""Reproduce the two AMI fixture streams from validation shard zero."""
from pathlib import Path
import sys,io,hashlib
import pyarrow.parquet as pq
import soundfile as sf

stage=Path(sys.argv[1])
table=pq.ParquetFile(stage/'read.parquet')
rows=[]
samples=0
for i in range(3):
    for row in table.read_row_group(i).to_pylist():
        x,sr=sf.read(io.BytesIO(row['audio']['bytes']),dtype='float32')
        assert sr==16000 and x.ndim==1
        rows.append((row,x.astype('<f4').tobytes()+bytes(16000)))
        samples+=len(x)+4000
    if samples>=16000*660:break
rows.sort(key=lambda t:(t[0]['meeting_id'],t[0]['begin_time']))
for k in range(2):
    buf=bytearray()
    ids=[]
    while len(buf)<64000*320:
        item,raw=rows.pop(0)
        assert item['meeting_id']=='ES2011a'
        buf.extend(raw)
        ids.append(item['audio_id'])
    print(k,len(buf),hashlib.sha256(buf).hexdigest())
    (stage/f'ami{k}.raw').write_bytes(buf)
    (stage/f'ami{k}.ids').write_text('\n'.join(ids))
