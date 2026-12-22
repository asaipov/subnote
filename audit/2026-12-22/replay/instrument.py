from pathlib import Path
src=Path('src/Nemotron.java').read_text()
def sub(before,after):
 global src
 assert src.count(before)==1
 src=src.replace(before,after)
sub('var raw=Json.object(json);','if(!Dual.compare)Dual.tap(this,json,samples,end);long stamp=System.nanoTime();var raw=Json.object(json);')
sub('if(!end&&!instant&&!phrases)limit=', 'if(!Dual.compare&&!end&&!instant&&!phrases)limit=')
sub('double[] score=timed.scores();','double[] score=timed.scores();if(!Dual.compare&&!words.isEmpty()&&!end){Dual.updates++;if(score!=null)Dual.scored++;}')
sub('return blanks>=8;', 'if(!Dual.compare)Dual.updateCost+=System.nanoTime()-stamp;return blanks>=8;')
sub('publisher.update(send(eof,0),samples,true);','long t=System.nanoTime();var finalJson=send(eof,0);Dual.flush+=System.nanoTime()-t;publisher.update(finalJson,samples,true);')
sub("publisher.resume(samples);","publisher.resume(samples); Dual.control.publisher.resume(samples);")
Path(__file__).with_name('Nemotron.java').write_text(src)
