"""Russian single-gloss agreement proxy, not a human preference judgment."""
from pathlib import Path
import sys, re, hashlib, functools, os
import pymorphy3
morph=pymorphy3.MorphAnalyzer()
@functools.lru_cache(maxsize=16384)
def lemma(word):
    return morph.parse(word)[0].normal_form.replace('ё','е')
def key(s):
    return tuple(map(lemma,re.findall(r'[^\W_]+',s.casefold().replace('ё','е'))))
root=Path(sys.argv[1])
folder=Path(os.environ.get('SUBNOTE_LABELS', Path(__file__).parent/'labels'))
for row in (folder/'checksums').read_text().splitlines():
    sha,name=row.split()
    assert hashlib.sha256((folder/Path(name).name).read_bytes()).hexdigest()==sha
print('language\tid\tvariant\tknown\tfirst\tany\tchanged\timproved\tworse\thighlight\tms')
refs={}
languages=os.environ.get('LANGUAGES','en de ko').split()
for lang in languages:
    lines=(root/(lang+'.words')).read_text().splitlines()
    labels=(folder/(lang+'.txt')).read_text().splitlines()
    assert len(labels)==len(lines)==100
    for row,label in zip(lines,labels):
        code,uid,_,token,_=row.split('\t')
        refs[code,uid,token]={key(s) for s in label.split('|')}
base={}
for variant in ['base',*sys.argv[2:]]:
    seen=set()
    for row in (root/(variant+'.words.tsv')).read_text().splitlines():
        lang,uid,token,known,preview,answer,sentence,ms,*extra=row.split('\t')
        if lang.lower() not in languages:continue
        k=lang,uid,token
        assert k not in seen
        seen.add(k)
        gold=refs[k]
        values=[key(v) for v in re.split('[,;]',answer)]
        hit=values[0] in gold
        if variant=='base':base[k]=(answer,hit)
        old,correct=base[k]
        print(lang,uid,variant,known,int(hit),int(any(v in gold for v in values)),int(answer!=old),
              int(hit and not correct),int(correct and not hit),int(bool(extra and extra[0])),ms,sep='\t')
    assert set(refs)==seen
