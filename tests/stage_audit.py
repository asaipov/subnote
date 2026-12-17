"""Measure Nemotron at decoder flush, first publication and history in isolation.

Run with JDK 17+ and a matching Subnote.app. No changes to the app or the installed model.
python3 tests/stage_audit.py Subnote.app ami.pcm [--fp16 path/to/fp16] [--profiles rawall levelctx]
PCM is 16 kHz mono float32 LE with a same-name .ref. Use short, trusted recordings.
The no-reset control grows with the length of the utterance.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
from compare_transcript import distance, words

ROOT = Path(__file__).resolve().parents[1]
PROFILES = ('rawall', 'levelall', 'rawctx', 'levelctx')

def change(source, anchor, replacement):
    if source.count(anchor) != 1:
        raise RuntimeError(f'Audit hook no longer matches Nemotron.java: {anchor}')
    return source.replace(anchor, replacement)

def instrument(fp16, hold):
    # Compile a temporary test copy so production has no switches for
    # disabling boundaries, changing models or logging recognized words.
    source = (ROOT / 'src/Nemotron.java').read_text(encoding='utf8')
    source = change(source, 'if(gain!=1)for',
                    'if(Boolean.getBoolean("audit.raw"))gain=1; if(gain!=1)for')
    source = change(source, 'finish=finishWindow(config,',
                    'finish=!Boolean.getBoolean("audit.all")&&finishWindow(config,')
    source = change(source, 'int blanks=data.get',
                    'if(end)System.err.println("FINAL "+String.join(" ",words)); int blanks=data.get')
    if hold:
        source = change(source, 'int resets,replayed,updates;',
                        'int prevLimit=-1,olderLimit=-1; int resets,replayed,updates;')
        source = change(source, 'boolean pause=end||blanks>=8;', """
            boolean pause=end||blanks>=8;
            if(!end){
                int exact=limit;
                limit=Math.max(first,Math.min(limit,PREVIOUS));
                olderLimit=prevLimit;prevLimit=exact;
            }else prevLimit=olderLimit=-1;
            """.replace('PREVIOUS','prevLimit' if hold==1 else 'olderLimit'))
    if fp16:
        if not (fp16/'encoder.data').is_file():
            raise ValueError('Missing FP16 external weights')
        for component, prefix in [('encoder','71111'),('decoder','0be97'),('joiner','a35ea')]:
            path = (fp16 / (component+'.onnx')).resolve(strict=True)
            with path.open('rb') as f:
                checksum = hashlib.file_digest(f, 'sha256').hexdigest()
            old = next(line.split('"')[1] for line in source.splitlines() if '"'+prefix in line)
            source = change(source, '"'+component+'.int8.onnx"', json.dumps(str(path),ensure_ascii=False))
            source = change(source, old, checksum)
    return source

# Diagnostic sensitivity only. Keep the unfiltered reference as the headline.
FILLERS = frozenset("mm hmm um uh mhm mmhmm er erm".split())

def lexical(tokens):
    return [word for word in tokens if word not in FILLERS]

def edits(ref, hyp):
    """Minimum word edits with deterministic ties (diagonal, delete, insert)."""
    row = [(j,0,0,j) for j in range(len(hyp)+1)]
    for i, correct in enumerate(ref):
        nxt = [(i+1,0,i+1,0)]
        for j, actual in enumerate(hyp):
            n, sub, drop, add = row[j]
            diff = int(correct != actual)
            same = (n+diff, sub+diff, drop, add)
            n, sub, drop, add = row[j+1]
            deletion = (n+1, sub, drop+1, add)
            n, sub, drop, add = nxt[-1]
            insertion = (n+1, sub, drop, add+1)
            nxt.append(min(same, deletion, insertion, key=lambda x:x[0]))
        row = nxt
    return row[-1]

def metrics(reference, live, history, decoder):
    tokens = [words(text) for text in [decoder, live, history]]
    live_errors, substitutions, deletions, insertions = edits(reference,tokens[1])
    return dict(substitutions=substitutions, deletions=deletions, insertions=insertions,
                words=len(reference), filtered_words=len(lexical(reference)),
                filtered_live=distance(lexical(reference),lexical(tokens[1])),
                decoder=distance(reference,tokens[0]),
                live=live_errors, history=distance(reference,tokens[2]),
                decoder_to_live=distance(tokens[0],tokens[1]))

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('app', type=Path)
    parser.add_argument('pcm', nargs='+', type=Path)
    parser.add_argument('--fp16', type=Path)
    parser.add_argument('--profiles', nargs='+', choices=PROFILES, default=PROFILES)
    parser.add_argument('--hold',type=int,choices=(0,1,2),default=0,
                        help='Cap publication at the word count eligible one or two updates ago')
    args = parser.parse_args()
    jar = (args.app/'Contents/Resources/Subnote.jar').resolve(strict=True)
    java = jar.parent.parent / 'runtime/bin/java'
    for pcm in args.pcm:
        if pcm.stat().st_size % 4 or pcm.stat().st_size == 0:
            parser.error('Invalid PCM length')
        if not words(pcm.with_suffix('.ref').read_text(encoding='utf8')):
            parser.error('Empty reference')
    for model in ([None,args.fp16] if args.fp16 else [None]):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp)/'Nemotron.java'
            path.write_text(instrument(model,args.hold),encoding='utf8')
            subprocess.run(['javac','--release','17','-encoding','UTF-8','-cp',jar,
                            '-d',temp,path,ROOT/'tests/StreamAudit.java'],check=True)
            for pcm in args.pcm:
                ref = words(pcm.with_suffix('.ref').read_text(encoding='utf8'))
                for profile in args.profiles:
                    command = [java,'-Xmx512m','-Djava.awt.headless=true','-Dsubnote.context=true',
                               '-Dsubnote.offline=true','-Daudit.raw='+str(profile.startswith('raw')).lower(),
                               '-Daudit.all='+str(profile.endswith('all')).lower(),
                               '-cp',temp+os.pathsep+str(jar),'StreamAudit',pcm]
                    result = subprocess.run(command, capture_output=True,encoding='utf8')
                    if result.returncode:
                        raise RuntimeError("StreamAudit failed (exit %d)" % result.returncode)
                    name,live,history,timed,emitted = result.stdout.rstrip('\r\n').split('\t')
                    finals = [s[6:] for s in result.stderr.splitlines() if s.startswith('FINAL ')]
                    if not finals or name != pcm.name or (profile.endswith('all') and len(finals) != 1):
                        raise ValueError('Invalid stream audit output')
                    print(json.dumps(dict(file=name,weights='fp16' if model else 'int8',
                          profile=profile,hold=args.hold,resets=len(finals)-1,timed=int(timed),emitted=int(emitted),
                          **metrics(ref,live,history,' '.join(finals)))),flush=True)

if __name__ == '__main__':
    main()
