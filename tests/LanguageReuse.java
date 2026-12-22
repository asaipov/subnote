import java.nio.file.*;
import java.util.*;

// Compare a fresh decoder with the same model after language changes.
// Supply any nonempty 16 kHz, mono float32 speech clips for the respective languages.
public final class LanguageReuse {
    static Nemotron.Config config(VideoLanguage lang){
        return new Nemotron.Config(true,"",false,true,false,false,lang);
    }
    static String decode(Nemotron decoder,Path path)throws Exception{
        var flow=new Captions(Captions.Mode.BALANCED,s->true,p->{});
        try(var in=Files.newInputStream(path)){
            decoder.run(in,()->false,new Speech.Signal(),new Nemotron.Publisher(false,false,e->flow.accept(e,0)),false);
        }
        if(flow.transcript().isBlank())throw new AssertionError("Empty speech "+path);
        return flow.transcript();
    }
    public static void main(String[] args)throws Exception{
        var files=Map.of(VideoLanguage.DE,Path.of(args[0]),VideoLanguage.KO,Path.of(args[1]));
        var cold=new EnumMap<VideoLanguage,String>(VideoLanguage.class);
        for(var lang:List.of(VideoLanguage.KO,VideoLanguage.DE)){
            long time=System.nanoTime();
            try(var n=new Nemotron(config(lang))){
                System.out.printf(Locale.ROOT,"load\t%s\t%.2f%n",lang,(System.nanoTime()-time)/1e6);
                cold.put(lang,decode(n,files.get(lang)));
            }
        }
        try(var n=new Nemotron(config(VideoLanguage.DE))){
            if(n.reuse(config(VideoLanguage.EN),AudioProfile.DEFAULT))throw new AssertionError("Different model");
            for(int i=0;i<5;i++){
                var lang=i%2==0?VideoLanguage.DE:VideoLanguage.KO;
                if(i>0){
                    long time=System.nanoTime();
                    if(!n.reuse(config(lang),AudioProfile.DEFAULT))throw new AssertionError("Reloaded "+lang);
                    System.out.printf(Locale.ROOT,"reuse\t%s\t%.2f%n",lang,(System.nanoTime()-time)/1e6);
                }
                if(!decode(n,files.get(lang)).equals(cold.get(lang)))throw new AssertionError("Changed output for "+lang);
            }
        }
    }
}
