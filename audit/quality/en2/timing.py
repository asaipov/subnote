"""Align the exact concatenated AMI samples with the public manual word tier."""
from pathlib import Path
import io, re, sys, zipfile, xml.etree.ElementTree as ET
import numpy as np
import pyarrow.parquet as pq
import soundfile as sf
from difflib import SequenceMatcher

def tokens(text):
    return re.findall('[a-z0-9]+',text.lower().replace("'",'').replace('’',''))

def align(ref,hyp):
    match=SequenceMatcher(None,[w for w,_ in ref],[w for w,_ in hyp],autojunk=False)
    return [(ref[i+k],hyp[j+k]) for i,j,n in match.get_matching_blocks() for k in range(n)]

def extract(stage,root):
    rows={r['audio_id']:r for r in pq.read_table(stage/'ami4.parquet',filters=[('meeting_id','=','TS3004d')]).to_pylist()}
    xml={}
    with zipfile.ZipFile(stage/'ami-words.zip') as archive:
        for i,c in enumerate('ABCD'):
            data=archive.read(f'words/TS3004d.{c}.words.xml')
            xml[i]=[(float(w.attrib['starttime']),float(w.attrib['endtime']),w.text)
                    for w in ET.fromstring(data) if w.tag=='w' and w.text and
                    'starttime' in w.attrib and 'endtime' in w.attrib and w.get('punc')!='true']
    for index in (0,1):
        pcm=(root/'meeting'/f'meeting{index}.raw').read_bytes()
        position=0
        correct=total=0
        with (root/f'ami{index}.times').open('w') as f:
            for uid in (root/'meeting/en.ref').read_text().splitlines()[index].split('\t')[2].split(','):
                row=rows[uid]
                audio,hz=sf.read(io.BytesIO(row['audio']['bytes']),dtype='float32')
                assert hz==16000 and pcm[position:position+audio.nbytes]==audio.tobytes(),uid
                words=xml[int(uid.split('_')[2][1:])]
                lo,hi=round(row['begin_time'],2),round(row['end_time'],2)
                ref=[(token,position/64+round((end-lo)*1000)) for start,end,word in words
                     if start>=lo-.005 and end<=hi+.005 and end>=start for token in tokens(word)]
                hyp=[(word,0) for word in tokens(row['text'])]
                pairs=align(ref,hyp)
                total+=len(hyp)
                correct+=len(pairs)
                for ((word,end),_) in pairs:
                    print(word,int(end),sep='\t',file=f)
                position+=audio.nbytes+16000
        print(index,'aligned to XML',correct,total,'bytes',position,len(pcm))
        assert position==len(pcm) and correct>.85*total

def measure(path,log,seconds):
    ref=[(w,int(t)) for w,t in (s.split('\t') for s in path.read_text().splitlines()) if int(t)<=seconds*1000]
    hyp=[(w,int(ms)) for ms,text in (s.split('\t',1) for s in log.read_text().splitlines()) for w in tokens(text)]
    pairs=align(ref,hyp)
    delta=np.array([seen-end for ((_,end),(_,seen)) in pairs if end>=10000])
    print(log.name,len(ref),len(hyp),len(pairs),len(delta),sum(delta<0),np.percentile(delta,[10,50,90,95]),sum(delta<=300))
if __name__=='__main__':
    if sys.argv[1]=='prepare':extract(*map(Path,sys.argv[2:]))
    else:measure(Path(sys.argv[1]),Path(sys.argv[2]),int(sys.argv[3]))
