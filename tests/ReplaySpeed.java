import java.nio.file.*;
import java.util.*;
import java.io.*;

// Test-only replay of incremental snapshots. Timestamps are simulated sample
// positions, not screen latency. Keep recordings and transcripts local.
public class ReplaySpeed {
    public static void main(String[] args)throws Exception{
        for(String name:args)run(Path.of(name));
    }
    private static void run(Path input)throws Exception{
        long[] clock={0};
        var elapsed=new ArrayList<Long>();
        var emitted=new StringBuilder();
        var words=new StringBuilder();
        var view=new Captions(Captions.Mode.BALANCED,s->s.length()<=80,q->{});
        var pub=new Nemotron.Publisher(false,false,e->{
            if(!e.revision()&&!e.words().isEmpty()){
                for(String w:e.words().split(" ")){
                    emitted.append(clock[0]).append(",");
                    words.append(w).append(" ");
                }
            }
            view.accept(e,clock[0]);
        });
        boolean begin=true;
        long origin=0;
        try(var reader=Files.newBufferedReader(input)){
            for(String row;(row=reader.readLine())!=null;){
                if(!row.startsWith("TRACE "))continue;
                var info=row.split(" ",5);
                int samples=Integer.parseInt(info[1]), overlap=Integer.parseInt(info[3]);
                boolean end=Boolean.parseBoolean(info[2]);
                if(begin&&overlap>0){pub.resume(overlap);origin-=overlap;}
                clock[0]=(origin+samples)/16;
                long tick=System.nanoTime();
                pub.update(info[4],samples,end);
                elapsed.add(System.nanoTime()-tick);
                begin=end;
                if(end)origin+=samples;
            }
        }
        int count=elapsed.size();
        if(!begin||count==0)throw new IOException("Incomplete trace "+input);
        elapsed.sort(null);
        System.err.printf("%s %d updates %d us total p50=%d us p95=%d us%n",
            input,count,elapsed.stream().mapToLong(Long::longValue).sum()/1000,
            elapsed.get(count/2)/1000,elapsed.get(count*95/100)/1000);
        System.out.println(input.getFileName()+"\t"+Study.clean(words.toString())+"\t"+emitted+"\t"+Study.clean(view.transcript()));
    }
}
