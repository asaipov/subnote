import java.io.*;
import java.util.*;
import java.nio.*;
import static java.nio.ByteOrder.LITTLE_ENDIAN;

final class LiveSessionTest {
    static void run() throws Exception {
        for(String pair:List.of("is isn't","can can't","do don't","was wasn't","will won't","are aren't","has hasn't")){
            String[] t=pair.split(" ");
            var out=new ArrayList<String>();
            var pub=new Nemotron.Publisher(false,false,e->{if(!e.revision()&&!e.words().isEmpty())out.add(e.words());});
            for(int blanks:List.of(3,6,7)){
                pub.update(StreamingTest.json("it "+t[0],blanks," it"," "+t[0]),blanks*1600,false);
                Tests.check(!String.join(" ",out).endsWith(" "+t[0]));
            }
            pub.update(StreamingTest.json("it "+t[1]+" safe",9," it"," "+t[1]," safe"),24000,true);
            Tests.check(String.join(" ",out).equals("it "+t[1]+" safe"));
        }
        for(String stem:List.of("isn't","can’t","don't","doesn-","doesn'","transcrip")){
            Tests.check(LiveCheck.openTail(stem,7)&&!LiveCheck.openTail(stem,8));
        }
        var spoken=new ArrayList<String>();
        var speaker=new Nemotron.Publisher(false,false,e->{if(!e.revision()&&!e.words().isEmpty())spoken.add(e.words());});
        speaker.update(StreamingTest.json("I can't",6," I"," can't"),16000,false);
        speaker.update(StreamingTest.json("I can n",7," I"," can"," n"),17280,false);
        Tests.check(String.join(" ",spoken).equals("I"));
        speaker.update(StreamingTest.json("I can swim",1," I"," can"," swim"),18560,false);
        Tests.check(String.join(" ",spoken).equals("I can"));
        speaker.update(StreamingTest.json("I can swim",1," I"," can"," swim"),19840,true);
        Tests.check(String.join(" ",spoken).equals("I can swim"));
        var cue=Map.of("text","one [background noise] two","tokens",List.of(" one"," [background"," noise]"," two"),
                "timestamps",List.of(.1,.2,.3,.4),"ys_probs",List.of(-.1,-.2,-.3,-.4));
        var parsed=WordTimes.cleaned("one two",cue,0,16000,true);
        Tests.check(parsed.spans().size()==2&&parsed.spans().get(1).start()==6400);
        Tests.check(Arrays.equals(parsed.scores(),new double[]{-.1,-.4}));
        var stats=new AudioStats();
        byte[] raw=ByteBuffer.allocate(32).order(LITTLE_ENDIAN).putInt(AudioFeed.MAGIC).putInt(2)
                .putFloat(.5f).putFloat(.2f).putInt(-1600).putInt(2).putFloat(.3f).putFloat(.4f).array();
        var feed=new AudioFeed(stats);
        feed.pump(new ByteArrayInputStream(raw),true,new Speech.Signal());
        Tests.check(Arrays.equals(feed.readNBytes(5120),Arrays.copyOfRange(raw,8,16)));
        Tests.check(feed.takeCut().missing()==1600&&stats.lostMillis()==100);
        Tests.check(Arrays.equals(feed.readNBytes(5120),Arrays.copyOfRange(raw,24,32)));
        Tests.check(feed.takeCut()==null);
        feed=new AudioFeed(stats);
        feed.offer(new byte[480]);feed.offer(new byte[320]);
        var profile=new Speech.Settings(Nemotron.Config.DEFAULT,AudioProfile.DEFAULT,Captions.Mode.BALANCED);
        Tests.check(feed.change(profile));
        feed.offer(new byte[160]);
        Tests.check(feed.readNBytes(1280).length==800&&feed.takeCut().settings()==profile);
        feed.seek();feed.offer(new byte[80]);feed.gap(0);
        Tests.check(feed.readNBytes(128).length==0&&feed.takeCut().epoch()==1);
        Tests.check(feed.readNBytes(128).length==80&&feed.takeCut().missing()==0);
        feed.close();
        feed=new AudioFeed(stats);
        feed.offer(new byte[AudioFeed.LIMIT]);feed.offer(new byte[640]);feed.pump(InputStream.nullInputStream(),false,new Speech.Signal());
        Tests.check(stats.overloaded&&stats.lostMillis()==110);
        Tests.check(feed.readNBytes(AudioFeed.LIMIT+4).length==AudioFeed.LIMIT&&feed.takeCut().missing()==160);
        var jump=new AudioFeed(new AudioStats());
        jump.offer(new byte[320]);jump.gap(1600);jump.change(profile);jump.seek();jump.seek();
        Tests.check(jump.readNBytes(10).length==0&&jump.position==1680&&jump.takeCut().settings()==profile);
        jump.close();
        var shown=new ArrayList<String>();
        boolean[] hold={true};
        Captions c=new Captions(Captions.Mode.BALANCED,s->s.length()<=7,p->shown.add(p.body()));
        c.trackPaint(()->hold[0]);
        c.accept(Captions.Event.text(1,"a cook","",true),200);
        c.accept(new Captions.Event(1,"a book","",true,true),240);
        c.accept(Captions.Event.text(2,"again","",true),530);
        c.tick(5000);
        Tests.check(shown.isEmpty()&&c.stats.painted==0&&c.stats.confirmed==3);
        hold[0]=false;c.tick(5100);
        Tests.check(shown.equals(List.of("a book")));
        c.painted("a book",5120,(a,b)->b<2);
        Tests.check(c.stats.painted==1);
        c.tick(5800);Tests.check(shown.size()==1);
        c.painted("a book",5810,(a,b)->true);
        c.painted("a book",5820,(a,b)->true);
        c.tick(6400);c.painted("again",6410,(a,b)->true);
        Tests.check(c.stats.painted==3&&c.stats.heldWords==3&&c.stats.skippedWords==0);
        c.mode(Captions.Mode.INSTANT,6500);c.accept(Captions.Event.text(3,"before","",true),6700);
        c.seek();c.tick(9000);
        Tests.check(c.transcript().equals("a book\nagain\nbefore")&&c.stats.seekDiscarded==1);
        Tests.check(shown.get(shown.size()-1).isEmpty());
        var strong=new AdaptiveSpeech();var gentle=new AdaptiveSpeech();
        for(int i=0;i<20;i++){
            float[] a=new float[1280];Arrays.fill(a,.014f);
            float[] b=a.clone();strong.process(FloatBuffer.wrap(a),240,true,false);
            gentle.process(FloatBuffer.wrap(b),240,true,true);
            Tests.check(b[100]==.014f&&a[100]>b[100]);
        }
        var soft=new AdaptiveSpeech();
        for(int i=1;i<=8;i++){
            float[] quiet=new float[1280];Arrays.fill(quiet,.002f);
            soft.process(FloatBuffer.wrap(quiet),200,true,true);
            Tests.check(i<4?quiet[1279]==.002f:quiet[1279]>.002f&&quiet[1279]<=.0061f);
        }
        var repeated=new ArrayList<String>();
        var lines=new Captions(Captions.Mode.BALANCED,s->s.length()<=3,p->repeated.add(p.body()));
        lines.trackPaint(()->false);
        for(int i=1;i<=2;i++){
            lines.accept(Captions.Event.text(i,"yes","",true),1000*i);
            lines.painted("yes",1000*i+50,(a,b)->true);
        }
        Tests.check(repeated.equals(List.of("yes","yes"))&&lines.stats.painted==2);
        var timing=new AudioStats();
        timing.received(1600,200);timing.received(1600,300);
        Tests.check(timing.estimate(800)==150&&timing.estimate(3200)==300&&timing.estimate(0)==-1);
        timing.paint(460,300,500,false);timing.paint(480,300,5500,true);
        Tests.check(timing.timing().contains("200/200")&&timing.timing().contains("40/40"));
    }
}
