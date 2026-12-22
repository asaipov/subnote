import os,struct,subprocess,json,time,sys
from pathlib import Path
root=Path(__file__).parent.resolve()
res=Path(sys.argv[1])
folder=Path(sys.argv[2])/'Library/Application Support/Subnote/languages/nemotron-3.5-160'
def read(p):
 head=p.stdout.read(4)
 if len(head)!=4: raise RuntimeError('No worker reply')
 return p.stdout.read(struct.unpack('<I',head)[0])
def send(p,data):
 p.stdin.write(data);p.stdin.flush();return read(p)
def audio(p,data):
 return send(p,struct.pack('<I',len(data)//4)+data)
def start(lang):
 env=dict(os.environ,SUBNOTE_NEMO_LANGUAGE=lang,SUBNOTE_LOW_MEMORY='1')
 env.pop("SUBNOTE_NBEST",None)
 p=subprocess.Popen([root/'switch',*[folder/(s+'.int8.onnx') for s in ('encoder','decoder','joiner')],folder/'tokens.txt','--beam4'],env=env,cwd=res/'nemotron',stdin=subprocess.PIPE,stdout=subprocess.PIPE)
 assert send(p,b'\0'*4)==b'ready'
 return p
def close(p):
 p.stdin.close();assert p.wait(timeout=15)==0
def clock():return time.monotonic_ns()/1e6
def run(p,data):
 t=clock()
 audio(p,bytes(6400*4))
 for i in range(0,len(data),5120):audio(p,data[i:i+5120])
 end=clock()
 result=json.loads(audio(p,b''))
 return round(end-t,3),round(clock()-end,3),result
s=start('ko')
run(s,bytes(6400))
for i,lang in enumerate(['de','ko']*3):
 name=(root/(lang+'.ref')).read_text().splitlines()[i//2].split('\t')[0]
 data=(root/name).read_bytes()[:4*16000*4]
 times={};results={}
 for mode in (['restart','reuse'] if i%4 in (0,3) else ['reuse','restart']):
  t=clock()
  if mode=='restart':p=start(lang)
  else:
   p=s
   assert send(p,struct.pack('<I',0x20000000+(lang=='ko')))==b'ok'
  init=clock()-t
  proc,flush,output=run(p,data)
  times[mode]=(round(init,3),proc,flush);results[mode]=output
  if mode=='restart':close(p)
 print(name,*times['restart'],*times['reuse'],results['restart']['text']==results['reuse']['text'],results['restart']==results['reuse'],results['reuse']['text'],sep='\t',flush=True)
close(s)
