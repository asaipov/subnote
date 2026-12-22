"""Aggregate completed replay files by language. No clip content exported."""
from pathlib import Path
import csv,sys
def read(path):
    with path.open() as f:
        return list(csv.DictReader(f,delimiter='\t'))
def summary(root,names):
    print('set','variant','language','clips','seconds','units','first','history','decoder',
          'first_better','first_worse','history_better','history_worse','comparisons','changed','published',
          'disputes','deferred','changed_output',sep='\t')
    for name in names:
        variants=(['base','rank','boundary','dispute','combined']+[v for v in ['timing','confidence','both','production'] if (root/name/(v+'.tsv')).exists()] if name!='noise' else
            ['pilot/base','pilot/vad','clean_filtered/beam','mix/beam','mix/vad','mix/level','filtered/beam','quiet/beam','quiet/level'])
        for variant in variants:
            path=(root if name=='noise' else root/name)/(variant+'.tsv')
            data=read(path)
            if variant==variants[0]:baseline={r['file']:r for r in data}
            assert len(data)==len(baseline) and {r['file'] for r in data}==set(baseline)
            for lang in sorted(set(r['lang'] for r in data)):
                rows=[r for r in data if r['lang']==lang]
                def total(column):return sum(int(r[column]) for r in rows)
                def improved(col,sign):
                    return sum(sign*(int(baseline[r['file']][col])-int(r[col]))>0 for r in rows)
                def units(row):return [item.rsplit('@',1)[0] for item in row['first_units'].split()]
                print(name,variant,lang,len(rows),round(total("samples")/16000,2),total("units"),
                      *map(total,('first','history','decoder')),
                      *[improved(col,sign) for col in ['first','history'] for sign in [1,-1]],
                      *map(total,('compared','changed','published','seen','deferred')),
                      sum(units(r)!=units(baseline[r['file']]) for r in rows),sep='\t')
if __name__=='__main__':summary(Path(sys.argv[1]),sys.argv[2:])
