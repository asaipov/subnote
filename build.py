"""Rebuild the desktop jar and run offline tests using a JDK 17+."""
from pathlib import Path
import tempfile, subprocess, os, zipfile, sys
root=Path(__file__).resolve().parent
os.chdir(root)
def tool(name):
    return str(Path(os.environ["JAVA_HOME"])/"bin"/name) if "JAVA_HOME" in os.environ else name
def compile_java(src,out,*extra):
    subprocess.run([tool("javac"),"--release","17","-encoding","UTF-8","-d",out,*extra,*sorted(Path(src).glob("*.java"))],check=True)
with tempfile.TemporaryDirectory() as tmp:
    classes=Path(tmp)/"classes"
    tests=Path(tmp)/"tests"
    compile_java("src",classes,"-cp","lib/*")
    if not Path("dictionary.tsv.gz").exists():
        subprocess.run([sys.executable,"dictionary.py"],check=True)
    with zipfile.ZipFile("Subnote.jar","w",zipfile.ZIP_DEFLATED) as z:
        z.writestr("META-INF/MANIFEST.MF","Manifest-Version: 1.0\r\nMain-Class: Subnote\r\nClass-Path: "+"\r\n  ".join(str(f.as_posix()) for f in sorted(Path("lib").glob("*.jar")))+"\r\n\r\n")
        z.write("english-ngram.gz",compress_type=zipfile.ZIP_STORED)
        z.write("dictionary.tsv.gz",compress_type=zipfile.ZIP_STORED)
        z.write("lexicons/ru.forms",compress_type=zipfile.ZIP_STORED)
        for name in ("de", "ko"):
            for ext in (".tsv.gz",".forms.gz"):
                z.write(Path("lexicons")/(name+ext),compress_type=zipfile.ZIP_STORED)
        for f in ["FreeDict.txt","FreeDict-COPYING.txt","Lexicons.txt"]:z.write(Path("licenses")/f)
        for f in sorted(classes.rglob("*.class")):
            z.write(f,f.relative_to(classes))
    compile_java("tests",tests,"-cp","Subnote.jar")
    subprocess.run([tool("java"),"-Djava.awt.headless=true","-cp","Subnote.jar"+os.pathsep+str(tests),"Tests",*sys.argv[1:]],check=True,timeout=120)
    if len(sys.argv)>1: subprocess.run([tool("java"),"-cp","Subnote.jar"+os.pathsep+str(tests),"Replay",sys.argv[1]],check=True,timeout=100)
