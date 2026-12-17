"""Reproduce the Subnote continuous English test using a local LibriSpeech test-clean tar.gz."""
import argparse
import array
import math
from pathlib import Path
import random
import subprocess
import sys
import tarfile
from compare_transcript import distance, words


def prepare(archive, dest, ffmpeg):
    if sys.byteorder != "little":
        raise RuntimeError("Requires a little-endian host")
    keys = Path(__file__).with_name("speakers40.txt").read_text().splitlines()
    clips, refs = {}, {}
    with tarfile.open(archive, "r|gz") as tar:
        for entry in tar:
            p = Path(entry.name)
            if not entry.isfile():
                continue
            if p.suffix == ".flac" and p.stem in keys:
                clips[p.stem] = tar.extractfile(entry).read()
            if p.name.endswith(".trans.txt"):
                for line in tar.extractfile(entry).read().decode().splitlines():
                    key, text = line.split(" ", 1)
                    if key in keys:
                        refs[key] = text
    if len(clips) != 40 or len(refs) != 40:
        raise ValueError("Incomplete test-clean corpus")
    dest.mkdir(exist_ok=True, parents=True)
    (dest/"other.ref").write_text(" ".join(refs[k] for k in keys))
    rng = random.Random(819)
    # The original 1.7 sampler consumed 112 random 32-bit values selecting and shuffling the speakers.
    for _ in range(112):
        rng.getrandbits(32)
    with (dest/"clear.pcm").open("wb") as a, (dest/"level.pcm").open("wb") as b, (dest/"noise.pcm").open("wb") as c:
        for j, k in enumerate(keys):
            pcm = array.array("f", subprocess.check_output(
                [ffmpeg, "-v", "error", "-i", "-", "-ar", "16000", "-ac", "1", "-f", "f32le", "-"], input=clips[k]))
            rms = math.sqrt(sum(x*x for x in pcm)/len(pcm))
            pcm.extend([0.0]*4000)
            pcm.tofile(a)
            array.array("f", (x*(.02 if j%2 else 1) for x in pcm)).tofile(b)
            array.array("f", (x+rng.uniform(-1, 1)*math.sqrt(.3)*rms for x in pcm)).tofile(c)
    (dest/"empty.pcm").write_bytes(bytes(60*64000))


def tokens(text):
    return [dict(mr="mister", mrs="missus").get(w, w) for w in words(text)]


def score(dest, result):
    ref = tokens((dest/"other.ref").read_text())
    for line in result.read_text(encoding="utf-8").splitlines():
        name, live, history, timed, total = line.split("\t")
        reference = [] if name == "empty.pcm" else ref
        counts = [distance(reference, tokens(t)) for t in (live, history)]
        print(name, "reference", len(reference), "live", counts[0], "history", counts[1], "timed", timed, "/", total)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("--archive", type=Path)
    parser.add_argument("--ffmpeg", default="ffmpeg")
    parser.add_argument("--results", type=Path)
    args = parser.parse_args()
    if args.archive:
        prepare(args.archive, args.directory, args.ffmpeg)
    if args.results:
        score(args.directory, args.results)
    if not (args.archive or args.results):
        parser.error("Use --archive or --results")
