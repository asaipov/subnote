"""Show which words are missed in a StreamAudit TSV. Never read or transmit audio.
python3 omissions.py DIRECTORY_WITH_REFS [RESULT.tsv ...]
"""
from collections import Counter
import sys
from pathlib import Path
from compare_transcript import words

def deleted(ref,hyp):
    row=list(range(len(hyp)+1))
    steps=[bytearray([3]*(len(hyp)+1))]
    for i,r in enumerate(ref):
        nxt=[i+1]
        b=bytearray([2])
        for j,h in enumerate(hyp):
            x=row[j]+(r!=h)
            y=row[j+1]+1
            z=nxt[-1]+1
            n=min(x,y,z)
            nxt.append(n)
            b.append(int(r!=h) if x==n else (2 if y==n else 3))
        row=nxt
        steps.append(b)
    i,j=len(ref),len(hyp)
    while i or j:
        code=steps[i][j]
        if code==2:
            yield ref[i-1]
        if code!=2:j-=1
        if code!=3:i-=1

def main(folder, logs):
    for log in logs:
        missing=Counter()
        total=Counter()
        for line in log.read_text(encoding="utf-8").splitlines():
            f,live,*_=line.split('\t')
            ref=words((folder/Path(f).name).with_suffix('.ref').read_text(encoding="utf-8"))
            total.update(ref)
            missing.update(deleted(ref,words(live)))
        short=lambda c:sum(v for k,v in c.items() if len(k)<=3)
        print(log.name, 'all',sum(missing.values()),'/',sum(total.values()),
              'up to 3 characters',short(missing),'/',short(total),missing.most_common(10))

if __name__=='__main__':main(Path(sys.argv[1]),map(Path,sys.argv[2:]))
