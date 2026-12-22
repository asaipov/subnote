"""Generate the time-aligned history and uncertainty ablations from the frozen baseline."""
from pathlib import Path
import shutil, subprocess as sp, sys, zipfile

w=Path(sys.argv[1])
base=w/'base'
for name in ['timing','confidence','both']:
    path=w/name
    path.mkdir(exist_ok=True)
    lib=path/'lib'
    if not lib.exists():lib.symlink_to((base/'lib').resolve(),target_is_directory=True)
    def edit(text,a,b):
        assert text.count(a)==1,a
        return text.replace(a,b)
    sources=[]
    for cls in ['Nemotron','LiveCheck']:
        p=path/(cls+'.java')
        src=(base/'src'/p.name).read_text()
        if cls=='Nemotron' and name!='confidence':
            src=edit(src,'if(!english)publishedSpans.addAll(emitted);','publishedSpans.addAll(emitted);')
            src=edit(src,'if(!english)for(var line:closedLines)','for(var line:closedLines)')
            src=edit(src,'''                if(!english&&!rankedLine&&lineStart<limit&&first>=lineStart){
                    closedLines.add(new Closed(segment,lineStart,limit,visible,lineFirst,List.copyOf(publishedSpans)));
                }
''','')
            src=edit(src,'                publishedSpans.clear();','''                if(!rankedLine&&lineStart<limit&&first>=lineStart){
                    closedLines.add(new Closed(segment,lineStart,limit,visible,lineFirst,List.copyOf(publishedSpans)));
                }
                publishedSpans.clear();''')
        if cls=='LiveCheck' and name!='timing':
            src=edit(src,'    boolean rank;', '    boolean rank;\n    int disagreements,delayed;')
            src=edit(src,'                if(samples-since<wait){','''                if(!stable&&score!=null&&score.length==n&&score[i]<-.15&&wait==0){
                    disagreements++;
                    if(samples-since<2560)delayed++;
                    wait=2560;
                }
                if(samples-since<wait){''')
        p.write_text(src)
        sources.append(p)
    classes=path/'classes'
    sp.run(['javac','--release','17','-cp',base/'Subnote.jar','-d',classes,*sources],check=True)
    updates={f.name:f for f in classes.glob('*.class')}
    with zipfile.ZipFile(base/'Subnote.jar') as old,zipfile.ZipFile(path/'Subnote.jar','w') as new:
        for info in old.infolist():
            if info.filename not in updates:new.writestr(info,old.read(info))
        for filename,f in updates.items():new.write(f,filename)
