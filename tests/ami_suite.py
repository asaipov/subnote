"""Build offline AMI benchmarks from the four edinburghcstr/ami IHM test Parquet files.
Python dependencies are only required for QA: pyarrow, soundfile, numpy.
Each meeting uses separately recorded utterances in order, not an overlapping mix.
Reserve TS3003 speakers for validation. Never include these recordings with Subnote.
"""
import json, io, sys, hashlib
from pathlib import Path
import pyarrow.parquet as pq
import soundfile as sf
from compare_transcript import words

def build(source, dest):
    dest.mkdir(exist_ok=True,parents=True)
    metadata={}
    index=0
    for part in range(4):
        path=source/f'{part:04}.parquet'
        with pq.ParquetFile(path) as file:
            for batch in file.iter_batches(batch_size=64):
                for row in batch.to_pylist():
                    # Exclude every row used in the original three smoke tests.
                    old=index<100 or 6000<=index<6100 or 9500<=index<9600
                    index+=1
                    if old: continue
                    key=row['meeting_id']
                    if not (key.isalnum() and key.isascii()):raise ValueError(key)
                    data=row.pop('audio')['bytes']
                    if not data:raise ValueError(row['audio_id'])
                    metadata.setdefault(key,[]).append((row,data))
    if index!=12643:raise ValueError('Dataset changed')
    manifest=[]
    for key in sorted(metadata, reverse=True):
        rows=sorted(metadata.pop(key),key=lambda r:r[0]['begin_time'])
        i=0
        while i<len(rows):
            clip=dest/f'{key}_{i:04}.pcm'
            ref=[];samples=0;people=set()
            with clip.open('wb') as out:
                while i<len(rows) and samples<16000*360:
                    row,audio=rows[i];i+=1
                    y,sr=sf.read(io.BytesIO(audio),dtype='float32')
                    if sr!=16000 or y.ndim!=1: raise ValueError(row['audio_id'])
                    out.write(y.astype('<f4',copy=False).tobytes());out.write(bytes(16000))
                    samples+=len(y)+4000
                    ref.append(row['text']);people.add(row['speaker_id'])
            transcript=' '.join(ref)
            clip.with_suffix('.ref').write_text(transcript,encoding='utf8')
            manifest.append(dict(file=clip.name,meeting=key,speakers=sorted(people),
                seconds=samples/16000,speech_clip_seconds=samples/16000-.25*len(ref),words=len(words(transcript)),
                utterances=len(ref),sha256=hashlib.sha256(clip.read_bytes()).hexdigest()))
            print(clip.name,samples/16000,len(words(transcript)),flush=True)
    (dest/'manifest.json').write_text(json.dumps(manifest,indent=2))
if __name__=='__main__':build(*map(Path,sys.argv[1:]))
