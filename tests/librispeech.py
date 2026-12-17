"""Generate repeatable native streaming traces from a local LibriSpeech test-clean tarball.
No live capture. python3 librispeech.py ARCHIVE WORKER MODEL_DIR OUTPUT FFMPEG [workers]
"""
from pathlib import Path
import concurrent.futures as cf
import subprocess as sp
import sys,hashlib,tarfile,struct,random,json,time,gzip,collections,re

def prepare(archive,root):
    with archive.open('rb') as src:
        assert hashlib.file_digest(src,'md5').hexdigest()=='32fa31d27d2e1cad72775fee3f4849a9'
    refs={}
    with tarfile.open(archive,mode='r:gz') as f:
        for member in f:
            if not member.isfile():continue
            base=Path(member.name).name
            if re.fullmatch(r'[0-9-]+\.flac',base):
                (root/base).write_bytes(f.extractfile(member).read())
            elif base.endswith('.trans.txt'):
                for line in f.extractfile(member).read().decode().splitlines():
                    key,text=line.split(' ',1)
                    if re.fullmatch(r'[0-9-]+',key):refs[key]=text
    groups=collections.defaultdict(list)
    for k in sorted(refs):
        if k.split('-')[0] in ('1089','121','1221'):continue
        groups[k.split('-')[0]].append(k)
    rng=random.Random(1700)
    for ids in groups.values():rng.shuffle(ids)
    selected={};total=0
    while total<3600*16000:
        for ids in groups.values():
            if not ids:continue
            key=ids.pop()
            data=(root/(key+'.flac')).read_bytes()
            assert data[:4]==b'fLaC'
            frames=int.from_bytes(data[18:26],'big')&((1<<36)-1)
            if frames<3*16000 or frames>20*16000:continue
            selected[key]=refs[key]
            total+=frames
            if total>=3600*16000:break
        if not any(groups.values()):raise RuntimeError('Insufficient audio')
    (root/'reference.json').write_text(json.dumps(selected))
    print(len(selected),'clips',len(groups),'speakers',total/16000,'seconds',flush=True)
    return list(selected)

def process(keys):
    p=sp.Popen([worker,*[model/name for name in ('encoder.int8.onnx','decoder.int8.onnx','joiner.int8.onnx','tokens.txt')]],stdin=sp.PIPE,stdout=sp.PIPE)
    def read():
        size=struct.unpack('<I',p.stdout.read(4))[0]
        if size>1048576:raise RuntimeError('bad length')
        return p.stdout.read(size)
    try:
        assert read()==b'ready'
        for key in keys:
            dest=root/(key+'.json.gz')
            if dest.is_file():continue
            data=sp.check_output([ffmpeg,'-loglevel','error','-i',root/(key+'.flac'),'-ar','16000','-ac','1','-f','f32le','-'])
            events=[];clock=0
            for i in [*range(0,len(data),5120),len(data)]:
                chunk=data[i:i+5120]
                start=time.monotonic()
                p.stdin.write(struct.pack('<I',len(chunk)//4)+chunk);p.stdin.flush()
                reply=read()
                clock=max(clock,(i+len(chunk))/64)+(time.monotonic()-start)*1000
                if reply:events.append([round(clock),(i+len(chunk))//4,not chunk,reply.decode()])
            assert events[-1][2]
            tmp=dest.with_suffix('.tmp')
            with gzip.open(tmp,'wt') as out:json.dump(events,out)
            tmp.replace(dest)
    finally:
        p.stdin.close();p.wait(timeout=10)
if __name__=='__main__':
    archive,worker,model,root,ffmpeg=map(Path,sys.argv[1:6])
    parallel=int(sys.argv[6]) if len(sys.argv)>6 else 3
    root.mkdir(exist_ok=True,parents=True)
    keys=prepare(archive,root)
    with cf.ThreadPoolExecutor(parallel) as pool:
        list(pool.map(process,[keys[i::parallel] for i in range(parallel)]))
    print('complete',flush=True)
