from pathlib import Path
import hashlib
root=Path(__file__).parent
dest=root/'continuous'
dest.mkdir(exist_ok=True)
for lang in ('en','de','ko'):
 rows=[line.split('\t') for line in (root/(lang+'.ref')).read_text().splitlines()]
 data=bytes(4000*4).join((root/row[0]).read_bytes() for row in rows)
 name=lang+'-all.raw'
 (dest/name).write_bytes(data)
 (dest/(lang+'.ref')).write_text('\t'.join([name,'all','combined',' '.join(row[3] for row in rows),str(len(data)//4),hashlib.sha256(data).hexdigest()])+'\n')
