"""Optional benchmark only. Requires numpy, sherpa-onnx and an extracted
Nemotron streaming transducer. Writes simulated input-clock traces for Trace.
Example: python tests/nemotron_trace.py model_dir out_dir sample.wav
"""
from pathlib import Path
import sys
import time
import wave
import numpy as np
import sherpa_onnx

def run(recognizer, path, target):
    with wave.open(str(path)) as f:
        assert (f.getframerate(), f.getsampwidth(), f.getnchannels()) == (16000, 2, 1)
        pcm = np.frombuffer(f.readframes(f.getnframes()), dtype='<i2').astype('float32') / 32768
    frames = np.concatenate([pcm, np.zeros(32000, dtype=np.float32)])
    stream = recognizer.create_stream()
    available = 0
    with target.open('w', encoding='utf-8') as out:
        for i in range(0, len(frames), 320):
            chunk = frames[i:i + 320]
            stream.accept_waveform(16000, chunk)
            if not recognizer.is_ready(stream):
                continue
            begin = time.perf_counter()
            while recognizer.is_ready(stream):
                recognizer.decode_stream(stream)
            text = recognizer.get_result(stream).strip()
            available = max(available, (i + len(chunk)) / 16) + (time.perf_counter() - begin) * 1000
            print(round(available), 0, text, sep='\t', file=out)
        stream.input_finished()
        begin = time.perf_counter()
        while recognizer.is_ready(stream):
            recognizer.decode_stream(stream)
        available = max(available, len(frames) / 16) + (time.perf_counter() - begin) * 1000
        print(round(available), 1, recognizer.get_result(stream).strip(), sep='\t', file=out)

if __name__ == '__main__':
    root, dest = map(Path, sys.argv[1:3])
    dest.mkdir(exist_ok=True, parents=True)
    def model(pattern):
        found = list(root.rglob(pattern))
        if len(found) != 1:
            raise ValueError(f'Expected exactly one {pattern} in {root}')
        return str(found[0])
    engine = sherpa_onnx.OnlineRecognizer.from_transducer(
        tokens=model('tokens.txt'), encoder=model('encoder*.onnx'), decoder=model('decoder*.onnx'),
        joiner=model('joiner*.onnx'), num_threads=2, sample_rate=16000, feature_dim=128,
        decoding_method='greedy_search')
    for src in map(Path, sys.argv[3:]):
        run(engine, src, dest / (src.stem + '.trace'))
