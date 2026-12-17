"""Build-time only. Pin the runtime wheel and extract only four verified model files."""
from pathlib import Path
import os, tarfile, zipfile, shutil, sys, hashlib, subprocess, tempfile
ROOT=Path(__file__).resolve().parent
NAME='sherpa-onnx-nemotron-speech-streaming-en-0.6b-160ms-int8-2026-04-25'
URL='https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/'+NAME+'.tar.bz2'
SUM='0ae73a41cd51599dc7cac9ac083d9d35de53d762ca45923505fde47a3751814b'
WHEELS={
    'macosx_11_0_arm64':'e5ee190b0ec1ffb00b8bacb1b4b3aed1ad6ae4d4d16b9a4f245244cfe9c18e4a',
    'macosx_10_15_x86_64':'aa987e6d3bc75b09608cb15b77d6310f5ca68e20c0ed0fd47cf973b1b3f852ca',
    'manylinux2014_x86_64':'085a997fd0d12f1b0dcc98c72dfeed8127be31d88399fb28122c524cb4585698',
    'win_amd64':'c4ae7a06bedc35b52f1278c2dbddd5d33758ae0573a11357bcf87577c8502574'}
def run(*args):
    subprocess.run(args,check=True)
def verify(path,digest):
    with path.open('rb') as f:
        if hashlib.file_digest(f,'sha256').hexdigest()!=digest:
            raise ValueError(f'Checksum failed for {path.name}')
def stage(out,archive):
    verify(archive,SUM)
    model=out/'nemotron'
    model.mkdir(exist_ok=True,parents=True)
    shutil.copy2(ROOT/'native/nemotron-build/subnote-memory.conf',model)
    names={'encoder.int8.onnx','decoder.int8.onnx','joiner.int8.onnx','tokens.txt'}
    with tarfile.open(archive,mode='r|bz2') as source:
        for member in source:
            name=Path(member.name).name
            if name in names and member.isfile():
                with source.extractfile(member) as f, (model/name).open('wb') as dest:
                    shutil.copyfileobj(f,dest)
                names.remove(name)
    if names:raise ValueError(f'Missing {names}')
    vocab=''.join(f'{t.split()[0]}\t-{i}\n' for i,t in enumerate((model/'tokens.txt').read_text(encoding="utf-8").splitlines()) if t.strip())
    (model/'subnote.vocab').write_bytes(vocab.encode('utf-8'))
def build(out,cache):
    cache.mkdir(exist_ok=True,parents=True)
    run(sys.executable,'-m','pip','download','--no-deps','--only-binary=:all:','--dest',cache,'sherpa-onnx-core==2.0.4')
    wheel,=cache.glob('sherpa_onnx_core-2.0.4-*.whl')
    verify(wheel,WHEELS[wheel.stem.split('-')[-1]])
    with zipfile.ZipFile(wheel) as z:z.extractall(cache/'kit')
    run('cmake','-S',ROOT/'native/nemotron-build','-B',cache/'build','-DSHERPA_ROOT='+(cache/'kit/sherpa_onnx').as_posix(),'-DCMAKE_BUILD_TYPE=Release')
    run('cmake','--build',cache/'build','--config','Release')
    run('cmake','--install',cache/'build','--config','Release','--prefix',out)
    archive=cache/(NAME+'.tar.bz2')
    if not archive.exists():
        run('curl','-fsSL','--retry','3',URL,'-o',archive)
    stage(out,archive)
    # The stock C API only exposes a single hypothesis. Never advertise
    # reranking on a package built without the patched backend.
    marker=out/'nemotron/nbest-v1'
    marker.unlink(missing_ok=True)
    if os.getenv('SUBNOTE_NBEST_BUILD')=='1':
        run(sys.executable,ROOT/'native/nemotron-build/build_nbest.py',cache)
        name={'darwin':'libsherpa-onnx-c-api.dylib','win32':'sherpa-onnx-c-api.dll'}.get(sys.platform,'libsherpa-onnx-c-api.so')
        candidates=list((cache/'nbest-build').rglob(name))
        if len(candidates)!=1:raise RuntimeError('Expected one patched library: '+str(candidates))
        lib=out/'bin'/name
        shutil.copy2(candidates[0],lib)
        if sys.platform=='darwin':
            paths=subprocess.check_output(['otool','-l',lib],text=True).split('cmd LC_RPATH')[1:]
            for item in paths:
                value=item.split('path ',1)[1].split(' (offset',1)[0]
                if value.startswith('/'):run('install_name_tool','-delete_rpath',value,lib)
        marker.touch()
    if sys.platform=='darwin':
        for name in ['libonnxruntime.dylib','libsherpa-onnx-c-api.dylib','SubnoteNemotron']:
            run('codesign','--force','--sign','-',out/'bin'/name)
if __name__=='__main__':
    build(Path(sys.argv[1]).resolve(),(ROOT/'build/nemotron').resolve())
