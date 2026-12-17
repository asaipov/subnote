import java.util.*;

final class ContextQualityTest {
    private static String words(String text,double... times){
        String[] parts=text.split(" ");
        return Json.encode(Map.of("tokens",Arrays.stream(parts).map(k->" "+k).toList(),"text",text,
            "timestamps",Arrays.stream(times).boxed().toList(),"num_trailing_blanks",8));
    }
    static void run(){
        var output=new ArrayList<Captions.Event>();
        var p=new Nemotron.Publisher(false,false,output::add);
        p.update(words("please go",3.1,3.8),64000,true);
        p.resume(32000);
        p.update(words("some noise please go",.1,.3,1.1,1.8),32240,false);
        Tests.check(output.size()==1);
        p.update(words("some noise please go go now",.1,.3,1.1,1.8,2.,2.25),40000,false);
        Tests.check(output.size()==2&&output.get(1).words().equals("go now"));
        Tests.check(output.get(1).sample()==64000);
        p.update(words("some noise please go go now",.1,.3,1.1,1.8,2.,2.25),40320,true);
        Tests.check(output.size()==2);
        p.update(words("yes",.1),8000,true);
        Tests.check(output.get(2).sample()==73920&&output.get(2).words().equals("yes"));
        // An unavailable timestamp after a reset must not silence the whole window.
        var more=new ArrayList<Captions.Event>();
        var missing=new Nemotron.Publisher(false,false,more::add);
        missing.update(words("please go",3.1,3.8),64000,true);
        missing.resume(32000);
        missing.update(Json.encode(Map.of("text","please go go now","num_trailing_blanks",8)),34400,false);
        Tests.check(more.size()==1);
        missing.update(Json.encode(Map.of("text","please go go now","num_trailing_blanks",8)),40000,true);
        Tests.check(more.size()==2&&more.get(1).words().equals("go now"));
        var ctx=new Nemotron.Config(true,"",false,true,false,true);
        Tests.check(ctx.fp16()&&ctx.standard(true).equals(ctx));
        Tests.check(!ctx.standard(false).fp16()&&ctx.standard(false).context());
        Tests.check(!Nemotron.finishWindow(ctx,16000*75,0,true,120));
        Tests.check(!Nemotron.finishWindow(ctx,16000*299,0,true,600));
        Tests.check(Nemotron.finishWindow(ctx,16000*300,0,true,600));
        Tests.check(!Nemotron.finishWindow(ctx,16000*300,0,false,600));
        Tests.check(Nemotron.finishWindow(ctx,16000*315,0,false,600));
        Tests.check(Nemotron.finishWindow(ctx,16000*28,0,false,1200));
        Tests.check(Nemotron.finishWindow(ctx,16000*35,32000,true,60));
        Tests.check(!Nemotron.finishWindow(new Nemotron.Config(true,"",false,true,true),16000*60,0,true,100));
        var input=java.nio.FloatBuffer.wrap(new float[]{.007f,-.015f,Float.NaN});
        new Nemotron.Level().adjust(input,false);
        Tests.check(input.get(0)==.007f&&input.get(1)==-.015f&&input.get(2)==0);
        Tests.check(!Nemotron.Publisher.localPatch("we go","there we we go",64000,List.of()));
        Tests.check(!Nemotron.Publisher.localPatch("we go","there we",64000,List.of(new WordTimes.Span("there",60000,61280))));
        Tests.check(Nemotron.Publisher.localPatch("the fac","the facility",64000,List.of(new WordTimes.Span("the",64000,65280))));
        Tests.check(!Nemotron.Publisher.localPatch("we do","we don't",64000,List.of()));
        var tail=new Nemotron.Tail(25);
        for(int i=0;i<80;i++)tail.add(new byte[5120]);
        Tests.check(tail.audio().length==32000*4);
        Tests.check(SpeechLanguage.frequency("the")>10000);
        double agree=SpeechLanguage.gain("read","a","cook","book","");
        Tests.check(agree>.6);
        Tests.check(SpeechLanguage.gain("read","a","book","cook","")==-agree);
        Tests.check(SpeechLanguage.gain("read","a","book","inventedunknown","")==0);
        var choice=new LiveCheck();choice.rank=true;
        var main=List.of(new WordTimes.Span("read",0,1280),new WordTimes.Span("a",1280,2560),
            new WordTimes.Span("cook",2560,3840));
        var alt=new LiveCheck.Alternate(List.of(new WordTimes.Span("read",1280,2560),
            new WordTimes.Span("a",2560,3840),new WordTimes.Span("book",3840,5120)),new double[]{-.02,-.04,-.2},7);
        Tests.check("book".equals(choice.pick(alt,main,2,-.91))&&choice.comparisons==1&&choice.changes==1);
        Tests.check(choice.pick(alt,main,2,-.02)==null);
        var topic=new SpeechLanguage.Topic();
        topic.add("Docker",-.1);topic.add("Docker",-.2);
        Tests.check(topic.hints("").isEmpty());
        for(int i=0;i<6;i++)topic.add("a",-.1);
        topic.add("Docker",-.9);Tests.check(topic.hints("").isEmpty());
        topic.add("Docker",-.12);
        Tests.check(topic.hints("").equals(List.of("docker")));
        Tests.check(topic.hints("Docker, New York").isEmpty());
        for(int i=0;i<130;i++)topic.add("the",-.1);
        Tests.check(topic.hints("").isEmpty());
        for(int i=0;i<25;i++){
            topic.add("forecast",-.1);topic.add("anything",-.1);
            topic.add("library",-.1);topic.add("should",-.1);topic.add("research",-.1);
        }
        Tests.check(!topic.hints("").contains("anything")&&!topic.hints("").contains("should"));
        Tests.check(topic.hints("").size()<=6);
        Tests.check(new Nemotron.Config(false,"",false,true,true).search());
        Tests.check(!new Nemotron.Config(false,"",false,true,false).search());
    }
}
