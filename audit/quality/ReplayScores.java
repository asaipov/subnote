import java.nio.file.*;
import java.util.*;
import java.io.*;
import java.util.zip.*;

final class ReplayScores {
    private static int metric(LiveCheck check,String field)throws Exception{
        try{return LiveCheck.class.getDeclaredField(field).getInt(check);}
        catch(NoSuchFieldException olderBuild){return 0;}
    }
    public static void main(String[] args)throws Exception{
        var dir=Path.of(args[0]);String profile=args[1];
        System.out.println("lang\tfile\tid\tsamples\tunits\tfirst\thistory\tdecoder\tcompared\tchanged\tpublished\tseen\tdeferred\tfirst_units\thistory_units");
        for(int p=2;p<args.length;p++){
            var lang=VideoLanguage.valueOf(args[p]);
            boolean chars=lang==VideoLanguage.KO;
            for(var row:Files.readAllLines(dir.resolve(lang.code+".ref"))){
                var cols=row.split("\t");
                var f=dir.resolve(profile).resolve(cols[0]+".gz");
                var flow=new Captions(Captions.Mode.BALANCED,s->true,page->{});
                var words=new ArrayList<String>();var times=new ArrayList<String>();
                var full=new ArrayList<String>();
                var ref=FleursReplay.units(cols[3],chars);
                var tick=new long[1];
                var pub=new Nemotron.Publisher(false,false,e->{
                    if(!e.revision())for(String unit:FleursReplay.units(e.words(),chars)){
                        words.add(unit);
                        times.add(unit+"@"+tick[0]);
                    }
                    flow.accept(e,0);
                });
                pub.english=lang==VideoLanguage.EN;
                pub.lead=pub.english?0:6400;
                pub.check.rank=Boolean.getBoolean("rank")&&pub.english;
                try(var in=new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(f))))){
                    for(String line;(line=in.readLine())!=null;){
                        var fields=line.split("\t",3);
                        int n=Integer.parseInt(fields[0]);
                        if("resume".equals(fields[1])){pub.resume(n);continue;}
                        boolean end="end".equals(fields[1]);tick[0]=pub.origin+n;
                        pub.update(fields[2],n,end);
                        if(end){
                            pub.lead=0;
                            full.addAll(FleursReplay.units((String)Json.object(fields[2]).get("text"),chars));
                        }
                    }
                }
                List<String> history=FleursReplay.units(flow.transcript(),chars);
                System.out.printf("%s\t%s\t%s\t%s\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%s%n",lang,cols[0],cols[1],cols[4],ref.size(),
                    FleursReplay.distance(ref,words),FleursReplay.distance(ref,history),FleursReplay.distance(ref,full),
                    pub.check.comparisons,pub.check.changes,pub.check.published,metric(pub.check,"disagreements"),metric(pub.check,"delayed"),String.join(" ",times)+"\t"+String.join(" ",history));
            }
        }
    }
}
