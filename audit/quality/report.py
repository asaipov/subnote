"""Small public aggregate tables. Keep transcripts, weights, audio and raw paths private."""
import csv, sys, statistics as stats
from pathlib import Path
from summarize import read,summary
from contextlib import redirect_stdout

root=Path(sys.argv[1])
dest=Path(sys.argv[2])
dest.mkdir(exist_ok=True,parents=True)
def write(name,rows):
    with (dest/(name+'.tsv')).open('w',newline='') as f:
        csv.writer(f,delimiter='\t',lineterminator='\n').writerows(rows)
def values(data,cols):
    return [sum(int(r[col]) for r in data) for col in cols.split()]
sets=[s for s in ['held','spoken'] if (root/s/'both.tsv').is_file()]
if sets:
    with (dest/'recognition.tsv').open('w') as f,redirect_stdout(f):summary(root,sets)
    table=[('set','clips','multiple_paths','units','primary','consensus','oracle','changed','better','worse')]
    for s in sets:
        data=read(root/s/'paths.tsv')
        table.append((s,len(data),sum(int(r['paths'])>1 for r in data),*values(data,'units primary consensus oracle changed'),
                      sum(int(r['consensus'])<int(r['primary']) for r in data),sum(int(r['consensus'])>int(r['primary']) for r in data)))
    write('alternatives',table)
words=read(root/'english/meaning.tsv')
table=[('variant','count','dictionary','first','any','changed','improved','worse','highlights')]
for variant in dict.fromkeys(r['variant'] for r in words):
    data=[r for r in words if r['variant']==variant]
    table.append((variant,len(data),*values(data,'known first any changed improved worse highlight')))
write('translation',table)
table=[('size','reads','first_ms','counts_ms','list_ms')]
deck=[line.split('\t') for line in (root/'stress2.log').read_text().splitlines() if line.startswith('deck\t')]
for size in sorted({int(r[1]) for r in deck}):
    rows=[r for r in deck if int(r[1])==size]
    table.append((size,len(rows),*[round(stats.median(float(r[c]) for r in rows),3) for c in [3,4,5]]))
write('deck',table)
table=[('set','condition','clips','units','first','history','decoder')]
for sample in ['english','paired']:
    for variant in ['pilot/beam','pilot/level','pilot/vad','clean_filtered/beam','mix/beam','mix/level','mix/vad','filtered/beam','quiet/beam','quiet/level']:
        if sample=='paired' and variant=='pilot/beam':
            if not (root/'held/base.tsv').exists():continue
            ids={r.split('\t')[0] for r in (root/'paired/pilot/en.ref').read_text().splitlines()}
            rows=[r for r in read(root/'held/base.tsv') if r['file'] in ids]
        else:
            path=root/sample/((variant.replace('/','-') if sample=='english' else variant)+'.tsv')
            if not path.is_file():continue
            rows=read(path)
        if rows:table.append((sample,variant,len(rows),*values(rows,'units first history decoder')))
write('noise',table)
samples={}
for row in (root/'footprint.tsv').read_text().splitlines():
    stamp,pid,phys,rss=map(int,row.split())
    samples.setdefault(pid,[]).append((stamp,phys,rss))
jvm=int((root/'soak2.log').read_text().splitlines()[0].split()[1])
other,=set(samples)-{jvm}
table=[('seconds','jvm_phys_MiB','asr_phys_MiB','sum_phys_MiB','sum_rss_MiB')]
origin=samples[jvm][0][0]
for stamp,phys,rss in samples[jvm]:
    when,ph2,rs2=min(samples[other],key=lambda x:abs(x[0]-stamp))
    if abs(when-stamp)>6:continue
    table.append((stamp-origin,*[round(x/1048576,2) for x in (phys,ph2,phys+ph2,rss+rs2)]))
write('memory',table)
