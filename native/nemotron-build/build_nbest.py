"""Rebuild just the C API from pinned upstream sources. Usage: build_nbest.py CACHE_DIRECTORY"""
from pathlib import Path
import subprocess as sp
import sys,hashlib,tarfile,os
root=Path(__file__).resolve().parent
cache=Path(sys.argv[1]).resolve()
cache.mkdir(parents=True,exist_ok=True)
archive=cache/'sherpa.tgz'
src=cache/'sherpa-onnx-2.0.4'
if not archive.exists():
    sp.run(['curl','-fsSL','--retry','2','https://codeload.github.com/k2-fsa/sherpa-onnx/tar.gz/refs/tags/v2.0.4','-o',archive],check=True)
if hashlib.sha256(archive.read_bytes()).hexdigest()!='f3688e5c97c6f2bf8cfd2bcfb4740005373a281054663162c52b026eebca2de1':
    raise ValueError('sherpa-onnx source checksum mismatch')
if not src.exists():
    with tarfile.open(archive) as tar:tar.extractall(cache,filter='data')
sp.run([sys.executable,root/'patch_sherpa.py',src],check=True)
build=cache/'nbest-build'
options=['-DSHERPA_ONNX_'+name+'=OFF' for name in ('ENABLE_TTS','ENABLE_BINARY','ENABLE_WEBSOCKET',
        'ENABLE_PORTAUDIO','ENABLE_SPEAKER_DIARIZATION','BUILD_C_API_EXAMPLES')]
if sys.platform=='darwin':options.append('-DCMAKE_OSX_DEPLOYMENT_TARGET=15.0')
sp.run(['cmake','-S',src,'-B',build,'-DCMAKE_BUILD_TYPE=Release','-DBUILD_SHARED_LIBS=ON',
        '-DSHERPA_ONNX_ENABLE_C_API=ON','-DCMAKE_INTERPROCEDURAL_OPTIMIZATION=OFF',*options],check=True)
sp.run(['cmake','--build',build,'--config','Release','--target','sherpa-onnx-c-api','-j','4'],check=True)
