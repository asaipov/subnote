import java.nio.*;
import java.util.*;
import java.io.*;
import javax.sound.sampled.AudioSystem;

public class Tests {
    static int checks;
    static void check(boolean condition){if(!condition)throw new AssertionError("Check "+(checks+1));checks++;}
    public static void main(String[] args)throws Exception{
        var cues=Study.parse("\ufeffWEBVTT\r\n\r\n00:03.250 --> 00:04.500 align:start\n<b>Hi</b> there\n\n1\n00:00:00,500 --> 00:00:02,000\nMy\nfriend");
        check(cues.size()==2 && cues.get(0).text().equals("My friend"));
        check(cues.get(1).start()==3.25 && cues.get(1).text().equals("Hi there"));
        check(Study.select("You didn’t know.",6,6).word().equals("didn't"));
        check(Study.select("They came\nback today.",11,6).word().equals("came back"));
        check(Study.select("a   b",1,3)==null);
        check(Study.select("a",1,1)==null);
        var hold=new Study.Pause();
        check(!hold.hold(false) && !hold.saved(true));
        check(hold.hold(true) && !hold.hold(true));
        check(!hold.saved(false) && hold.owned);
        check(hold.saved(true) && !hold.saved(true));
        hold.hold(true);hold.reset();check(!hold.saved(true));
        var json=Map.of("data",List.of("Я\n\"ты\"",true,1256789012345L),"test",3.17);
        check(Json.object(Json.encode(json)).equals(json));
        var card=new Study.Card("run","бежать","a < b","а","Test");
        var calls=new ArrayList<String>();
        Study.save(card,(op,params)->{
            calls.add(op);
            if(op.equals("modelNames"))return List.of();
            if(op.equals("addNote"))check(Json.encode(params).contains("a &lt; b"));
            return 9876543210L;
        });
        check(calls.equals(List.of("modelNames","createModel","createDeck","addNote")));
        for(boolean duplicate:List.of(true,false)){
            hold.hold(true);
            try{
                Study.save(card,(op,params)->{
                    if(op.equals("modelNames"))return List.of("Subnote EN-RU");
                    if(op.equals("findNotes"))return List.of();
                    if(duplicate&&op.equals("addNote"))throw new IOException("duplicate");
                    return null;
                });throw new AssertionError();
            }catch(IOException expected){check(hold.owned && !hold.saved(false));}
        }
        var stable=new Speech.Agreement();
        check(stable.accept("I can",false).equals(""));
        check(stable.accept("I can't wait",false).equals("I"));
        check(stable.accept("I can't wait for",false).equals("can't wait"));
        check(stable.accept("I can't wait for it.",true).equals("for it."));
        check(stable.accept("New sentence",true).equals("New sentence"));
        var chunks=new Speech.Chunks();
        var block=new float[480];check(chunks.add(block)==null);
        Arrays.fill(block,0.2f);
        for(int i=0;i<20000;i++)chunks.add(block);
        portable();
        LanguageTest.run();UniversalTest.run();GeneralizationTest.run();AlignmentTest.run();RecoveryTest.run();Interaction.run();DeckTest.run();QuickTest.run(); AccuracyTest.run();AppearanceTest.run();OverlayTest.run();QualityTest.run();
        AudioPipelineTest.run();LiveSessionTest.run();CaptionTests.run();StreamTest.run();StreamingTest.run();LiveQualityTest.run();ContextQualityTest.run();StreamingSpeedTest.run();
        System.out.println("OK: "+checks+" checks + 600 seconds of chunking");
        if(args.length>0&&!Nemotron.available())voice(args[0]);
    }
    static void portable()throws Exception{
        var calls=new ArrayList<String>();
        try(var player=new Player(()->calls.add("media"),e->{throw new AssertionError(e);})){
            check(calls.isEmpty());
            player.run();player.run();
            check(calls.equals(List.of("media","media")));
        }
        calls.clear();
        try(var player=new Player(()->{throw new IOException("denied");},calls::add)){
            player.run();check(calls.equals(List.of("denied")));
        }
        calls.clear();
        var tx=new Translations(q->{calls.add("local");return "слово";},q->{calls.add("remote");return "онлайн";});
        check(tx.get("word",false).equals("слово"));
        check(tx.get("word",false).equals("слово") && calls.equals(List.of("local")));
        check(tx.get("word",true).equals("онлайн") && calls.equals(List.of("local","remote")));
        check(Translations.decode(Json.encode(Map.of("responseData",Map.of("translatedText","ты &amp; я"),"responseStatus",200))).equals("ты & я"));
        try{Translations.decode("{\"responseStatus\":429}");throw new AssertionError();}
        catch(IOException expected){check(true);}
        String longText="some long phrase 👋 ".repeat(120).strip();
        var parts=Translations.chunks(longText,490);
        check(String.join(" ",parts).equals(longText) && parts.stream().allMatch(s->s.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=490));
        var stable=new Speech.Agreement();
        check(stable.accept("I can",false).isEmpty() && stable.draft.equals("I can"));
        check(stable.accept("I can't wait",false).equals("I") && stable.draft.equals("can't wait"));
        check(stable.accept("I can't wait",true).equals("can't wait") && stable.draft.isEmpty());
        stable.accept("we went there",false);
        check(stable.accept("we went there",false).equals("we went there"));
        for(int i=0;i<4;i++)check(!stable.accept("we went their way",false).contains("we went"));
    }
    static void voice(String file)throws Exception{
        var worker=Speech.launch(List.of(Speech.find("SubnoteSpeech").toString(),Model.SMALL.path().toString()));
        try(var in=AudioSystem.getAudioInputStream(new File(file))){
            var format=in.getFormat();
            check(format.getSampleRate()==16000 && format.getChannels()==1 && format.getSampleSizeInBits()==16 && !format.isBigEndian());
            var pcm=ByteBuffer.wrap(in.readAllBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            var chunks=new Speech.Chunks();var stable=new Speech.Agreement();
            var words=new StringJoiner(" ");
            int silence=0;long start=System.nanoTime();
            while(pcm.hasRemaining()||silence++<12){
                float[] frame=new float[480];
                for(int i=0;i<480&&pcm.hasRemaining();i++)frame[i]=pcm.get()/32768f*0.02f;
                var w=chunks.add(frame);
                if(w==null)continue;
                String delta=stable.accept(Speech.request(worker,w.samples()),w.end());
                if(!delta.isEmpty())words.add(delta);
            }
            System.out.printf(Locale.ROOT,"%.2fs offline compute time: %s%n",(System.nanoTime()-start)*1e-9,words);
            check(words.toString().toLowerCase(Locale.ROOT).contains("country"));
        }finally{worker.destroyForcibly();}
    }
}
