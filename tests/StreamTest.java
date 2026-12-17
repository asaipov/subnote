import java.util.*;

final class StreamTest {
    private static void suffix(boolean frequent,String partial,String ending,String expected){
        var s=new Speech.Agreement(true,frequent);
        String shown="";
        for(int i=0;i<6;i++)shown=Captions.join(shown,s.accept(partial,false));
        Tests.check(shown.equals(partial));
        Tests.check(s.accept(ending,true).equals(expected));
    }
    static void run(){
        for(boolean frequent:new boolean[]{false,true}){
            suffix(frequent,"I am","I'm fine.","fine.");
            suffix(frequent,"I should","I shouldn't say this.","say this.");
            suffix(frequent,"that train","the plane leaves tomorrow.","leaves tomorrow.");
            suffix(frequent,"Just to parts with family and","Just two parts, family and friends.","friends.");
            suffix(frequent,"I love you too.","I love you too. I love you too.","I love you too.");
            var s=new Speech.Agreement(true,frequent);
            Tests.check(s.accept("I love you too. I love you too.",true).equals("I love you too. I love you too."));
            s.accept("hello",false,0,new int[]{97});
            Tests.check(s.accept("hello",false,0,new int[]{94}).equals("hello"));
        }
        String line="she was walking down the road to school";
        String loop=line+" "+line;
        Tests.check(Speech.possibleLoop(loop,48000));
        Tests.check(Speech.confirmsSingle(loop,line));
        Tests.check(!Speech.confirmsSingle(loop,line.replace("she","he")));
        Tests.check(!Speech.possibleLoop(loop,112000));
        Tests.check(!Speech.possibleLoop("I love you too. I love you too.",24000));
        Tests.check(!Revision.safe("I can do this.","I can't do this."));
        Tests.check(!Revision.safe("I could not see anything","I could see anything"));
        Tests.check(!Revision.safe("I met Andrew yesterday","I met Robert yesterday"));
        Tests.check(!Revision.safe("we have 17 minutes","we have 70 minutes"));
        Tests.check(!Revision.safe("I took three steps","I took two steps"));
        Tests.check(!Revision.safe("the rest of the sentence is missing","on"));
        Tests.check(!Captions.stop("Hello Mr.")&&!Captions.stop("Dr.")&&Captions.stop("word."));
        Tests.check(Speech.trimOverlap("whose place was","was on that same").equals("on that same"));
        Tests.check(Speech.trimOverlap("place was","on that same").equals("on that same"));
        var c=new Speech.Chunks(true);
        var x=new float[160];
        Speech.Window w=null;
        for(int i=1;i<=730;i++){Arrays.fill(x,i);w=c.add(x);}
        Tests.check(w.end()&&w.valid()==116800&&w.samples().length==120000);
        Tests.check(w.original().length==116800&&w.original()[116799]==730);
        for(int i=731;i<=1460;i++){Arrays.fill(x,i);w=c.add(x);}
        Tests.check(w.end()&&w.offset()==116800&&w.prefix().length==1600);
        Tests.check(w.overlap()[0]==721&&w.overlap()[1599]==730&&w.overlap()[1600]==731);
        Tests.check(w.samples()[116800]==0&&w.original()[116799]==1460);
        var shortAnswer=new Speech.Chunks(true);
        for(int i=0;i<15;i++)shortAnswer.add(x,1000,220);
        w=shortAnswer.finish();
        Tests.check(w.end()&&w.valid()==2400&&w.samples().length==5600);
        Tests.check(shortAnswer.finish()==null);
        var noise=new Speech.Chunks(true);
        boolean silent=true;
        for(int i=0;i<1500;i++)silent&=noise.add(x,1000,1)==null;
        Tests.check(silent&&noise.finish()==null);
        for(int i=0;i<50;i++)noise.add(x,1000,205);
        for(int i=0;i<40;i++)w=noise.add(x,1000,10);
        Tests.check(w!=null&&w.end()&&w.valid()<=22400);
        var flow=new Captions(Captions.Mode.BALANCED,t->true,p->{});
        flow.accept(Captions.Event.text(1,"I can do this.","",true),0);
        flow.accept(new Captions.Event(1,"I can't do this.","",true,true),700);
        flow.accept(new Captions.Event(1,"","",true,true),900);
        Tests.check(flow.transcript().equals("I can do this."));
    }
}
