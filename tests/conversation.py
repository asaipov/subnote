"""Reassemble an existing AMI test download and score the first publication.
  python3 conversation.py assemble rows.json ami/ ami.pcm
  python3 conversation.py score ami.ref run.tsv [run2.tsv ...]
rows.json is the HF datasets-server rows response for edinburghcstr/ami, ihm,
test rows 0..99, 6000..6099 or 9500..9599. Keep the first set in original order.
Sort the other two by begin_time (stable) before numbering the clips from 0 to 99.
Decode each clip to <index>.pcm with ffmpeg -ar 16000 -ac 1 -f f32le. Do not redistribute temporary URLs or audio with the app.
"""
from pathlib import Path
import hashlib, json, sys
from compare_transcript import words, distance

FIXTURES = {
    'EN2002a': (0, 'c74248996041913a607778b1e7841cb9ef50ebb261859ad8693f7a1167bafa75'),
    'ES2004b': (6000, '38c6772140442d90fd588b4f81ddc5841f1536c4e58fcfc8c3f2b65313dc7359'),
    'IS1009d': (9500, '7c63b5ce1127a48c46dbc9b7844fbcd5099b7ee7f676981d9629a66504f88749'),
}

def assemble(metadata, folder, dest):
    entries = json.loads(metadata.read_text(encoding="utf8"))["rows"]
    rows = [item["row"] for item in entries]
    ids = {row["meeting_id"] for row in rows}
    if len(rows) != 100 or len(ids) != 1 or not ids.issubset(FIXTURES):
        raise ValueError("Check AMI split and row order")
    offset, expected = FIXTURES[ids.pop()]
    if offset:
        if [item["row_idx"] for item in entries] != list(range(offset,offset+100)):
            raise ValueError("Wrong AMI row indices")
        rows.sort(key=lambda row: row["begin_time"])
    data = bytearray()
    for i, row in enumerate(rows):
        audio = (folder / f'{i}.pcm').read_bytes()
        if not audio or len(audio) % 4:
            raise ValueError(f'Invalid clip {i}')
        data.extend(audio)
        data.extend(bytes(16000))  # 250 ms of silence between IHM clips
    digest = hashlib.sha256(data).hexdigest()
    if digest != expected:
        raise ValueError(f'PCM differs from benchmark ({digest})')
    dest.write_bytes(data)
    dest.with_suffix('.ref').write_text(' '.join(row['text'] for row in rows), encoding='utf8')
    print(digest, len(data) / 64000, 'seconds')

def score(reference, *logs):
    expected = words(reference.read_text(encoding='utf8'))
    if not expected or not logs:
        raise ValueError('Missing reference or audit')
    for log in logs:
        lines = [line.split('\t') for line in log.read_text(encoding='utf8').splitlines()
                 if line.split('\t')[0] == reference.with_suffix('.pcm').name]
        if len(lines) != 1:
            raise ValueError(f'Expected one matching StreamAudit row in {log}')
        _, live, history, timed, emitted = lines[0]
        errors = distance(expected, words(live))
        print(f'{log.name}: live {errors}/{len(expected)} ({errors/len(expected):.2%}), '
              f'history {distance(expected,words(history))}, timed {timed}/{emitted}')

if __name__ == '__main__':
    if len(sys.argv) < 4 or sys.argv[1] not in ('assemble','score'):
        sys.exit(__doc__)
    (assemble if sys.argv[1]=='assemble' else score)(*map(Path,sys.argv[2:]))
