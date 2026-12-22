"""Aggregate local experiment outputs without exporting utterances or model responses."""
from pathlib import Path
from statistics import median, mean
from math import ceil
import csv
import json
import random
import sys
import hashlib

root, out = map(Path, sys.argv[1:3])
out.mkdir(exist_ok=True, parents=True)


def read(path):
    with (root/path).open(encoding="utf-8") as f:
        return list(csv.reader(f, delimiter="\t", quoting=csv.QUOTE_NONE))


def save(file, fields, rows):
    with (out/file).open("w", encoding="utf-8") as f:
        writer = csv.writer(f, delimiter="\t", lineterminator="\n")
        writer.writerow(fields.split())
        writer.writerows(rows)


def p90(values):
    return sorted(values)[ceil(len(values)*.9)-1]


def ci(values):
    # Descriptive paired resampling by sentence id within language.
    rand = random.Random(127102)
    sims = sorted(mean(rand.choices(values, k=len(values))) for _ in range(5000))
    return round(sims[124], 2), round(sims[4874], 2)


def beams():
    data = [json.loads(row) for f in ("mt.jsonl", "idle.jsonl")
            for row in (root/f).read_text().splitlines()]
    result = []
    for lang in ("en", "de", "ko"):
        pairs = []
        ids = sorted({row['idx'] for row in data if row['lang'] == lang})
        assert len(ids) == 30
        for key in ids:
            runs = [row for row in data if row['lang'] == lang and row['idx'] == key]
            left, right = [[x for x in runs if x['beam'] == b] for b in (1, 2)]
            for variant in (left, right):
                assert len(variant) == 4 and len({x['out'] for x in variant}) == 1
                assert variant[0]['out']
            one, two = left[0], right[0]
            vals = [median(x['ms'] for x in v[:3]) for v in (left, right)]
            vals += [v[-1]['ms'] for v in (left, right)]
            vals += [one["score"], two["score"], int(one['out'] != two['out'])]
            pairs.append(vals)
            result.append([lang, key, *vals])
        a, b, c, d, x, y, changed = zip(*pairs)
        for label, one, two in [('3x', a,b), ('single', c,d)]:
            delta = [j-i for i,j in zip(one,two)]
            print(lang,label,'p50 b1/b2',median(one),median(two),'p90',p90(one),p90(two),
                  'b1 faster',sum(t>0 for t in delta),'median diff',median(delta))
        print(lang,'scores b1/b2',mean(x),mean(y),'95% mean delta b1-b2',ci([i-j for i,j in zip(x,y)]),
              'changed',sum(changed))
    save('beam.tsv', 'lang id b1_median_ms b2_median_ms b1_repeat_ms b2_repeat_ms f2_b1 f2_b2 changed',result)


def switches():
    records = []
    for load, file in [('first','switch.tsv'),('second','isolated.tsv')]:
        changes = []
        for r in read(file):
            cols = list(map(float,r[1:7]))
            delta = round(sum(cols[:3])-sum(cols[3:]),3)
            changes.append(delta)
            records.append([load,r[0],*cols,delta,r[7],r[8]])
        assert len(changes)==6
        print(load,'median saved ms',median(changes),'range',min(changes),max(changes),
              'equal JSON',sum(r[-1]=='True' for r in records if r[0]==load))
    save('switch.tsv','run clip init_ms feed_ms flush_ms set_ms reused_feed_ms reused_flush_ms saved_ms same_text same_json', records)


def words():
    result = []
    rows = [r for r in read("words.tsv") if r[1]!='case']
    for group in ('EN','DE','KO','all'):
        g = [r for r in rows if group=='all' or group==r[0]]
        print(group, len(g), 'calls',sum(int(r[4]) for r in g),'anchors', sum(bool(r[10]) for r in g),
              'changed',sum(r[8]!=r[9] for r in g),'first/total/mask median',
              *[median(int(r[i]) for r in g) for i in (5,6,7)], 'mask share',sum(int(r[7]) for r in g)/sum(int(r[6]) for r in g))
    for r in rows:
        result.append([r[0],r[1],*r[4:8],int(bool(r[10])),int(r[8]!=r[9])])
    save('words.tsv','lang id calls first_ms total_ms mask_ms anchor changed',result)


def asr():
    result = []
    check = {(r[0],r[1]): r for r in read('jar.tsv')[1:]}
    assert len(check)==36
    for lang in ('EN','DE','KO'):
        filename = lang+'.tsv'
        rows = read(filename)
        assert len(rows)==12 and len({r[1] for r in rows})==12
        if lang=='KO' and (root/'corrected.tsv').exists():
            corrected = read('corrected.tsv')
            assert len(corrected)==len(rows)
            print('changes after mirroring resume', sum(a[:16]!=b[:16] for a,b in zip(rows,corrected)))
            rows = corrected
        for r in rows:
            jar = check[lang,r[1]]
            assert jar[2:5] == r[2:5] and jar[5:7] == r[7:9] and jar[7] == r[20], (jar, r)
            data = (root/(lang.lower()+r[1]+'.raw')).read_bytes()
            assert hashlib.sha256(data).hexdigest()==r[20]
        for mode,group in [('separate',rows),('continuous',read('continuous/'+filename))]:
            assert group
            print(lang,mode,'units to resets',*[sum(int(r[i]) for r in group) for i in range(4,16)],
                  'wall ms',sum(int(r[17]) for r in group),'flush ms',sum(int(r[18]) for r in group))
            result.extend([[mode,*r] for r in group])
    save("asr.tsv", "mode lang id wav seconds units raw_final first_without_limit first_with_limit history revisions matched_positions later_positions positive_lag_sum_ms scored_updates nonempty_updates resets session_init_ms elapsed_ms eof_ms publisher_ms pcm_sha256", result)


if __name__ == '__main__':
    beams()
    switches()
    words()
    asr()
