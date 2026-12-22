"""Bundle only the portable Windows tree. Run from Portable with Python 3.11+."""
from pathlib import Path
import argparse
import hashlib
import os
import shutil
import struct
import subprocess
import tempfile
import zipfile

BASE = ('https://huggingface.co/NothingSoftware/opus-mt-tc-big-en-zle-ct2-int8/'
        'resolve/60e35c8d683875ff7ead041d6b9c2ef69237e4e7/')
MODEL = {
    'config.json': '72901fbd8abd89fb5cf4a388f26fc681f5c4c58a1e1a88b30b879f107270e7ee',
    'model.bin': 'fbd24e6fdfa27fb69d4bbce7968eccef693b7a6249ec09733269e96cf2d1a319',
    'shared_vocabulary.json': '558fb7414f75540fc3e9f272dac90cb85272083014978e5a8f81c7e35ae2a49b',
    'source.spm': '3612abfe04bf08344ba91115f0e15e228a7a15a621ea856bfd548097dbaeb43c',
    'target.spm': '22940e744b3a9fd166a04880938fb61f7dfa8ba4b5d2d3f6371a6c4ba8f3b019',
}
WORKERS = ['SubnoteSpeech', 'SubnoteNemotron', 'SubnoteOpus', 'SubnoteCapture']

def digest(file):
    with file.open('rb') as f:
        return hashlib.file_digest(f, 'sha256').hexdigest()

def stage_model(app):
    folder = app/'translation/ru'
    folder.mkdir(parents=True, exist_ok=True)
    for name, sha in MODEL.items():
        dest = folder/name
        if dest.exists() and digest(dest) == sha:
            continue
        with tempfile.TemporaryDirectory(dir=folder) as temp:
            path = Path(temp)/name
            cache = Path('translation/ru')/name
            if cache.exists() and digest(cache) == sha:
                shutil.copyfile(cache, path)
            else:
                subprocess.run(['curl', '-fsSL', '--retry', '3', BASE+name, '-o', path], check=True)
            if digest(path) != sha:
                raise ValueError(f'OPUS checksum failed for {name}')
            path.replace(dest)

def check_pe(path, gui=False):
    with path.open('rb') as f:
        if f.read(2) != b'MZ':
            raise ValueError(path)
        f.seek(60)
        header, = struct.unpack('<I', f.read(4))
        f.seek(header)
        if f.read(6) != b'PE\0\0\x64\x86':
            raise ValueError(f'Expected an x64 executable at {path}')
        f.seek(header+24+68)
        if gui and f.read(2) != b'\x02\x00':
            raise ValueError(f'Expected a GUI launcher at {path}')

def check(root):
    app = root/'app'
    check_pe(root/'Subnote.exe', gui=True)
    for exe in ['java.exe','javaw.exe']:
        check_pe(root/'runtime/bin'/exe)
    for worker in WORKERS:
        check_pe(app/'bin'/(worker+'.exe'))
    for lib in ['sherpa-onnx-c-api.dll','onnxruntime.dll']:
        check_pe(app/'bin'/lib)
    for name in ['Subnote.jar', 'lib/sqlite.jar', 'bin/ggml-silero-v6.2.0.bin',
                 'licenses/translation/Models.txt', 'nemotron/encoder.int8.onnx',
                 'nemotron/decoder.int8.onnx', 'nemotron/joiner.int8.onnx',
                 'nemotron/tokens.txt', 'nemotron/subnote.vocab']:
        if not (app/name).stat().st_size:
            raise ValueError(name)
    for name, sha in MODEL.items():
        if digest(app/'translation/ru'/name) != sha:
            raise ValueError(name)
    if os.name == 'nt':
        result = subprocess.run([root/'runtime/bin/java.exe','-Dfile.encoding=UTF-8',
                                 '-jar','Subnote.jar','--check'], cwd=app,
                                stdout=subprocess.PIPE, timeout=120, check=True)
        for marker in (b'Nemotron INT8 streaming OK', b'Silero streaming OK', b'OPUS-MT EN'):
            if marker not in result.stdout:
                raise ValueError(result.stdout)
        print('Nemotron, Silero and OPUS smoke checks passed')

def package(root, archive):
    root = root.resolve()
    check(root)
    if archive.resolve().is_relative_to(root):
        raise ValueError('Place the archive outside the app folder')
    shutil.copyfile('native/windows-build/Check.cmd',root/'Check.cmd')
    files = []
    for path in sorted(root.rglob('*')):
        if path.is_symlink() or path.suffix.lower() in {'.db','.sqlite','.log','.pcm','.wav','.dylib','.so','.key','.pem'}:
            raise ValueError(f'Unexpected file {path}')
        if path.is_file() and path.name != '.DS_Store':
            files.append(path)
    with tempfile.TemporaryDirectory(dir=archive.parent) as tmp:
        target = Path(tmp)/'bundle.zip'
        with zipfile.ZipFile(target,'w',zipfile.ZIP_DEFLATED,compresslevel=6) as z:
            for path in files:
                z.write(path, 'Subnote/'+path.relative_to(root).as_posix())
        with zipfile.ZipFile(target) as z:
            bad = z.testzip()
            if bad is not None:
                raise ValueError(bad)
        target.replace(archive)
    archive.with_name(archive.name+'.sha256').write_text(digest(archive)+'  '+archive.name+'\n')
    print(len(files),'files,',sum(p.stat().st_size for p in files),'bytes unpacked,',archive.stat().st_size,'bytes ZIP')

if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('root', type=Path, help='Subnote directory with app and runtime')
    parser.add_argument('--zip', type=Path)
    args = parser.parse_args()
    stage_model(args.root/'app')
    if args.zip:
        package(args.root,args.zip)
    else:
        check(args.root.resolve())
