from pathlib import Path
import tarfile,struct,hashlib,sys
r=Path(__file__).parent
sub=sys.argv[1]
src=r/(sub+'.tar.gz')
refs={row[1]:row for row in (ln.split('\t') for ln in (r/(sub+'.tsv')).read_text().splitlines()) if len(row)>5}
seen=set(line.split('\t')[1] for line in Path('tests/fleurs-results.tsv').read_text().splitlines()[1:])
rows=[]
try:
 with tarfile.open(src,'r|gz') as f:
  for ent in f:
   name=Path(ent.name).name
   if name not in refs:continue
   row=refs[name]
   if row[0] in seen:continue
   raw=f.extractfile(ent).read()
   assert struct.unpack_from('<HHI',raw,20)==(3,1,16000)
   p=raw.index(b'data')+8
   data=raw[p:p+int.from_bytes(raw[p-4:p],'little')]
   assert len(data)==int(row[5])*4
   seen.add(row[0]);file=sub[:2]+row[0]+'.raw'
   (r/file).write_bytes(data)
   rows.append('\t'.join((file,row[0],name,row[3],row[5],hashlib.sha256(data).hexdigest())))
   if len(rows)==12:break
except (EOFError,tarfile.ReadError):pass
if len(rows)!=12: raise ValueError(f'Expected 12 complete recordings for {sub}')
(r/(sub[:2]+'.ref')).write_text('\n'.join(rows)+'\n')
print(sub,len(rows),sum(int(line.split('\t')[4]) for line in rows)/16000)
