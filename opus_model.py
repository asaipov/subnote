"""Stage the pinned English to Russian OPUS model for desktop packaging."""
from pathlib import Path
import hashlib
import shutil
import subprocess
import sys
import tempfile

BASE = ('https://huggingface.co/NothingSoftware/opus-mt-tc-big-en-zle-ct2-int8/'
        'resolve/60e35c8d683875ff7ead041d6b9c2ef69237e4e7/')
MODEL = {
    'config.json': '72901fbd8abd89fb5cf4a388f26fc681f5c4c58a1e1a88b30b879f107270e7ee',
    'model.bin': 'fbd24e6fdfa27fb69d4bbce7968eccef693b7a6249ec09733269e96cf2d1a319',
    'shared_vocabulary.json': '558fb7414f75540fc3e9f272dac90cb85272083014978e5a8f81c7e35ae2a49b',
    'source.spm': '3612abfe04bf08344ba91115f0e15e228a7a15a621ea856bfd548097dbaeb43c',
    'target.spm': '22940e744b3a9fd166a04880938fb61f7dfa8ba4b5d2d3f6371a6c4ba8f3b019',
}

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

if __name__ == '__main__':
    stage_model(Path(sys.argv[1]))
