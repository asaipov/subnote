"""Build on Apple Silicon using the installed native helpers, JRE and verified model files."""
from pathlib import Path
import subprocess as sp, shutil as sh, os, sys, plistlib, hashlib
root=Path(__file__).resolve().parent
app=Path(sys.argv[1]).absolute()
assert app.name=='Subnote.app' and not app.exists()
jre=Path(sys.argv[2]).absolute()
contents=app/'Contents'
res=contents/'Resources'
bin=res/'bin'
bin.mkdir(parents=True)
exe=contents/'MacOS'/'Subnote'
exe.parent.mkdir()
def run(*a):sp.run(a,check=True)
def copy(src,dst):
 sh.copy2(src,dst)
def sign(p):run('codesign','-f','-s','-',p)
run('clang','-Os',root/'native'/'Launcher.c','-o',exe)
sh.copytree(jre,contents/'runtime',symlinks=True)
for name in ['lib','licenses']:sh.copytree(root/name,res/name)
copy(root/'Subnote.jar',res)
copy(root/'native'/'Subnote.icns',res)
info=dict(CFBundleName="Subnote",CFBundleDisplayName="Subnote",CFBundleIdentifier="local.subnote.desktop",CFBundleExecutable="Subnote",
 CFBundleIconFile="Subnote.icns",CFBundleVersion="241",CFBundleShortVersionString="1.0",CFBundlePackageType="APPL",
 LSMinimumSystemVersion="27.0",NSHighResolutionCapable=True,NSAudioCaptureUsageDescription="Subnote распознаёт звук приложений локально, чтобы показать субтитры.")
(contents/'Info.plist').write_bytes(plistlib.dumps(info))
opt=Path('/opt/homebrew/opt')
def bundle(src):
 target=bin/src.name
 if target.exists():return
 copy(src,target);target.chmod(0o755)
 args=[]
 if src.suffix=='.dylib':args=['-id','@loader_path/'+src.name]
 for line in sp.check_output(['otool','-L',target],text=True).splitlines()[1:]:
  dep=line.strip().split(' (compatibility')[0]
  if dep.startswith(('/System/','/usr/lib/','@loader_path/','@rpath/libswift')):continue
  name=Path(dep).name
  if name==src.name:continue
  path=Path(dep) if dep.startswith('/') else next(opt/lib/'lib'/name for lib in ['ggml','whisper.cpp'] if (opt/lib/'lib'/name).exists())
  bundle(path)
  args+=['-change',dep,'@loader_path/'+name]
 if args:run('install_name_tool',*args,target)
 sign(target)
for name in ['SubnoteSpeech','SubnoteCapture','SubnoteBridge']:bundle(root/'bin'/'macos-arm64'/name)
opus=root/'bin/macos-arm64/SubnoteOpus'
model=root/'translation/ru'
if opus.is_file() or model.is_dir():
 for filename in ['SubnoteOpus','libctranslate2.4.dylib']:
  copy(opus.parent/filename,bin)
  sign(bin/filename)
 sh.copytree(model,res/'translation/ru')
 for filename in ['config.json','model.bin','shared_vocabulary.json','source.spm','target.spm']:
  if not (res/'translation/ru'/filename).is_file():raise ValueError('Missing OPUS-MT '+filename)
vad=root/'bin/macos-arm64/ggml-silero-v6.2.0.bin'
if vad.is_file():
 if hashlib.sha256(vad.read_bytes()).hexdigest()!='2aa269b785eeb53a82983a20501ddf7c1d9c48e33ab63a41391ac6c9f7fb6987':
  raise ValueError("Invalid Silero model")
 copy(vad,bin)
for backend in (opt/'ggml/libexec').glob('*.so'):bundle(backend)
os.environ.setdefault('SUBNOTE_NBEST_BUILD','1')
run(sys.executable,root/'nemotron.py',res)
if os.getenv('SUBNOTE_FP16'):
 source=Path(os.environ['SUBNOTE_FP16'])
 half=res/'nemotron/fp16'
 half.mkdir(exist_ok=True)
 for name in ['encoder.onnx','encoder.data','joiner.onnx','decoder.onnx']:
  copy(source/name,half)  # --check validates all four SHA-256 values before use
sign(exe)
run('codesign','--force','--deep','--sign','-',app)
run('codesign','--verify','--strict','--deep',app)
run(exe,'--check')
