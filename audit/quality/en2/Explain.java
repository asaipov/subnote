import java.nio.file.*;
import java.util.*;
class Explain {
 public static void main(String[] args)throws Exception{
    Path q=Path.of(args[0]);
    for(String name:List.of("meeting","read")){
        var before=Files.readAllLines(q.resolve("base-"+name+".tsv"));
        var after=Files.readAllLines(q.resolve("new-"+name+".tsv"));
        var refs=Files.readAllLines(q.resolve(name+"/en.ref"));
        for(int i=1;i<before.size();i++){
            var a=before.get(i).split("\t");var b=after.get(i).split("\t");
            if(a[14].equals(b[14]))continue;
            var ref=FleursReplay.units(refs.get(i-1).split("\t")[3],false);
            var x=a[14].split(" ");var y=b[14].split(" ");
            if(x.length!=y.length)continue;
            for(int k=0;k<x.length;k++)if(!x[k].equals(y[k])){
                var tmp=x.clone();tmp[k]=y[k];
                System.out.println(a[1]+" "+x[k]+" -> "+y[k]+" "+a[6]+" -> "+FleursReplay.distance(ref,List.of(tmp)));
            }
        }
    }
 }
}
