"""Resumable AMI replay. Use a separate TSV for each fixed app/profile."""
import argparse, hashlib, json, os, subprocess
from pathlib import Path

def digest(path):
    with path.open('rb') as f:
        return hashlib.file_digest(f,'sha256').hexdigest()

def fingerprint(a,j,files,options):
    r=j/'Resources'
    core=['Subnote.jar','bin/SubnoteNemotron','bin/libsherpa-onnx-c-api.dylib',
          'bin/libonnxruntime.dylib','nemotron/tokens.txt','nemotron/subnote-memory.conf']
    if a.vad:core+=['bin/SubnoteSpeech','bin/ggml-silero-v6.2.0.bin']
    if a.topics:core+=['nemotron/subnote.vocab']
    model=(['encoder.int8.onnx','decoder.int8.onnx','joiner.int8.onnx'] if a.int8 else
           ['fp16/encoder.onnx','fp16/encoder.data','fp16/decoder.onnx','fp16/joiner.onnx'])
    inputs={}
    for row in files:
        path=a.suite/row['file']
        if digest(path)!=row['sha256']:raise ValueError(path)
        if row['file'] in inputs:raise ValueError('Duplicate '+row['file'])
        inputs[row['file']]=[row['sha256'],digest(path.with_suffix('.ref'))]
    return dict(profile='INT8' if a.int8 else 'FP16',step_ms=160,options=options,
                app={name:digest(r/name) for name in core},
                weights={name:digest(r/'nemotron'/name) for name in model},
                audit=digest(a.classes/'StreamAudit.class'),inputs=inputs)

def run():
    p=argparse.ArgumentParser(description=__doc__)
    for name in ('app','classes','suite','output'):
        p.add_argument(name,type=Path)
    p.add_argument('--int8',action='store_true')
    flags=('vad','level','topics','dual')
    for flag in flags:p.add_argument('--'+flag,action='store_true')
    a=p.parse_args()
    options={flag:getattr(a,flag) for flag in flags}
    j=a.app/'Contents'
    manifest=json.loads((a.suite/'manifest.json').read_text())
    files=sorted(manifest,key=lambda x:(int(x['file'].split('_')[1].split('.')[0]),x['meeting'][-1],x['meeting']))
    stamp=a.output.with_suffix('.meta.json')
    signature=fingerprint(a,j,files,options)
    if a.output.exists() and a.output.stat().st_size:
        if not stamp.exists() or json.loads(stamp.read_text())!=signature:
            raise ValueError('Incompatible checkpoint. Choose a fresh output.')
    else:
        stamp.write_text(json.dumps(signature,indent=2))
    done=set()
    if a.output.exists():
        for line in a.output.read_text().splitlines(keepends=True):
            if line.count('\t')!=4 or not line.endswith('\n'):
                raise ValueError('Incomplete checkpoint')
            name=line.split('\t')[0]
            if name in done or name not in signature['inputs']:raise ValueError('Invalid checkpoint '+name)
            done.add(name)
    todo=[r for r in files if r['file'] not in done]
    if not todo:return
    cmd=[j/'runtime/bin/java','-Djava.awt.headless=true','-Xmx384m','-Dsubnote.context=true',
         '-Dsubnote.offline=true','-Dsubnote.half='+str(not a.int8).lower(),
         *['-Dsubnote.'+k+'='+str(v).lower() for k,v in options.items()],
         '-cp',os.pathsep.join(map(str,[j/'Resources/Subnote.jar',a.classes])),'StreamAudit']
    for row in todo:
        path=a.suite/row['file']
        cmd.append(path)
    with a.output.open('a',encoding='utf8') as out,subprocess.Popen(cmd,stdout=subprocess.PIPE,text=True,encoding='utf8') as job:
        try:
            for row in todo:
                line=job.stdout.readline()
                if not line.startswith(row['file']+'\t') or line.count('\t')!=4 or not line.endswith('\n'):
                    raise RuntimeError('Invalid output at '+row['file'])
                out.write(line)
                out.flush()
            if job.wait():raise RuntimeError('Replay failed')
        finally:
            if job.poll() is None:job.terminate()
if __name__=='__main__':run()
