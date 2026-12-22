"""Paired laboratory mixes. Requires numpy, soundfile, a local RNNoise library,
and the two original music samples listed below. No playback. Offline only.
"""
import ctypes as c,hashlib,sys
from pathlib import Path
import numpy as np
import soundfile as sf
root=Path(sys.argv[1])
digest=lambda data:hashlib.sha256(data).hexdigest()
rn=c.CDLL(str(Path(sys.argv[2]).resolve()))
rn.rnnoise_create.argtypes=[c.c_void_p]
rn.rnnoise_create.restype=c.c_void_p
rn.rnnoise_destroy.argtypes=[c.c_void_p]
rn.rnnoise_destroy.restype=None
rn.rnnoise_process_frame.argtypes=[c.c_void_p,c.c_void_p,c.c_void_p]
rn.rnnoise_process_frame.restype=c.c_float
assert rn.rnnoise_get_frame_size()==480
def resample(y,src,dst):
    # Band-limit before downsampling. Use integer phases for rational rates.
    if src==dst:return y
    n=round(len(y)*dst/src)
    rate=dst/src; t=np.arange(-32,33)
    kernel=np.sinc(t*min(1.,rate))*np.hamming(len(t))
    x=np.arange(n)/rate
    return np.interp(x,np.arange(len(y)),np.convolve(y,kernel/kernel.sum(),mode='same'))
def suppress(y):
    # Sinc interpolation to 48 kHz. Preserve the frame delay and append a
    # zero-padded tail to allow the last speech frame to reach the output.
    kernel=np.sinc(np.arange(-48,49)/3)*np.hamming(97)
    signal=np.zeros((len(y)//160+4)*480,dtype=np.float32)
    signal[:len(y)*3:3]=y*32768
    signal=np.convolve(signal,kernel*3/kernel.sum(),'same').astype('<f4')
    st=rn.rnnoise_create(None)
    if not st:raise RuntimeError('RNNoise')
    try:
        for frame in signal.reshape(-1,480):
            rn.rnnoise_process_frame(st,frame.ctypes.data,frame.ctypes.data)
    finally:rn.rnnoise_destroy(st)
    out=np.convolve(signal,kernel/kernel.sum(),'same')[::3]/32768
    return out[:len(y)+480]
def rms(y):return max(float(np.sqrt(np.mean(y.astype(float)**2))),1e-8)
tracks=[]
for name,sha in [('Hungarian_Dance_number_5_-_Allegro_in_F_sharp_minor_(string_orchestra)','919b48aa4cc66a0357d2cd5728664c5ab8f15c4b3469460df4b59470d35d3e49'),
                 ('admiralbob77_-_Choice_-_Drum-bass','ac644f9645e7c15174e4a4f8561e4d1448d7f6e59ff6b0556b310ebbced879bc')]:
    p=root/(name+'.ogg')
    if digest(p.read_bytes())!=sha:raise ValueError(name)
    y,sr=sf.read(p,always_2d=True)
    tracks.append(resample(y.mean(axis=1),sr,16000))
for lang in sys.argv[3:] or ['en']:
    cases={k:[] for k in ['mix','filtered','clean_filtered','quiet']}
    for i,line in enumerate((root/'pilot'/(lang+'.ref')).read_text().splitlines()):
        f=line.split('\t')
        raw=(root/'pilot'/f[0]).read_bytes()
        assert digest(raw)==f[5]
        speech=np.frombuffer(raw,'<f4')
        track=tracks[i%2]
        offset=int(digest(f[0].encode())[:8],16)%len(track)
        music=track[(offset+np.arange(len(speech)))%len(track)]
        mix=speech+music*(rms(speech)/rms(music)*10**(-5/20))
        mix=(mix/max(1,np.abs(mix).max()/.98)).astype('<f4')
        for k,y in [('mix',mix),('filtered',suppress(mix)),('clean_filtered',suppress(speech)),('quiet',speech*.01)]:
            p=root/k;p.mkdir(exist_ok=True)
            data=np.asarray(y,dtype='<f4').tobytes()
            (p/f[0]).write_bytes(data)
            cases[k].append('\t'.join(f[:4]+[str(len(y)),digest(data)]))
    for k,lines in cases.items():(root/k/(lang+'.ref')).write_text('\n'.join(lines)+'\n')
