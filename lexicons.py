"""Rebuild compact local word indices from the archives cited in licenses/Lexicons.txt."""
from collections import defaultdict
from pathlib import Path
import gzip
import hashlib
import io
import json
import re
import sys
import tarfile
import unicodedata
import xml.etree.ElementTree as ET


def save(code, entries):
    words = defaultdict(dict)
    for key, definition in entries:
        word = unicodedata.normalize("NFC", " ".join(key.lower().split()))
        gloss = " ".join(definition.replace("\u0301", "").split()).strip(" —")
        if not (0 < len(word) <= 80 and 0 < len(gloss) <= 90 and re.search("[а-яёА-ЯЁ]", gloss)):
            continue
        if not re.fullmatch(r"[а-яёА-ЯЁ ,.()/-]+", gloss):
            continue
        words[word][gloss] = None
    if not words:
        raise ValueError("Empty dictionary")
    text = "".join("\t".join([word, *words[word]]) + "\n" for word in sorted(words))
    dest = Path(__file__).parent / "lexicons"
    dest.mkdir(exist_ok=True)
    (dest / (code+".tsv.gz")).write_bytes(gzip.compress(text.encode(), mtime=0))
    print(code, len(words))


def german(data):
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:xz") as archive:
        stream = archive.extractfile("deu-rus/deu-rus.tei")
        for _, entry in ET.iterparse(stream):
            if not entry.tag.endswith("}entry"):
                continue
            word = entry.findtext("{*}form/{*}orth", "")
            for gloss in entry.findall('.//{*}cit[@type="trans"]/{*}quote'):
                yield word, gloss.text or ""
            entry.clear()


def korean(data):
    for line in data.splitlines():
        obj = json.loads(line)
        if obj["lang_code"]!="ko" or not re.fullmatch("[가-힣 ]+", obj["word"]):
            continue
        for sense in obj.get("senses", []):
            for gloss in sense.get("glosses", []):
                text = re.sub(r"^(?:[а-яё]+\.\s+)+", "", gloss)
                text = re.sub(r"\s*\([^)]*\)\s*—?$", "", text)
                for variant in re.split(r"[,;] ", text):
                    yield obj["word"], variant


if __name__ == "__main__":
    de, ko = [Path(p).read_bytes() for p in sys.argv[1:]]
    if hashlib.sha512(de).hexdigest() != "7f276dd958506f6c331a4ebadc9d80af4ad0c8a4f0bf48a3d655ec0d1e75782f254f8f5c97e2e7d28caa82a615a356750ad257affb27b75432c494ee65e50ea8":
        raise ValueError("Unexpected FreeDict input")
    if hashlib.sha256(ko).hexdigest() != "5c406b14097f0953ad0af7b6a6368b60886963729c54d3038fe59f9dc546eab0":
        raise ValueError("Unexpected Wiktextract input")
    save("de", german(de))
    save("ko", korean(ko))
