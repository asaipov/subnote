"""Extract a reproducible offline slice of google/fleurs without audio playback.

Place test.tsv and audio/test.tar.gz from each language in ROOT/de_de and
ROOT/ko_kr, or use ROOT/de_de.tsv and ROOT/de_de.part (a gzip prefix).
Run python3 tests/fleurs_pcm.py ROOT then FleursReplay ROOT. No network I/O.
"""
import argparse
from pathlib import Path
import struct
import tarfile


def extract(root, subset, count):
    directory = root / subset
    table = directory / "test.tsv" if directory.exists() else root / (subset + ".tsv")
    archive = directory / "audio/test.tar.gz" if directory.exists() else root / (subset + ".part")
    references = {}
    for line in table.read_text(encoding="utf-8").splitlines():
        row = line.split("\t")
        if len(row) >= 6:
            references[row[1]] = row
    seen = set()
    rows = []
    code = subset[:2]
    with tarfile.open(archive, "r|gz") as files:
        for entry in files:
            name = Path(entry.name).name
            if not entry.isfile() or name not in references:
                continue
            row = references[name]
            if row[0] in seen:
                continue
            wav = files.extractfile(entry).read()
            if wav[:4] != b"RIFF" or wav[8:12] != b"WAVE":
                raise ValueError(name)
            cursor = 12
            chunks = {}
            while cursor + 8 <= len(wav):
                label, size = struct.unpack_from("<4sI", wav, cursor)
                cursor += 8
                chunks[label] = wav[cursor:cursor + size]
                cursor += size + (size % 2)
            if struct.unpack_from("<HHI", chunks[b"fmt "]) != (3, 1, 16000):
                raise ValueError("Expected float32 mono at 16 kHz")
            audio = chunks[b"data"]
            if len(audio) != 4 * int(row[5]):
                raise ValueError("Sample count mismatch for " + name)
            filename = f"{code}{len(rows)}.raw"
            (root / filename).write_bytes(audio)
            rows.append("\t".join((filename, row[0], name, row[3], row[5])))
            seen.add(row[0])
            if len(rows) == count:
                break
    if len(rows) != count:
        raise ValueError("Not enough unique recordings")
    (root / (code + ".ref")).write_text("\n".join(rows) + "\n", encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("root", type=Path)
    parser.add_argument("--count", type=int, default=10)
    args = parser.parse_args()
    for language in ("de_de", "ko_kr"):
        extract(args.root, language, args.count)
