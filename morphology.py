"""Build form → lemma resources, with source checksums pinned in this file.
Data credits, versions and links are in licenses/Lexicons.txt.
"""
from pathlib import Path
from collections import defaultdict
import gzip,hashlib,json,re,sys,unicodedata

DATA=Path(__file__).parent/'lexicons'

def german(lines):
    for line in lines:
        cols=line.rstrip().split('\t')
        if len(cols)!=3:continue
        root,forms,features=cols
        root=root.lower()
        if not root.isalpha():continue
        for form in forms.lower().split(', '):
            pieces=form.split()
            if len(pieces)==1 and form.isalpha():
                yield form,root
            elif (len(pieces)==2 and features.startswith('V;') and all(s.isalpha() for s in pieces)
                  and root.startswith(pieces[1]) and len(pieces[1])>=2):
                yield pieces[0]+' '+pieces[1],root

def korean(lines):
    for line in lines:
        obj=json.loads(line)
        root=obj['word']
        if obj['lang_code']!='ko' or not re.fullmatch('[가-힣]+다',root):continue
        for fmt in obj.get('forms',[]):
            surface=fmt['form']
            if fmt.get('source')=='conjugation' and re.fullmatch('[가-힣]+',surface):
                yield surface,root

def build(source,sha,code,read):
    if hashlib.sha256(source.read_bytes()).hexdigest()!=sha:raise ValueError('Wrong source '+str(source))
    with gzip.open(DATA/(code+'.tsv.gz'),'rt',encoding='utf8') as f:
        known={line.partition('\t')[0] for line in f}
    forms=defaultdict(set)
    with source.open(encoding='utf8') as src:
        for alt,root in read(src):
            alt=unicodedata.normalize('NFC',alt)
            if root in known and alt!=root:forms[alt].add(root)
    if not forms:raise ValueError('Empty form table')
    text=''.join('\t'.join([alt,*sorted(roots)])+'\n' for alt,roots in sorted(forms.items()))
    output=DATA/(code+'.forms.gz')
    output.write_bytes(gzip.compress(text.encode(),mtime=0))
    print(code,len(forms),len(set.union(*forms.values())),sum(' ' in form for form in forms),output.stat().st_size)

if __name__=='__main__':
    build(Path(sys.argv[1]),'8bc98487e3caf86188e2c072ebf2dc734f2ca35afef016bb399eb5a43e69d7c0','de',german)
    if len(sys.argv)>2:
        build(Path(sys.argv[2]),'c160b1dadd49b14109c2c1a29a616cc44064a738f91d2b98c1cdf457b90fde7f','ko',korean)
