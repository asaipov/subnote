"""Compile one ablation at a time without adding switches to the application."""
from pathlib import Path
import sys,subprocess as sp,shutil
w=Path(sys.argv[1])
root=w/'base'
for variant in ('boundary','dispute','combined'):
    work=w/variant;work.mkdir(exist_ok=True)
    (work/'lib').symlink_to((root/'lib').resolve(),target_is_directory=True) if not (work/'lib').exists() else None
    changed=[]
    for name in ('LiveCheck','Nemotron','Hypotheses'):
        p=Path('src')/(name+'.java')
        src=p.read_text()
        if variant=='boundary':src=src.replace('if(disputed>=0)check.disputed=', 'if(false)check.disputed=')
        if variant=='dispute':src=src.replace('Hypotheses.aligned(', 'Speech.Agreement.aligned(')
        target=work/p.name;target.write_text(src);changed.append(target)
    jar=work/'Subnote.jar';shutil.copy2(root/'Subnote.jar',jar)
    sp.run(['javac','--release','17','-cp',jar,'-d',work/'classes',*changed],check=True)
    import zipfile
    updates={f.name:f for f in (work/'classes').glob('*.class')}
    with zipfile.ZipFile(root/'Subnote.jar') as old,zipfile.ZipFile(jar,'w',zipfile.ZIP_DEFLATED) as out:
        for info in old.infolist():
            if info.filename not in updates:out.writestr(info,old.read(info))
        for name,f in updates.items():out.write(f,name)
