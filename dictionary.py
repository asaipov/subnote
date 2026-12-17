"""Build the separate CC BY-SA dictionary. Pass a previously downloaded archive for offline builds."""
from pathlib import Path
import gzip, hashlib, io, re, sys, tarfile, urllib.request, xml.etree.ElementTree as ET
root=Path(__file__).resolve().parent
url="https://download.freedict.org/dictionaries/eng-rus/2026.12.07/freedict-eng-rus-2026.12.07.src.tar.xz"
checksum="951bd4d0ddf3a0f64176b6d80bba59c05ec347b98517b965e39d64ddb8a881010648e91732848f66490ac07785fd7d15a5357e18493c4cd925b118ea350da2d3"
data=Path(sys.argv[1]).read_bytes() if len(sys.argv)>1 else urllib.request.urlopen(url,timeout=90).read()
if hashlib.sha512(data).hexdigest()!=checksum: raise ValueError("Check FreeDict archive hash")
def clean(s):return ' '.join(s.replace('’',"'").replace('\u0301','').split())
def terms(s):
    skip={'the','from','with','that','more','than','into','which','when','such','some','used','for','one','and','who','its','other','something','someone','person','especially','are','can','not','have','usually','this'}
    return sorted(set(re.findall('[a-z]{3,}',s.lower()))-skip)
with tarfile.open(fileobj=io.BytesIO(data),mode="r:xz") as tar:
    xml=tar.extractfile("eng-rus/eng-rus.tei").read()
rows=[]
for _,node in ET.iterparse(io.BytesIO(xml)):
    if not node.tag.endswith('}entry'):continue
    key=clean(node.findtext('{*}form/{*}orth','')).lower()
    if not re.fullmatch("[a-z][a-z' -]{0,80}",key):node.clear();continue
    pos=node.findtext('{*}gramGrp/{*}pos','')
    for sense in node.findall('{*}sense'):
        gloss=[clean(x.text or '') for x in sense.findall('{*}cit[@type="trans"]/{*}quote')]
        gloss=[s for s in gloss if re.search('[а-яёА-ЯЁ]',s) and len(s)<=85 and '|' not in s]
        if not gloss:continue
        hints=terms(' '.join(d.text or '' for d in sense.findall('.//{*}def')))
        rows.append('\t'.join([key,pos,'|'.join(dict.fromkeys(gloss)), ' '.join(hints[:30])]))
    node.clear()
if len(rows)<45000: raise ValueError("Incomplete dictionary")
path=root/'dictionary.tsv.gz'
path.write_bytes(gzip.compress(('\n'.join(sorted(rows,key=lambda s:s.split('\t',1)[0]))+'\n').encode(),mtime=0))
print(len(rows),"senses",len(set(s.split('\t',1)[0] for s in rows)),"keys",path.stat().st_size,"bytes")
