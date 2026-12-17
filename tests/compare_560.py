"""Test-only INT8 560 ms with the same unamplified audio & cut points as FP16.
Pass an app with INT8 160, the extracted 560 INT8 encoder, then PCM files.
Requires JDK17+ at build time. Output matches StreamAudit. No app is modified.
"""
import argparse,json,os,subprocess,tempfile
from pathlib import Path
from stage_audit import ROOT, change

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('app',type=Path)
    parser.add_argument('encoder',type=Path)
    parser.add_argument('pcm',nargs='+',type=Path)
    a=parser.parse_args()
    contents=a.app/'Contents'
    jar=contents/'Resources/Subnote.jar'
    # INT8 560 shares the decoder, joiner and vocabulary with INT8 160.
    src=(ROOT/'src/Nemotron.java').read_text()
    src=change(src,'"encoder.int8.onnx"',json.dumps(str(a.encoder.resolve(strict=True)),ensure_ascii=False))
    src=change(src,'71111f61b18e1e65e01e369434a5c0434868d2f44892742ae54240600c681209',
               '7d932213491ad355c6e5576705dc3494731a52af87d7a1b954559340147909d8')
    src=change(src,'config.fp16()?HALF:FILES','FILES')
    src=change(src,'config.fp16()?HALF_SHA:SHA','SHA')
    with tempfile.TemporaryDirectory() as tmp:
        path=Path(tmp)/'Nemotron.java'
        path.write_text(src)
        subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',tmp,'-cp',jar,
                        path,ROOT/'tests/StreamAudit.java'],check=True)
        subprocess.run([contents/'runtime/bin/java','-Djava.awt.headless=true','-Xmx384m',
                        '-Dsubnote.context=true','-Dsubnote.offline=true','-Dsubnote.half=true',
                        '-cp',tmp+os.pathsep+str(jar),'StreamAudit',*a.pcm],check=True)
if __name__=='__main__':main()
