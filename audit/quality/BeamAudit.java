import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.nio.file.*;

// Evaluate complete hypotheses on clips with one final decoder response.
// The selector cannot see the reference. Oracle scores are diagnostic only.
final class BeamAudit {
    record Candidate(List<String> units,double weight){}
    static List<Candidate> paths(Map<?,?> response,boolean chars){
        var set=new LinkedHashMap<List<String>,Double>();
        set.put(FleursReplay.units((String)response.get("text"),chars),1.0);
        if(response.get("nbest") instanceof List<?> paths)for(var item:paths){
            if(!(item instanceof Map<?,?> m)||!(m.get("gap") instanceof Number raw)
                ||!(m.get("path") instanceof Map<?,?> path)||!(path.get("text") instanceof String text))continue;
            double gap=raw.doubleValue();
            if(Double.isFinite(gap)&&gap>=0)set.merge(FleursReplay.units(text,chars),Math.exp(-gap),Math::max);
        }
        return set.entrySet().stream().map(e->new Candidate(e.getKey(),e.getValue())).toList();
    }
    static Candidate mbr(List<Candidate> paths){
        Candidate winner=null;
        double low=Double.POSITIVE_INFINITY;
        for(var x:paths){
            double risk=0;
            for(var y:paths)if(x!=y)risk+=y.weight()*FleursReplay.distance(x.units(),y.units());
            if(risk+1e-8<low){low=risk;winner=x;}
        }
        return winner;
    }
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]);
        System.out.println("lang\tfile\tunits\tpaths\tprimary\tconsensus\toracle\tchanged");
        for(int i=1;i<args.length;i++){
            boolean chars=args[i].equals("KO");
            for(String line:Files.readAllLines(root.resolve(args[i].toLowerCase(Locale.ROOT)+".ref"))){
                var row=line.split("\t");
                var f=root.resolve("beam").resolve(row[0]+".gz");
                try(var in=new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(f))))){
                    var ends=in.lines().map(s->s.split("\t",3)).filter(parts->parts[1].equals("end")).toList();
                    if(ends.size()!=1)continue;
                    var candidates=paths(Json.object(ends.get(0)[2]),chars);
                    var picked=mbr(candidates);
                    var ref=FleursReplay.units(row[3],chars);
                    int best=candidates.stream().mapToInt(x->FleursReplay.distance(ref,x.units())).min().orElseThrow();
                    System.out.printf("%s\t%s\t%d\t%d\t%d\t%d\t%d\t%d%n",args[i],row[0],ref.size(),candidates.size(),
                        FleursReplay.distance(ref,candidates.get(0).units()),FleursReplay.distance(ref,picked.units()),
                        best,picked==candidates.get(0)?0:1);
                }
            }
        }
    }
}
