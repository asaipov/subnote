"""Measure one SubnoteNemotron helper's own footprint on macOS, excluding startup.
Usage: python3 memory_macos.py Subnote.app sherpa_onnx/include recording.pcm
The test copy samples itself. The application and its models are never modified.
"""
import argparse
import os
import json
from pathlib import Path
import statistics
import struct
import subprocess as sp
import tempfile
import time

SAMPLER=r"""
#include <mach/mach.h>
#include <stdio.h>
#include <pthread.h>
#include <unistd.h>
#include <stdatomic.h>
static atomic_int measuring;
static void *sample_memory(void *ignored) {
    (void)ignored;
    while(atomic_load(&measuring)){
        task_vm_info_data_t vm={0};
        mach_msg_type_number_t n=TASK_VM_INFO_COUNT;
        if(task_info(mach_task_self(),TASK_VM_INFO,(task_info_t)&vm,&n)==KERN_SUCCESS)
            fprintf(stderr,"MEM %llu %llu\n",(unsigned long long)vm.phys_footprint,
                    (unsigned long long)vm.resident_size);
        usleep(100000);
    }
    return NULL;
}
"""
def compile_test(directory,includes,lib):
    src=(Path(__file__).resolve().parents[1]/'native/nemotron.c').read_text()
    start='    while(!status && fread(&count,4,1,stdin)==1){'
    stop='        if(!count)memset(pcm,0,sizeof(pcm));'
    if src.count(start)!=1 or src.count(stop)!=1:raise RuntimeError('Worker protocol changed')
    src=SAMPLER+src.replace(start,'''    pthread_t sampler;
    atomic_store(&measuring,1);
    if(pthread_create(&sampler,NULL,sample_memory,NULL))return 20;
'''+start).replace(stop,'''        if(!count){
            atomic_store(&measuring,0);
            pthread_join(sampler,NULL);
            memset(pcm,0,sizeof(pcm));
        }''')
    source=directory/'sample.c'
    source.write_text(src)
    path=directory/'SubnoteMemoryTest'
    sp.run(['clang','-std=c11','-O2','-I',includes,source,'-L',lib,'-lsherpa-onnx-c-api',
            '-Wl,-rpath,'+str(lib),'-o',path],check=True)
    return path

def measure(binary,model,pcm,profile,low_memory=False):
    half=profile.startswith('fp16')
    root=model/'fp16' if half else model
    encoder='encoder'
    models=[root/(name+('.onnx' if half else '.int8.onnx')) for name in (encoder,'decoder','joiner')]
    env=os.environ.copy()
    env.pop('SUBNOTE_LOW_MEMORY',None)
    if low_memory:
        if not (model/'subnote-memory.conf').is_file():raise RuntimeError('Missing config')
        env['SUBNOTE_LOW_MEMORY']='1'
    with tempfile.TemporaryFile() as logs,sp.Popen([binary,*models,model/'tokens.txt','--beam4'],
            stdin=sp.PIPE,stdout=sp.PIPE,stderr=logs,cwd=model,env=env) as worker:
        def exchange(data):
            worker.stdin.write(struct.pack('<I',len(data)//4)+data)
            worker.stdin.flush()
            head=worker.stdout.read(4)
            if len(head)!=4:
                logs.seek(0)
                raise RuntimeError(logs.read(1024))
            return worker.stdout.read(struct.unpack('<I',head)[0])
        if exchange(b'')!=b'ready':raise RuntimeError('Worker not ready')
        started=time.monotonic()
        for i in range(0,len(pcm),5120):
            for j,k in ([(0,1920),(1920,5120)] if half else [(0,5120)]):
                block=pcm[i+j:i+k]
                if not block:continue
                time.sleep(max(0,(i+j+len(block))/64000-(time.monotonic()-started)))
                exchange(block)
        elapsed=time.monotonic()-started
        if not json.loads(exchange(b''))['text'].strip():raise RuntimeError('Empty transcription')
        worker.stdin.close()
        if worker.wait(timeout=15)!=0:raise RuntimeError('Worker failed')
        logs.seek(0)
        rows=[list(map(int,l.split()[1:])) for l in logs if l.startswith(b'MEM ')]
        if len(rows)<elapsed*5:raise RuntimeError('Too few memory samples')
        def stats(i):
            values=[r[i] for r in rows]
            return dict(mean=round(statistics.mean(values)),min=min(values),max=max(values))
        print(json.dumps(dict(profile=profile,samples=len(rows),seconds=round(elapsed,2),
                              footprint=stats(0),resident=stats(1))),flush=True)
if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    for name in ('app','include','pcm'):p.add_argument(name,type=Path)
    p.add_argument('--low-memory',action='store_true')
    p.add_argument('--seconds',type=int)
    args=p.parse_args()
    resources=args.app.resolve()/'Contents/Resources'
    audio=args.pcm.read_bytes()
    if args.seconds:audio=audio[:args.seconds*64000]
    if not audio or len(audio)%4:raise ValueError('Expected float32 mono 16 kHz')
    with tempfile.TemporaryDirectory() as d:
        path=compile_test(Path(d),args.include,resources/'bin')
        for label in ('int8-160','fp16-160'):
            measure(path,resources/'nemotron',audio,label,args.low_memory)
