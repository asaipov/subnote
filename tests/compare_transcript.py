"""Count English word edits against a reference transcript for a Measure replay."""
import re
import sys
from pathlib import Path


def words(s):
    return re.findall(r"\d+(?:[.,]\d+)*%?|[a-z]+(?:'[a-z]+)*", s.lower().replace("’", "'"))


def distance(a, b):
    row = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        next_row = [i]
        for j, y in enumerate(b, 1):
            next_row.append(min(row[j-1] + (x != y), row[j] + 1, next_row[-1] + 1))
        row = next_row
    return row[-1]


def score(reference, data):
    live = ' '.join(re.findall(r'^\d+ (?:#\d+ )?ASR (.*?) \|', data, re.M))
    history = re.findall(r'^FINAL (.+)$', data, re.M)
    if not reference or not live.strip() or len(history) != 1:
        raise ValueError('Provide non-empty English reference and one complete Measure log')
    return distance(reference, words(live)), distance(reference, words(history[0]))


if __name__ == '__main__':
    if len(sys.argv) < 3:
        raise SystemExit('Usage: python3 compare_transcript.py reference.txt replay.log [other.log ...]')
    reference = words(Path(sys.argv[1]).read_text(encoding="utf-8"))
    print(f"Reference words: {len(reference)}")
    for path in sys.argv[2:]:
        live, history = score(reference, Path(path).read_text(encoding="utf-8"))
        print(f"{Path(path).name}: live edits {live}, history edits {history}")
