from pathlib import Path
import random,time,statistics,subprocess,sys,json
from collections import Counter
r=Path(__file__).parent
def corpus(name):
 out={}
 for line in (r/(name+'.tsv')).read_text().splitlines():
  f=line.split('\t')
  if len(f)>4:out.setdefault(f[0],' '.join(f[2].split()))
 return out
corpora=[corpus(lang) for lang in ['en_us','de_de','ko_kr','ru']]
seen=set(l.split('\t')[1] for l in Path('tests/fleurs-results.tsv').read_text().splitlines()[1:])
for lang in ['en','de','ko']: seen.update(l.split('\t')[1] for l in (r/(lang+'.ref')).read_text().splitlines())
ids=sorted(set.intersection(*map(set,corpora))-seen)
ids=[i for i in ids if max(len(d[i].encode()) for d in corpora)<460]
rng=random.Random(65279)
rng.shuffle(ids)
print('available ids',len(ids),flush=True);ids=ids[:30]
if not ids:raise ValueError()
def grams(s,n):
 s=''.join(s.split())
 return Counter(s[i:i+n] for i in range(len(s)-n+1))
def metric(ref,hyp):
 p=[];r=[]
 for n in range(1,7):
  a,b=grams(ref,n),grams(hyp,n)
  sim=sum((a&b).values())
  p.append(sim/max(1,sum(b.values())))
  r.append(sim/max(1,sum(a.values())))
 p=statistics.mean(p);r=statistics.mean(r)
 return 100*5*p*r/max(1e-10,4*p+r)
res=Path(sys.argv[1]);models=Path(sys.argv[2])/'Library/Application Support/Subnote/languages'
single='--single' in sys.argv
with (r/('idle.jsonl' if single else 'mt.jsonl')).open('w') as f:
 for l,d in zip(('en','de','ko'),corpora):
  path=res/'translation/ru' if l=='en' else models/(l+'-ru')
  with subprocess.Popen([str(r/'mtbeam'),str(path),l],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True) as worker:
   def query(beam,text):
    t=time.perf_counter()
    worker.stdin.write(str(beam)+text+'\n');worker.stdin.flush()
    reply=worker.stdout.readline()
    assert reply
    return reply.strip(),round(1000*(time.perf_counter()-t),2)
   for b in (1,2):query(b,d[ids[0]])
   for run in range(1 if single else 3):
    order=ids[:];rng.shuffle(order)
    for k,i in enumerate(order):
     ref=corpora[3][i];src=d[i]
     for b in ((1,2) if (k+run)%2 else (2,1)):
      ans,ms=query(b,src)
      row=dict(lang=l,idx=i,run=run,beam=b,ms=ms,score=round(metric(ref,ans),3),src=src,ref=ref,out=ans)
      print(json.dumps(row,ensure_ascii=False),file=f,flush=True)
   worker.stdin.close()
  print('done',l,flush=True)
