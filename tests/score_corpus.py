"""Corpus.java TSV against the corresponding LibriSpeech references."""
import json,re,sys
from pathlib import Path
from compare_transcript import distance,words

def tokens(text):
    return [dict(mr="mister",mrs="missus").get(w,w) for w in words(text)]
refs=json.loads((Path(sys.argv[1])/'reference.json').read_text())
hyp={}
for row in Path(sys.argv[2]).read_text().splitlines():
    key,live,history,timed,total=row.split('\t')
    if key in hyp or key not in refs:raise ValueError(key)
    hyp[key]=(live,history,int(timed),int(total))
n=sum(len(tokens(refs[k])) for k in hyp)
print(len(hyp),'of',len(refs),'utterances,',n,'reference words,',len({k.split('-')[0] for k in hyp}),'speakers')
for i,name in enumerate(('live','history')):
    errors=sum(distance(tokens(refs[k]),tokens(x[i])) for k,x in hyp.items())
    print(name,errors,round(errors*100/n,2),'% WER')
print('with times',sum(x[2] for x in hyp.values()),'of',sum(x[3] for x in hyp.values()))
