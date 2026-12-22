"""One position per distinct source sentence and distinct surface form. Do not query models or dictionaries."""
import sys,hashlib
from pathlib import Path
w=Path(sys.argv[1])
def key(s):return hashlib.sha256(('subnote-unseen-1/'+s).encode()).hexdigest()
used=set()
for k in ['de_de','ko_kr','en_us']:
  lang=k[:2]
  texts={}
  for line in (w/(k+'.train')).read_text().splitlines():
    f=line.split('\t')
    if f[0] not in used:texts.setdefault(f[0],f[2])
  picks=[]
  seen=set()
  for i in sorted(texts,key=lambda x:key(k+x)):
    words=texts[i].split()
    if not 6<=len(words)<=26:continue
    tokens=[(j,t.strip('.,?!"„“()[]:;')) for j,t in enumerate(words)]
    eligible=[(j,t) for j,t in tokens if t.isalpha() and len(t)>=(2 if lang=='ko' else 4) and t.casefold() not in seen]
    if not eligible:continue
    j,word=min(eligible,key=lambda v:key(k+i+'/'+str(v[0])))
    seen.add(word.casefold());used.add(i)
    picks.append('\t'.join([lang.upper(),i,str(j),word,' '.join(words)]))
    if len(picks)==100:break
  assert len(picks)==100
  (w/(lang+'.words')).write_text('\n'.join(picks)+'\n')
