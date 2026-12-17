"""Compare the native worker with matched 160 ms exports. Input PCM float32 mono 16k and adjacent .ref."""
import sys, subprocess as sp, json, time, struct, resource, hashlib
from pathlib import Path
from compare_transcript import distance, words
root,model,*samples=map(Path,sys.argv[1:])
suffix='.int8.onnx' if (model/'encoder.int8.onnx').exists() else '.onnx'
paths=[model/(name+suffix) for name in ['encoder','decoder','joiner']]
tokenfile=root/'nemotron/tokens.txt'
files=paths+([model/'encoder.data'] if (model/'encoder.data').exists() else [])
print(model,sum(f.stat().st_size for f in files),'bytes',flush=True)
start=time.monotonic()
with sp.Popen([root/'bin/SubnoteNemotron',*paths,tokenfile,'--beam4'],stdin=sp.PIPE,stdout=sp.PIPE) as p:
    def call(audio):
        p.stdin.write(struct.pack('<I',len(audio)//4)+audio);p.stdin.flush()
        header=p.stdout.read(4)
        if len(header)!=4:raise RuntimeError('worker exited '+str(p.wait()))
        size,=struct.unpack('<I',header)
        return p.stdout.read(size)
    if call(b'')!=b'ready':raise RuntimeError('not ready')
    print("ready",round(time.monotonic()-start,3),flush=True)
    for path in samples:
        data=path.read_bytes()
        assert len(data)%4==0 and len(data)>0
        start=time.monotonic()
        for i in range(0,len(data),5120):call(data[i:i+5120])
        hyp=json.loads(call(b''))['text']
        elapsed=time.monotonic()-start
        ref=words(path.with_suffix('.ref').read_text())
        print(path.name,len(data)/64000,'s','sha256',hashlib.sha256(data).hexdigest(),
              'ref',len(ref),'edits',distance(ref,words(hyp)),'compute',round(elapsed,3),
              'rtf',round(elapsed*64000/len(data),3),flush=True)
        print(hyp,flush=True)
print('child maxrss',resource.getrusage(resource.RUSAGE_CHILDREN).ru_maxrss)
