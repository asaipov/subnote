import java.util.*;

final class LiveQualityTest {
    private static String scored(String text,int blanks,double... scores){
        String[] parts=text.split(" ");
        var times=new ArrayList<Double>();var tokens=new ArrayList<String>();
        for(int i=0;i<parts.length;i++){times.add(.08*i);tokens.add(" "+parts[i]);}
        return Json.encode(Map.of("tokens",tokens,"timestamps",times,"text",text,"num_trailing_blanks",blanks,
            "ys_probs",Arrays.stream(scores).boxed().toList()));
    }
    static void run(){
        var events=new ArrayList<Captions.Event>();
        var p=new Nemotron.Publisher(false,false,events::add);
        p.update(scored("supp",2,-.01),8000,false);
        p.update(scored("supp",6,-.01),13120,false);
        Tests.check(events.isEmpty());
        p.update(scored("suppose I",1,-.01,-.02),15680,false);
        Tests.check(events.size()==1&&events.get(0).words().equals("suppose"));
        p.update(scored("suppose I",9,-.01,-.02),19520,true);
        Tests.check(events.size()==2&&events.get(1).words().equals("I"));
        events.clear();
        p.update(scored("you",3,-.6),7200,false);
        Tests.check(events.isEmpty());
        p.update(scored("your hat",0,-.6,-.04),9760,false);
        Tests.check(events.size()==1&&events.get(0).words().equals("your"));
        p.update(scored("your hat",9,-.6,-.04),17000,true);
        events.clear();
        p.update(scored("rest here",0,-1.7,-.02),10000,false);
        Tests.check(events.isEmpty());
        p.update(scored("rust here",1,-1.7,-.02),12560,false);
        Tests.check(events.isEmpty());
        p.update(scored("rust here",3,-1.7,-.02),15120,false);
        Tests.check(events.size()==1&&events.get(0).words().equals("rust"));
        p.update(scored("rust here",5,-1.7,-.02),16000,true);
        Tests.check(events.get(1).words().equals("here"));
        Tests.check(LiveCheck.scores(Map.of("tokens",List.of(" x"),"ys_probs",List.of()),1)==null);
        Tests.check(LiveCheck.scores(Map.of("tokens",List.of(" x"),"ys_probs",List.of(1.0)),1)==null);
        var scores=LiveCheck.scores(Map.of("tokens",List.of(" wit","ness"," now"),"ys_probs",List.of(-.01,-.4,-.07)),2);
        Tests.check(Arrays.equals(scores,new double[]{-.4,-.07}));
        var check=new LiveCheck();
        var original=List.of(new WordTimes.Span("a",0,1280),new WordTimes.Span("board",1280,2560));
        var alt=LiveCheck.alternate(scored("a bored",7,-.1,-.1),0,10000);
        Tests.check(check.pick(alt,original,1,-1.2)==null);
        check.remember(List.of("bored","not","four"));
        Tests.check("bored".equals(check.pick(alt,original,1,-1.2)));
        Tests.check(check.pick(alt,original,1,-.03)==null);
        for(String word:List.of("not","four","John","never","cannot")){
            var unsafe=LiveCheck.alternate(scored("a "+word,7,-.1,-.01),0,10000);
            Tests.check(check.pick(unsafe,original,1,-2.)==null);
        }
        Tests.check(check.pick(LiveCheck.alternate(scored("a bored",7,-.1,-.1),10000,10000),original,1,-2)==null);
        Tests.check(new Nemotron.Config(false,"",true).search());
        Tests.check(!Nemotron.Config.DEFAULT.verify());
        for(String test:List.of("She gave up smoking.|gave|gave up|бросить","They ran out of milk.|out|ran out of|исчерпать",
               "I looked it up yesterday.|looked|looked it up|справочнике","I was under the weather.|weather|under the weather|нездоровится",
               "She turned down the radio.|down|turned down|убавить","You figured out the answer.|figured|figured out|разобраться")){
            var row=test.split("[|]");
            var hit=Expressions.at(row[0],row[0].indexOf(row[1]));
            Tests.check(hit!=null);
            var choice=Study.select(row[0],hit.start(),hit.end());
            Tests.check(choice.word().equals(row[2]));
            Tests.check(choice.sentence().equals(row[0])&&Lexicon.lookup(choice).contains(row[3]));
        }
        Tests.check(Expressions.at("I gave. Up here",3)==null);
        Tests.check(Expressions.at("I gave\nup",3)==null);
        Tests.check(Expressions.at("I looked it up",9)==null);
        Tests.check(Study.select("They gave up",5,9).word().equals("gave"));
        for(String sample:List.of("miss|I never thought I’d miss this place.|скучать по","miss|Did I miss the point?|упустить суть",
                "miss|We can't miss the sunrise.|пропустить","light|This suitcase is very light.|лёгкий",
                "light|Turn on the light.|свет","fine|I had to pay a fine.|штраф","children|Do children like music?|дети")){
            var row=sample.split("[|]");
            Lexicon.prepare(row[1]);
            var value=new Study.Selection(row[0],row[1]);
            Tests.check(Lexicon.lookup(value).equals(row[2]));
            Tests.check(Lexicon.answer(value).options().isEmpty());
        }
    }
}
