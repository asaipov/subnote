"""Regression test for the packaged native speech worker, no audio capture.
Usage: python tests/noise.py path/to/stage path/to/whisper.cpp/samples/jfk.wav
"""
from pathlib import Path
import array
import math
import os
import random
import subprocess
import sys
import wave


def samples(fixture):
    rng = random.Random(471)
    n = 4 * 16000
    yield "silence", [0.] * n
    yield "white", [rng.gauss(0, .085) for _ in range(n)]
    yield "hum", [.25 * math.sin(2 * math.pi * i * 60 / 16000) + rng.gauss(0, .006)
                  for i in range(n)]
    yield "taps", [rng.gauss(0, .14) * math.exp(-(i % 4310) / 115) for i in range(n)]
    yield "chord", [sum(.085 * math.sin(2 * math.pi * i * f / 16000)
                         for f in (220, 330, 440, 554.36)) for i in range(n)]
    with wave.open(str(fixture)) as w:
        if (w.getframerate(), w.getnchannels(), w.getsampwidth()) != (16000, 1, 2):
            raise ValueError('Expected 16 kHz PCM16 mono')
        pcm = [v / 32768 for v in array.array('h', w.readframes(n))]
    yield "speech", pcm
    yield "speech+noise", [x + rng.gauss(0, .025) for x in pcm]


def main(stage, fixture):
    folder = stage.resolve() / 'bin'
    exe = folder / ('SubnoteSpeech.exe' if os.name == 'nt' else 'SubnoteSpeech')
    vad = folder / 'ggml-silero-v6.2.0.bin'
    env = dict(os.environ, SUBNOTE_DEVICE='cpu')
    if (folder / 'libggml-metal.so').exists():
        env['SUBNOTE_BACKENDS'] = str(folder)
    for name, audio in samples(fixture):
        frames = len(audio) // 512
        pcm = array.array('f', audio[:frames * 512]).tobytes()
        scores = subprocess.run([exe, vad, '--vad'], input=pcm, env=env,
                                check=True, stdout=subprocess.PIPE, timeout=30).stdout
        if not scores or len(scores) != frames:
            raise RuntimeError(f'{name}: missing VAD frames')
        fraction = sum(p >= 128 for p in scores) / frames
        print(name, fraction)
        if name.startswith('speech') and fraction < .1:
            raise RuntimeError(f'{name}: missed speech')
        if name in ('silence', 'white', 'hum') and fraction > .1:
            raise RuntimeError(f'{name}: false speech')


if __name__ == '__main__':
    main(*map(Path,sys.argv[1:]))
