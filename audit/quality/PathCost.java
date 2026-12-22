import java.nio.file.*;
import java.util.*;
import java.io.*;

// Paired, offline end-to-end throughput, including Java hypothesis handling.
// Keep model loads, warm-up, reference scoring and console I/O out of timings.
final class PathCost {
    static String decode(Nemotron decoder,byte[] pcm)throws Exception{
        var output=new StringBuilder();
        decoder.run(new ByteArrayInputStream(pcm),()->false,new Speech.Signal(),
            new Nemotron.Publisher(false,false,e->{
                if(!e.revision())output.append(e.words()).append(' ');
            }),false);
        return output.toString().strip();
    }
    public static void main(String[] args)throws Exception{
        var root=Path.of(args[0]);
        var clips=new LinkedHashMap<String,byte[]>();
        for(String line:Files.readAllLines(root.resolve("en.ref"))){
            var name=line.split("\t")[0];
            clips.put(name,Files.readAllBytes(root.resolve(name)));
        }
        var original=new HashMap<String,String>();
        System.out.println("round\tpaths\tseconds_audio\tseconds_elapsed\tdifferent");
        int round=0;
        for(boolean enabled:new boolean[]{false,true,true,false}){
            System.setProperty("audit.paths",String.valueOf(enabled));
            try(var n=new Nemotron(new Nemotron.Config(true,"",false,true,false,false,VideoLanguage.EN),
                    AudioProfile.DEFAULT,new AudioStats())){
                decode(n,clips.values().iterator().next());
                long elapsed=0,bytes=0;int different=0;
                for(var entry:clips.entrySet()){
                    long start=System.nanoTime();
                    String text=decode(n,entry.getValue());
                    elapsed+=System.nanoTime()-start;
                    bytes+=entry.getValue().length;
                    original.putIfAbsent(entry.getKey(),text);
                    if(!text.equals(original.get(entry.getKey())))different++;
                }
                System.out.printf(Locale.ROOT,"%d\t%s\t%.3f\t%.3f\t%d%n",++round,enabled,bytes/64000.,elapsed/1e9,different);
            }
        }
    }
}
