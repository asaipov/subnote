import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.io.*;

// Replays raw token traces using the exact same Java word publisher as the UI.
final class Corpus {
    public static void main(String[] args)throws Exception{
        Path root=Path.of(args[0]);
        for(Object key:Json.object(Files.readString(root.resolve("reference.json"))).keySet()){
            Path path=root.resolve(key+".json.gz");
            if(!Files.exists(path))continue;
            StringBuilder live=new StringBuilder();
            var view=new Captions(Captions.Mode.BALANCED,s->s.length()<=80,p->{});
            long[] clock={0};int[] timings={0,0};
            var publisher=new Nemotron.Publisher(false,false,e->{
                if(!e.revision()&&!e.words().isEmpty()){
                    live.append(e.words()).append(" ");
                    timings[0]+=e.spans().size();
                    timings[1]+=Speech.wordCount(e.words());
                }
                view.accept(e,clock[0]);
            });
            try(var in=new GZIPInputStream(Files.newInputStream(path))){
                var list=(List<?>)Json.object("{\"events\":"+new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)+"}").get("events");
                for(Object item:list){
                    List<?> row=(List<?>)item;
                    clock[0]=((Number)row.get(0)).longValue();
                    publisher.update((String)row.get(3),((Number)row.get(1)).intValue(),(Boolean)row.get(2));
                }
            }
            System.out.println(key+"\t"+Study.clean(live.toString())+"\t"+Study.clean(view.transcript())+"\t"+timings[0]+"\t"+timings[1]);
        }
    }
}
