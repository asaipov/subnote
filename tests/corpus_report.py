"""Paired first-emission WER, history, short-word and filler diagnostics for AMI replays."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import time

from compare_transcript import distance, words
from omissions import deleted
from stage_audit import edits, lexical, FILLERS

def score(ref, live, history):
    hyp=words(live)
    err, sub, drop, add=edits(ref,hyp)
    missing=Counter(deleted(ref,hyp))
    if drop!=sum(missing.values()):
        raise ValueError('Inconsistent alignment')
    return dict(errors=err, substitutions=sub, deletions=drop, insertions=add,
                history=distance(ref,words(history)), count=len(ref),
                short=sum(len(w)<=3 for w in ref), short_missed=sum(n for w,n in missing.items() if len(w)<=3),
                fillers=sum(n for w,n in missing.items() if w in FILLERS),
                lexical_errors=distance(lexical(ref),lexical(hyp)),lexical_count=len(lexical(ref)),
                **{'lost_'+w:n for w,n in missing.items()})

def read(path,refs,cache):
    result={}
    if not path.exists():return result
    for line in path.read_text().splitlines(keepends=True):
        if not line.endswith('\n'):break
        name,live,history,_,_=line.rstrip('\n').split('\t')
        if name in result:raise ValueError('Duplicate '+name)
        key=hashlib.sha256((line+refs[name]).encode()).hexdigest()
        if key not in cache:cache[key]=score(words(refs[name]),live,history)
        result[name]=Counter(cache[key])
    return result

def pct(x,y):return f'{100*x/y:.2f} %'.replace('.',',') if y else '—'

def report(folder,manifest,profiles,cache):
    refs={row['file']:(folder/row['file']).with_suffix('.ref').read_text() for row in manifest}
    shared=None
    for label,path in profiles.items():
        if not path.exists():continue
        stamp=json.loads(path.with_suffix('.meta.json').read_text())
        if stamp['profile']!=label.split()[0] or stamp['step_ms']!=160:raise ValueError(path)
        expected={row['file']:[row['sha256'],hashlib.sha256((folder/row['file']).with_suffix('.ref').read_bytes()).hexdigest()] for row in manifest}
        if expected!=stamp['inputs']:raise ValueError('Different reference suite')
        common={k:stamp[k] for k in ('options','app','audit')}
        if shared is not None and shared!=common:raise ValueError('Different builds or options')
        shared=common
    rows={label:read(path,refs,cache) for label,path in profiles.items()}
    keys=sorted(set(refs).intersection(rows['FP16 · 160'],rows['INT8 · 160']))
    total=len(refs)
    lines=['# Subnote 1.0 · английская разговорная речь','',
           f'В парном сравнении FP16 и INT8 учтено {len(keys)} из {total} фрагментов AMI IHM. Обновлено {time.strftime("%d.%m.%Y %H:%M %Z")}.','',
           'Каждая таблица учитывает только общие записи. WER измеряется при первом подтверждении и в истории. Этот прогон не измеряет отрисовку. WER равен сумме замен, пропусков и вставок, делённой на число слов ручной расшифровки. Чем меньше, тем лучше. Файлы склеены из отдельных реплик. В паузах добавлена тишина.','',
           'Обработано по профилям — '+', '.join(f'{label} мс ({len(r)})' for label,r in rows.items())+'.','']
    if shared:
        lines.extend(['Параметры прогона — '+', '.join(k+'='+str(v) for k,v in shared['options'].items())+'.',''])
    def table(labels,files):
        if not files:return
        lines.extend(['| Профиль | Слов | Ошибок | WER | Замены | Пропуски | Вставки | Пропущено коротких | WER истории |',
                      '|---|---:|---:|---:|---:|---:|---:|---:|---:|'])
        diagnostics=[]
        for label in labels:
            c=Counter()
            for f in files:c.update(rows[label][f])
            lines.append(f'| {label} мс | {c["count"]} | {c["errors"]} | {pct(c["errors"],c["count"])} | {c["substitutions"]} | {c["deletions"]} | {c["insertions"]} | {c["short_missed"]} из {c["short"]} | {pct(c["history"],c["count"])} |')
            missed=Counter({w[5:]:n for w,n in c.items() if w.startswith('lost_') and len(w[5:])<=3 and w[5:] not in FILLERS})
            top=', '.join(f'{w} ({n})' for w,n in sorted(missed.items(),key=lambda kv:(-kv[1],kv[0]))[:8]) or '—'
            diagnostics.append(f'**{label} мс**. Пропущено междометий и пауз заполнения — {c["fillers"]}. При исключении {", ".join(sorted(FILLERS))} из обеих строк WER составляет {pct(c["lexical_errors"],c["lexical_count"])}. Частые пропуски среди остальных коротких слов — {top}.')
        for d in diagnostics:lines.extend(['',d])
        lines.append('')
    a,b=rows.keys()
    lines.extend(['## Сравнение профилей при шаге 160 мс',''])
    table((a,b),keys)
    if keys:
        changes=Counter((rows[b][f]['errors']>rows[a][f]['errors'])-(rows[b][f]['errors']<rows[a][f]['errors']) for f in keys)
        lines.extend([f'У INT8 меньше ошибок в {changes[-1]} фрагментах, больше в {changes[1]}, столько же в {changes[0]}.',''])
    lines.extend(['## Ошибки при первом подтверждении','',
                  '| Файл | Слов | FP16 · 160 мс | INT8 · 160 мс |','|---|---:|---:|---:|'])
    for f in sorted(set().union(*rows.values())):
        cells=[str(r[f]['errors']) if f in r else '—' for r in rows.values()]
        lines.append(f'| {Path(f).stem} | {len(words(refs[f]))} | ' + ' | '.join(cells)+' |')
    return '\n'.join(lines)+'\n',len(keys)==total

def replace(path,text):
    tmp=path.with_suffix(path.suffix+'.tmp')
    tmp.write_text(text,encoding='utf-8')
    tmp.replace(path)

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    for name in ('suite','runs','output'):parser.add_argument(name,type=Path)
    parser.add_argument('--watch',action='store_true')
    a=parser.parse_args()
    profiles={label:a.runs/(stem+'.tsv') for label,stem in zip(('FP16 · 160','INT8 · 160'),('fp16-160','int8-160'))}
    manifest=json.loads((a.suite/'manifest.json').read_text())
    path=a.runs/'metrics-v2.json'
    cache=json.loads(path.read_text()) if path.exists() else {}
    previous=None
    while True:
        state=[p.stat().st_mtime_ns if p.exists() else None for p in profiles.values()]
        if previous!=state:
            text,done=report(a.suite,manifest,profiles,cache)
            replace(path,json.dumps(cache))
            replace(a.output,text)
            previous=state
            if done or not a.watch:break
            updated=time.monotonic()
        if time.monotonic()-updated>1800:raise RuntimeError('No new results for 30 minutes')
        time.sleep(20)
if __name__=='__main__':main()
