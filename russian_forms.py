"""Generate offline Russian inflections from OpenCorpora. See licenses/Lexicons.txt.
Build dependencies: pymorphy3==2.0.6, pymorphy3-dicts-ru==2.4.417150.4580142.
"""
from pathlib import Path
import gzip,re,pymorphy3,struct
from collections import defaultdict

def build():
    morph=pymorphy3.MorphAnalyzer()
    vocab=set()
    with gzip.open('dictionary.tsv.gz','rt',encoding='utf8') as f:
        for line in f:
            vocab.update(re.findall('[а-яё]{3,}',line.split('\t')[2].lower()))
    index=defaultdict(set)
    normalize=lambda s:s.replace('ё','е')
    for word in sorted(vocab):
        for parsed in morph.parse(word):
            if not parsed.is_known or parsed.tag.POS not in ('NOUN','ADJF','INFN','VERB','PRTF','ADJS'):continue
            if any(g in parsed.tag for g in ('Name','Surn','Patr','Abbr')):continue
            lemma=normalize(parsed.normal_form)
            for form in parsed.lexeme:
                term=normalize(form.word)
                if len(term)>=3 and term.isalpha():index[term].add(lemma)
    # Omit ambiguous forms. A missing entry cannot turn a homonym into a match.
    rows=[w+'\t'+next(iter(roots))+'\n' for w,roots in sorted(index.items()) if len(roots)==1 and w not in roots]
    write(rows)

def write(rows):
    file=Path('lexicons/ru.forms')
    with file.open('wb') as out:
        for i in range(0,len(rows),512):
            block=gzip.compress(''.join(rows[i:i+512]).encode(),mtime=0)
            key=rows[i].split()[0].encode()
            out.write(struct.pack('>HI',len(key),len(block))+key+block)
    print(len(rows),file.stat().st_size)
if __name__=='__main__':build()
