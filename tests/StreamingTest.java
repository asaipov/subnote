import java.util.*;

final class StreamingTest {
    static String json(String text,int blanks,String... tokens){
        var time=new ArrayList<Double>();
        for(int i=0;i<tokens.length;i++)time.add(.08*i);
        return Json.encode(Map.of("text",text,"tokens",List.of(tokens),"timestamps",time,"num_trailing_blanks",blanks));
    }
    static void run()throws Exception{
        var output=new ArrayList<Captions.Event>();
        var publisher=new Nemotron.Publisher(false,false,output::add);
        publisher.update(json("The consequ",0," The"," con","sequ"),8000,false);
        Tests.check(output.size()==1&&output.get(0).words().equals("The"));
        publisher.update(json("The consequence",2," The"," con","sequence"),16000,false);
        Tests.check(output.size()==1);
        publisher.update(json("The consequence is",0," The"," con","sequence"," is"),19000,false);
        Tests.check(output.size()==2&&output.get(1).words().equals("consequence"));
        Tests.check(output.get(1).spans().size()==1&&output.get(1).spans().get(0).start()==1280);
        publisher.update(json("The consequence is",14," The"," con","sequence"," is"),23000,true);
        Tests.check(output.get(2).end()&&output.get(2).words().equals("is"));
        publisher.update(json("No no",20," No"," no"),12800,true);
        Tests.check(output.get(3).segment()==1&&output.get(3).sample()==23000&&output.get(3).words().equals("No no"));
        var hints=new Nemotron.Config(false," Docker, New   York; Docker");
        Tests.check(hints.search()&&new String(hints.hints(),java.nio.charset.StandardCharsets.UTF_8).equals("Docker\nNew York"));
        Tests.check(!new Nemotron.Config(false," ").search());
        for(String invalid:List.of("кириллица","abc:4","a".repeat(49),String.join(",",java.util.stream.IntStream.range(0,41).mapToObj(i->"a"+i).toList()))){
            try{new Nemotron.Config(false,invalid);throw new AssertionError(invalid);}
            catch(IllegalArgumentException expected){}
        }
        Tests.check(!Nemotron.boundary(16000*8,11519,true));
        Tests.check(Nemotron.boundary(16000*8,11520,true));
        Tests.check(!Nemotron.boundary(16000*16,0,true));
        Tests.check(Nemotron.boundary(16000*16,19200,true));
        Tests.check(Nemotron.boundary(16000*75,0,false));
        var ring=new Nemotron.Tail();
        for(byte b=0;b<5;b++)ring.add(new byte[]{b});
        Tests.check(Arrays.equals(ring.audio(),new byte[]{2,3,4}));
        output.clear();
        publisher=new Nemotron.Publisher(false,false,output::add);
        publisher.update(json("please go",9," please"," go"),16000,true);
        publisher.resume(1280);
        publisher.update(json("go go now",8," go"," go"," now"),6400,true);
        Tests.check(output.size()==2&&output.get(1).words().equals("go now")&&output.get(1).sample()==16000);
        output.clear();
        publisher=new Nemotron.Publisher(false,false,output::add);
        publisher.update(json("younger sis",8," younger"," sis"),15000,false);
        publisher.update(json("younger sisters",9," younger"," sisters"),18000,false);
        Tests.check(output.size()==2&&output.get(1).revision()&&output.get(1).words().equals("younger sisters"));
        publisher.update(json("older sisters",10," older"," sisters"),19000,true);
        Tests.check(output.size()==2);
        output.clear();
        publisher=new Nemotron.Publisher(false,false,output::add);
        publisher.update(json("and",3," and"),8000,false);
        Tests.check(output.size()==1&&output.get(0).words().equals("and"));
        publisher.update(json("and can",3," and"," can"),10000,false);
        Tests.check(output.size()==1);
        publisher.update(json("and cannot",7," and"," cannot"),15000,true);
        Tests.check(output.size()==2&&output.get(1).words().equals("cannot"));
        var result=Decoder.Answer.parse("91:4:16,86:17:25\t I know");
        Tests.check(result.confidence()[0]==91&&result.ticks()[3]==25);
        var spans=WordTimes.whisper(result.text(),result.ticks(),8000,4500);
        Tests.check(spans.size()==2&&spans.get(0).start()==8640&&spans.get(1).end()==12000);
        Tests.check(WordTimes.whisper("bad",new int[]{-1,-1},0,50).isEmpty());
        Tests.check(WordTimes.whisper("a b",new int[]{2,3},0,10000).isEmpty());
        Tests.check(WordTimes.whisper("a b",new int[]{12,21,4,5},0,10000).isEmpty());
        var display=new Captions(Captions.Mode.BALANCED,x->true,p->{});
        display.accept(new Captions.Event(1,"I know","",true,false,8640,spans),0);
        Tests.check(display.times(1).size()==2);
        display.accept(new Captions.Event(1,"I knew","",true,true),2000);
        Tests.check(display.times(1).isEmpty());
        var pacing=new Pacing();
        pacing.observe(800);
        Tests.check(!pacing.spare());
        Tests.check(!pacing.skip(new Speech.Window(new float[4000],false,false,10)));
        Tests.check(pacing.skip(new Speech.Window(new float[5600],false,false,10)));
        Tests.check(!pacing.skip(new Speech.Window(new float[5600],true,false,10)));
        for(int i=0;i<15;i++)pacing.observe(45);
        Tests.check(pacing.spare());
        Tests.check(!pacing.skip(new Speech.Window(new float[5600],false,false,5600)));
        Tests.check(Speech.normalization(2)==.5f&&Speech.normalization(.001f)==40f);
        Tests.check(Speech.trimOverlap("go",Decoder.Answer.parse("91:11:23,93:25:40\tgo home"),1600).equals("go home"));
        Tests.check(Speech.trimOverlap("go",Decoder.Answer.parse("91:0:8,93:11:30\tgo home"),1600).equals("home"));
        var quiet=java.nio.FloatBuffer.wrap(new float[]{Float.NaN,.01f,-.01f});
        var level=new Nemotron.Level();level.adjust(quiet);
        Tests.check(quiet.get(0)==0&&Math.abs(quiet.get(1)-.30)<.001&&Math.abs(quiet.get(2)+.30)<.001);
        var loud=java.nio.FloatBuffer.wrap(new float[]{.81f,-.82f});level.adjust(loud);
        Tests.check(loud.get(0)==.81f&&loud.get(1)==-.82f);
        Tests.check(Captions.Engine.restore("NEMOTRON")== (Nemotron.available()?Captions.Engine.NEMOTRON:Captions.Engine.SMALL));
    }
}
