"""Reproduce the compact local English trigram counts from Tatoeba's CC0 export."""
import bz2, collections, gzip, hashlib, re, sys
from pathlib import Path
src=Path(sys.argv[1])
if hashlib.sha256(src.read_bytes()).hexdigest()!='5f618742ccf2485934b2f56573d6b4f61bc7a6ccc6e87e0c12ddb6a47f554cfa': raise ValueError('Different corpus snapshot')
counts=collections.Counter()
with bz2.open(src,'rt',encoding='utf8') as f:
    for line in f:
        _,lang,sentence,*_=line.split('\t')
        if lang!='eng':continue
        words=re.findall("[a-z]+(?:'[a-z]+)*",sentence.lower().replace("’","'"))
        for order in range(1,4):
            counts.update(zip(*(words[n:] for n in range(order))))
with gzip.GzipFile(filename=str(Path(__file__).with_name('english-ngram.gz')),mode='wb',mtime=0) as f:
    for words,count in sorted(counts.items()):
        if count>=2 or len(words)==1:
            f.write((' '.join(words)+'\t'+str(count)+'\n').encode())
