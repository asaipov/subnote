import java.nio.*;
import java.util.*;
import java.nio.file.*;

final class AudioPipelineTest {
    static Map<String,Object> path(String phrase){
        String[] parts=phrase.split(" ");
        return Map.of("text",phrase,"tokens",Arrays.stream(parts).map(t->" "+t).toList(),
                "ys_probs",Collections.nCopies(parts.length,-.1));
    }
    static void run(){
        AudioStats stats=new AudioStats();
        stats.receive("SUBNOTE_DROP 1600");stats.receive("SUBNOTE_GAP 2");
        stats.receive("SUBNOTE_DROP -15");stats.receive("SUBNOTE_DROP NaN");
        Tests.check(stats.lostMillis()==100&&stats.audio().contains("разрывы 2"));
        var gate=new AdaptiveSpeech();
        float value=0;
        for(int i=0;i<15;i++){
            float[] data=new float[1280];Arrays.fill(data,.003f);
            gate.process(FloatBuffer.wrap(data),225,true);
            value=data[1279];
        }
        Tests.check(value>.015f&&value<=.0361f);
        var silent=FloatBuffer.allocate(1280);
        for(int i=0;i<25;i++)gate.process(silent,0,true);
        Tests.check(gate.quiet()&&silent.get(20)==0);
        var odd=FloatBuffer.wrap(new float[]{2f,Float.NaN,-2});
        gate.process(odd,255,true);
        Tests.check(odd.get(0)==1&&odd.get(1)==0&&odd.get(2)==-1);
        var base=new HashMap<>(path("read a cook today"));
        var alt=path("read a book today");var counter=new LiveCheck();
        base.put("nbest",List.of(Map.of("gap",.01,"path",alt)));
        Tests.check(BeamRank.choose(base,2,counter)==alt);
        Tests.check(BeamRank.choose(base,3,counter)==base);
        base.put("nbest",List.of(Map.of("gap",1.3,"path",alt)));
        Tests.check(BeamRank.choose(base,0,counter)==base);
        base.put("nbest",List.of(Map.of("gap",0,"path",path("read a not today"))));
        Tests.check(BeamRank.choose(base,0,counter)==base);
        var shown=new ArrayList<String>();
        var pages=new Captions(Captions.Mode.BALANCED,x->x.length()<=8,page->shown.add(page.body()));
        String burst="eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty";
        pages.accept(Captions.Event.text(1,burst,"",true),1000);
        for(int i=1000;i<9500;i+=30)pages.tick(i);
        Tests.check(String.join(" ",shown).equals(burst)&&pages.stats.skippedWords==0);
        var extreme=new Captions(Captions.Mode.BALANCED,x->x.length()<=2,page->{});
        extreme.accept(Captions.Event.text(1,"do ".repeat(80).strip(),"",true),1000);
        Tests.check(extreme.stats.skippedWords==16&&Speech.wordCount(extreme.transcript())==80);
        var sources=AudioProfile.pulseSources("[{\"index\":42,\"properties\":{\"application.name\":\"Player\",\"application.process.id\":\"123\"}}]");
        Tests.check(sources.size()==1&&sources.get(0).id().equals("42-123"));
    }
    public static void main(String[] args)throws Exception{
        var stats=new AudioStats();
        var out=new StringBuilder();
        try(var stream=new Nemotron(new Nemotron.Config(true,"",true,true,false,false),new AudioProfile("",true,true,true),stats);
            var pcm=Files.newInputStream(Path.of(args[0]))){
            var pub=new Nemotron.Publisher(false,false,e->{if(!e.revision())out.append(e.words()).append(" ");});
            stream.run(pcm,()->false,new Speech.Signal(),pub,false);
        }
        if(stats.gateFailed||out.toString().isBlank())throw new AssertionError("Voice path failed");
        System.out.println(stats.display());System.out.println(Study.clean(out.toString()));
    }
}
