"""One local clip, three exports. Full utterance and acoustic paths, no UI."""
from pathlib import Path
import sys, subprocess as sp, json, os, struct, time, hashlib
from compare_transcript import words,distance
root,model,pcm=map(lambda arg:Path(arg).resolve(),sys.argv[1:])
r=root/'Contents/Resources'
ref=words(pcm.with_suffix('.ref').read_text())
raw=pcm.read_bytes()
for m,label in [(r/'nemotron','original-int8'),(model,'3.5-int8'),(r/'nemotron/fp16','original-fp16')]:
    ext='.onnx' if label.endswith('fp16') else '.int8.onnx'
    env=dict(os.environ,SUBNOTE_LOW_MEMORY='1',SUBNOTE_NBEST='1')
    if m==model:env['SUBNOTE_NEMO_LANGUAGE']='en'
    cmd=[r/'bin/SubnoteNemotron',*[m/(n+ext) for n in ('encoder','decoder','joiner')],
         (m if ext=='.int8.onnx' else m.parent)/'tokens.txt','--beam4']
    with sp.Popen(cmd,stdin=sp.PIPE,stdout=sp.PIPE,cwd=r/'nemotron',env=env) as p:
        def send(b):
            p.stdin.write(struct.pack('<I',len(b)//4)+b);p.stdin.flush()
            size,=struct.unpack('<I',p.stdout.read(4))
            return p.stdout.read(size)
        assert send(b'')==b'ready'
        start=time.monotonic();n=0;updates=0
        for i in range(0,len(raw),5120):
            line=send(raw[i:i+5120])
            if line:
                row=json.loads(line);updates+=1
                n+=len(row.get('nbest',[]))
        result=json.loads(send(b''))['text']
        print(label,len(ref),distance(ref,words(result)),round(time.monotonic()-start,2),'s',updates,'updates',n,'alternatives',flush=True)
        print(result,flush=True)
