"""Check whether packaged CTranslate2 models actually expose attention vectors."""
import json
from pathlib import Path
import subprocess
import sys

root = Path(__file__).parent
res = Path(sys.argv[1])
packs = Path(sys.argv[2]) / 'Library/Application Support/Subnote/languages'
data = [json.loads(row) for row in (root/'mt.jsonl').read_text().splitlines()]
print("lang\tid\tsource_tokens\ttarget_tokens\tvectors\tfull_width\tmax_on_special\tequal_reply")
for lang in ('en', 'de', 'ko'):
    model = res/'translation/ru' if lang == 'en' else packs/(lang+'-ru')
    batch = [r for r in data if r['lang']==lang and r['beam']==2 and r['run']==0]
    replies = subprocess.run([root/'attention', model, lang], text=True, capture_output=True,
                             input=''.join(row['src']+'\n' for row in batch), check=True)
    lines = replies.stdout.splitlines()
    assert len(lines)==len(batch)
    for row, reply in zip(batch,lines):
        fields = reply.split('\t', 5)
        assert len(fields)==6
        print(lang, row['idx'], *fields[:5], int(row['out']==fields[5].strip()), sep='\t')
