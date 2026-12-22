import java.io.*;
import java.nio.file.*;
import java.sql.DriverManager;
import java.text.Normalizer;
import java.util.*;
import java.util.concurrent.*;

final class GeneralizationTest {
    static String token(Random rng,String chars){
        StringBuilder w=new StringBuilder();
        for(int i=3+rng.nextInt(7);i>0;i--)w.append(chars.charAt(rng.nextInt(chars.length())));
        return w.toString();
    }
    static void run()throws Exception{
        var rng=new Random(750231);
        for(String alphabet:List.of("abcdeüä","가나다라마바자","αβγδεζηθι","ابتدركلمن","абвгдежзи")){
            for(int i=0;i<60;i++){
                var lang=VideoLanguage.values()[i%VideoLanguage.values().length];
                String term=token(rng,alphabet),left=term+token(rng,alphabet),other=left+term;
                String raw=Normalizer.normalize(term,Normalizer.Form.NFD);
                String line=left+" "+raw+" "+other+" "+term;
                int at=line.lastIndexOf(term);
                var pick=Study.select(line,at,at+term.length(),lang);
                Tests.check(pick.occurrence()==2&&ContextMeaning.mask(pick).equals(left+" "+term+" "+other+" XYZ"));
                Tests.check(Study.select(line,left.length()+1,left.length()+1,lang).occurrence()==1);
                String phrase=term+", "+other;
                Tests.check(Study.select(phrase+" "+phrase,0,phrase.length(),lang).occurrence()==1);
                var flow=new Captions(Captions.Mode.BALANCED,s->true,p->{});
                flow.trackPaint(()->false);
                String shown=left+" "+term+" "+other;
                flow.accept(Captions.Event.text(1,shown,"",true),1);
                flow.tick(1001);flow.painted(shown,1002,(a,b)->true);
                var anchor=flow.locate(shown,left.length()+1,left.length()+1+term.length());
                Tests.check(anchor!=null&&flow.selection(anchor,lang).word().equals(term));
                var revised=i%2==0?other+" "+shown:left+" "+other+" "+other;
                flow.accept(new Captions.Event(1,revised,"",true,true),1100);
                Tests.check(flow.transcript().equals(revised)&&flow.selection(anchor,lang)==null);
                String answer="ж"+token(rng,"бвгдклмн"),hint="ф"+token(rng,"бвгдклмн");
                var senses=new ArrayList<>(List.of(hint,answer,"к"+hint));
                Collections.shuffle(senses,rng);
                String particle=String.valueOf((char)('а'+rng.nextInt(32)));
                Tests.check(ContextMeaning.decide(pick,hint,List.of(particle,hint),particle+" "+answer).meaning().equals(hint));
                Tests.check(ContextMeaning.decide(pick,hint,senses,"и "+answer+".").meaning().equals(answer));
                Tests.check(ContextMeaning.decide(pick,hint,senses,"").choices().containsAll(senses));
                Tests.check(!Nemotron.Publisher.localPatch(term,left,4000,
                    List.of(new WordTimes.Span(left,4000+(i%2==0?-1:1)*(1281+rng.nextInt(2000)),9000))));
            }
        }
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        try(var tx=new Translations(q->q,q->q,(lang,q)->{calls.incrementAndGet();return "фраза, продолжение";})){
            for(var lang:VideoLanguage.values()){
                var pick=new Study.Selection("x","x y");
                String word=tx.get(pick.word(),Translations.OPUS,lang);
                var result=tx.contextual(pick,lang,word,false,()->true);
                Tests.check(result.choices().equals(List.of(word)));
                try{tx.get("z",Translations.OPUS,lang,()->false);throw new AssertionError();}
                catch(CancellationException expected){}
            }
            Tests.check(calls.get()==VideoLanguage.values().length*2);
        }
        var dir=Files.createTempDirectory("generalization-");
        try{persistence(dir.resolve("test.sqlite"));}
        finally{
            try(var files=Files.list(dir)){for(Path p:files.toList())Files.delete(p);}
            Files.delete(dir);
        }
    }
    static void persistence(Path file)throws Exception{
        try(var db=DriverManager.getConnection("jdbc:sqlite:"+file);var st=db.createStatement()){
            st.execute("CREATE TABLE cards(id INTEGER PRIMARY KEY,deck TEXT,word TEXT,meaning TEXT,sentence TEXT,translation TEXT,due INTEGER,state TEXT,UNIQUE(deck,word,sentence))");
            st.execute("CREATE TABLE delivery(card INTEGER PRIMARY KEY,language TEXT,token TEXT,note INTEGER)");
            st.execute("INSERT INTO cards VALUES(99,'old','w','v','s','t',123,'{}')");
            st.execute("INSERT INTO delivery VALUES(99,'DE','token',55)");
        }
        var db=new Deck(file);
        var legacy=db.list("old").get(0);
        Tests.check(legacy.id()==99&&legacy.due()==123&&legacy.state().equals("{}")&&db.pending()==0);
        Study.Rpc offline=(action,args)->{throw new IOException("offline");};
        db.save(legacy.card(),Deck.Target.LOCAL,offline,VideoLanguage.DE);
        Tests.check(db.list("old").size()==1);
        Set<String> tags=new HashSet<>();
        for(var lang:VideoLanguage.values())for(int pos=1;pos<=3;pos++){
            var c=new Study.Card("w","v","w w w","","d",pos);
            db.save(c,Deck.Target.LOCAL,offline,lang);
            Tests.check(tags.add(Study.identity(c,lang)));
        }
        Tests.check(db.list("d").size()==tags.size());
        for(int i=0;i<4;i++){
            boolean manual=i==1;
            var future=new CompletableFuture<ContextMeaning.Result>();
            var c=new Study.Card("w","v","w x","","d"+i);
            var done=db.save(c,Deck.Target.LOCAL,offline,VideoLanguage.DE,manual,future);
            var initial=db.list(c.deck()).get(0);
            Tests.check(!done.isDone()&&initial.card().equals(c));
            if(i==2)db.edit(initial,c.withText("edited",""));
            if(i==3)db.save(c.withText("later",""),Deck.Target.LOCAL,offline,VideoLanguage.DE,true);
            future.complete(new ContextMeaning.Result("auto",List.of(),"line"));
            done.get(5,TimeUnit.SECONDS);
            var expected=switch(i){case 0->"auto";case 1->"v";case 2->"edited";default->"later";};
            Tests.check(db.list(c.deck()).get(0).card().equals(c.withText(expected,i<2?"line":"")));
        }
        // A per-card conflict must not block other jobs or drop changes
        // made in a different client.
        var c=new Study.Card("term","v","term x","","linked");
        var remote=new HashMap<String,Object>();
        Study.Rpc server=(op,args)->switch(op){
            case "modelNames"->List.of("Subnote EN-RU");
            case "findNotes"->args.get("query").equals("nid:7")?List.of(7L):List.of();
            case "notesInfo"->List.of(Map.of("noteId",7L,"modelName","Subnote EN-RU","fields",remote));
            case "addNote","updateNoteFields"->{
                var note=(Map<?,?>)args.get("note");
                ((Map<?,?>)note.get("fields")).forEach((k,v)->remote.put(k.toString(),Map.of("value",v)));
                yield 7L;
            }
            default->null;
        };
        db.save(c,Deck.Target.BOTH,server);
        db.edit(db.list("linked").get(0),c.withText("local","line"));
        db.retry(server);
        Tests.check(db.pending()==0&&remote.get("Meaning").equals(Map.of("value","local")));
        remote.put("Meaning",Map.of("value","external"));
        db.edit(db.list("linked").get(0),c.withText("again","line"));
        var later=new Study.Card("more","new","more x","","other");
        try{db.save(later,Deck.Target.BOTH,offline);throw new AssertionError();}
        catch(IOException expected){Tests.check(db.pending()==2);}
        var sent=new java.util.concurrent.atomic.AtomicInteger();
        Study.Rpc two=(action,args)->{
            if(action.equals("addNote")){sent.incrementAndGet();return 8L;}
            return server.call(action,args);
        };
        try{db.retry(two);throw new AssertionError();}
        catch(IOException conflict){Tests.check(sent.get()==1&&db.pending()==1&&remote.get("Meaning").equals(Map.of("value","external")));}
    }
}
