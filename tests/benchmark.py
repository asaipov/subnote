"""Replay a local English sample through a built Subnote jar. No system capture."""
import argparse
from pathlib import Path
import tempfile
import subprocess as sp
import os
import wave
import re
from compare_transcript import words, distance

def normal(text):
    return [{"mr": "mister", "mrs": "missus"}.get(w, w) for w in words(text)]

def evaluate(jar, pcm, ref, mode, engine, classes):
    cp = os.pathsep.join((str(jar), str(classes)))
    runtime = jar.parent.parent / 'runtime'
    if os.name=='nt': runtime = runtime / 'bin' / 'java.exe'
    elif (runtime/'lib/runtime/bin/java').is_file(): runtime = runtime / 'lib/runtime/bin/java'
    elif (runtime/'Contents/Home/bin/java').is_file(): runtime = runtime / 'Contents/Home/bin/java'
    else: runtime = runtime / 'bin/java'
    java = runtime
    result = sp.run([str(java) if java.is_file() else 'java', '-Djava.awt.headless=true',
                     '-cp', cp, 'Measure', engine, mode, str(pcm)],
                    stdout=sp.PIPE, text=True, encoding='utf-8', timeout=200, check=True)
    live = ' '.join(re.findall(r'^\d+ (?:#\d+ )?ASR (.*?) \|', result.stdout, re.M))
    history = re.findall(r'^FINAL (.+)$', result.stdout, re.M)
    if not live.strip() or len(history) != 1:
        raise ValueError('Missing live or final transcript')
    return distance(ref, normal(live)), distance(ref, normal(history[0]))

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('audio', type=Path)
    parser.add_argument('reference', type=Path)
    parser.add_argument('jars', type=Path, nargs='+')
    parser.add_argument('--mode', choices=['BALANCED','CINEMA'], default='BALANCED')
    parser.add_argument('--engine', choices=['SMALL','NEMOTRON'], default='NEMOTRON')
    args = parser.parse_args()
    with wave.open(str(args.audio)) as wav:
        if (wav.getframerate(), wav.getnchannels(), wav.getsampwidth()) != (16000,1,2):
            parser.error('Expected 16 kHz mono PCM16')
        if wav.getnframes() > 16000*160:
            parser.error('Use clips of 160 seconds or less')
    ref = normal(args.reference.read_text(encoding='utf-8'))
    if not ref:
        parser.error('Empty reference')
    src = Path(__file__).resolve().parent
    with tempfile.TemporaryDirectory() as classes:
        for jar in args.jars:
            jar = jar.resolve(strict=True)
            sp.run(['javac', '--release', '17', '-encoding', 'UTF-8', '-cp', str(jar),
                    '-d', classes, str(src/'Measure.java'), str(src/'Replay.java')], check=True)
            live, history = evaluate(jar, args.audio.resolve(), ref, args.mode, args.engine, classes)
            print(f'{jar}  words {len(ref)}  live {live} ({live/len(ref):.1%})  history {history} ({history/len(ref):.1%})')
if __name__ == '__main__':
    main()
