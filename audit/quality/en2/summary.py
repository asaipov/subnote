"""Aggregate paired results from the EN comparison. Lower WER is better."""
import csv
import sys
from pathlib import Path

root = Path(sys.argv[1])

def read(name):
    with (root/name).open() as f:
        return list(csv.DictReader(f, delimiter='\t'))

def errors(rows):
    n = sum(int(r['units']) for r in rows)
    result = [len(rows), n]
    for field in ('first','history'):
        count = sum(int(r[field]) for r in rows)
        result.append(f'{count} ({100*count/n:.2f}%)')
    return result

total = {'base': [], 'new': []}
for group in ('meeting','read'):
    pair = {}
    for build in total:
        rows = read(f'{build}-{group}.tsv')
        print(group,build,*errors(rows))
        total[build].extend(rows)
        pair[build] = rows
    a,b = pair.values()
    assert len(a)==len(b)>0
    for x,y in zip(a,b):
        assert all(x[k]==y[k] for k in ('file','id','samples','units','decoder'))
    for k in ('first_units','history_units'):
        print(k,'changed files',sum(x[k]!=y[k] for x,y in zip(a,b)))

for build, rows in total.items():
    print('total',build,*errors(rows))

scores = read('word-scores.tsv')
metrics = 'known first any changed improved worse highlight'.split()
print('build',*metrics)
sentences = {}
for build in total:
    subset = [r for r in scores if r['variant']==build]
    assert len(subset)==100
    print(build,*(sum(int(r[field]) for r in subset) for field in metrics))
    with (root/f'{build}.words.tsv').open() as f:
        sentences[build] = {tuple(r[:3]):r[6] for r in csv.reader(f,delimiter='\t',quoting=csv.QUOTE_NONE)}
a,b = sentences.values()
assert a.keys()==b.keys() and len(a)==100
print('changed sentences',sum(a[k]!=b[k] for k in a))
