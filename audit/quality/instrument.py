from pathlib import Path
import sys
a,b=map(Path,sys.argv[1:])
src=a.read_text()
for old,new in [('if(verify)env.put("SUBNOTE_NBEST"', 'if(!Boolean.getBoolean("noPaths"))env.put("SUBNOTE_NBEST"'),
                ('var raw=Json.object(json);','Capture.emit(samples,end?"end":"step",json);var raw=Json.object(json);'),
                ('publisher.resume(samples);','Capture.emit(samples,"resume","");publisher.resume(samples);')]:
    assert src.count(old)==1
    src=src.replace(old,new)
b.write_text(src)
