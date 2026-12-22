import java.nio.file.*;
import java.util.*;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.zip.GZIPInputStream;
import static java.nio.charset.StandardCharsets.UTF_8;

final class RecoveryTest {
    static void run()throws Exception{
        cache();
        forms();
        finalHistory();
        var dir=Files.createTempDirectory("subnote-recovery");
        try{persistence(dir.resolve("scratch.sqlite"));}
        finally{
            try(var fs=Files.list(dir)){for(var file:fs.toList())Files.delete(file);}
            Files.delete(dir);
        }
        for(boolean active:List.of(false,true)){
            for(var route:Subnote.Recovery.values())if(route!=Subnote.Recovery.SPEECH)
                Tests.check(!Subnote.recoveryAction(route,active).equals("Повторить"));
        }
    }
    static void cache()throws Exception{
        var calls=new AtomicInteger();
        var random=new Random(8733);
        String gloss=GeneralizationTest.token(random,"бвгдзкм");
        try(var tx=new Translations((lang,source)->{
            calls.incrementAndGet();
            String target=gloss+" "+gloss;
            return new Opus.Reply(target,WordAlignment.parse(source,target,"0,0,800,400;1,1,850,500;"));
        })){
            var pick=new Study.Selection("x","x y",0);
            var expected=tx.contextual(pick,VideoLanguage.EN,gloss,false,()->true);
            Tests.check(expected.alignment()!=null);
            for(int i=1;i<=360;i++){
                tx.get("x "+i,Translations.OPUS,VideoLanguage.EN);
                if(i%30==0)Tests.check(tx.contextual(pick,VideoLanguage.EN,gloss,false,()->true).equals(expected));
            }
            Tests.check(calls.get()<=362);
            tx.release();
            Tests.check(tx.contextual(pick,VideoLanguage.EN,gloss,false,()->true).equals(expected));
        }
        for(int i=0;i<60;i++){
            String a=GeneralizationTest.token(random,"abcde"),b=GeneralizationTest.token(random,"ghijk");
            String sentence=a+" "+b+" "+a;
            var pick=new Study.Selection(b,sentence,a.length()+1);
            var links=WordAlignment.parse(sentence,"x y z","0,0,701,500;2,2,820,400;");
            Tests.check(links.window(pick).equals("y"));
            Tests.check(WordAlignment.parse(sentence,"z y x","2,0,701,500;0,2,820,400;").window(pick).isEmpty());
        }
    }
    private static String hypothesis(List<String> words,double middle){
        return Json.encode(Map.of("tokens",words.stream().map(k->" "+k).toList(),
            "text",String.join(" ",words),"timestamps",List.of(.1,middle,.9),"num_trailing_blanks",9));
    }
    static void finalHistory(){
        var rng=new Random(2127);
        for(int i=0;i<32;i++){
            String left=GeneralizationTest.token(rng,"abcdef"),right=GeneralizationTest.token(rng,"ghijkl");
            String old=GeneralizationTest.token(rng,"mnopq"),fresh=GeneralizationTest.token(rng,"rstuv");
            var first=List.of(left,old,right);
            for(boolean sameTime:List.of(true,false)){
                var shown=new ArrayList<String>();
                var history=new Captions(Captions.Mode.BALANCED,s->true,p->{});
                var pub=new Nemotron.Publisher(false,false,e->{
                    if(!e.revision()&&!e.words().isEmpty())shown.add(e.words());
                    history.accept(e,0);
                });
                pub.english=true;
                pub.update(hypothesis(first,.45),22000,false);
                var last=List.of(left,fresh,right);
                pub.update(hypothesis(last,sameTime?.46:.7),24000,true);
                Tests.check(shown.equals(List.of(String.join(" ",first))));
                Tests.check(history.transcript().equals(String.join(" ",sameTime?last:first)));
            }
        }
    }
    static void forms()throws Exception{
        int groups=0;
        try(var in=new DataInputStream(RecoveryTest.class.getResourceAsStream("/lexicons/ru.forms"))){
            for(int high;(high=in.read())!=-1;){
                int len=(high<<8)+in.readUnsignedByte(),size=in.readInt();
                in.skipNBytes(len);
                if(groups++%29!=0){in.skipNBytes(size);continue;}
                try(var block=new GZIPInputStream(new ByteArrayInputStream(in.readNBytes(size)))){
                    var rows=new String(block.readAllBytes(),UTF_8).split("\n");
                    for(int i:new int[]{0,rows.length/2,rows.length-1}){
                        var fields=rows[i].split("\t");
                        Tests.check(RussianForms.lemma(fields[0]).equals(fields[1]));
                    }
                }
            }
        }
        Tests.check(groups>0);
    }
    static void persistence(Path file)throws Exception{
        var db=new Deck(file);
        var notes=new ArrayList<String>();
        Study.Rpc server=(op,args)->switch(op){
            case "modelNames"->List.of("Subnote EN-RU");
            case "findNotes"->List.of();
            case "addNote"->{
                var note=(Map<?,?>)args.get("note");
                var fields=(Map<?,?>)note.get("fields");
                notes.add(fields.get("Meaning").toString());yield (long)notes.size();
            }
            default->null;
        };
        var lang=VideoLanguage.EN;
        int n=0;
        for(var target:List.of(Deck.Target.LOCAL,Deck.Target.BOTH))for(boolean reverse:List.of(false,true))
        for(boolean manual:List.of(true,false)){
            var c=new Study.Card("word","initial","word phrase","","d"+n++);
            var first=new CompletableFuture<ContextMeaning.Result>();
            var last=new CompletableFuture<ContextMeaning.Result>();
            int count=notes.size();
            var a=db.save(c,target,server,lang,false,first);
            var b=db.save(c.withText("new",""),target,server,lang,manual,last);
            Runnable old=()->first.complete(new ContextMeaning.Result("old",List.of(),"obsolete"));
            Runnable fresh=()->last.complete(new ContextMeaning.Result("correct",List.of(),"current"));
            db.retry(server);
            Tests.check(notes.size()==count&&db.unfinished()==1);
            if(reverse){fresh.run();b.get(5,TimeUnit.SECONDS);old.run();}
            else{old.run();a.get(5,TimeUnit.SECONDS);fresh.run();}
            CompletableFuture.allOf(a,b).get(5,TimeUnit.SECONDS);
            String expected=manual?"new":"correct";
            Tests.check(db.list(c.deck()).get(0).card().equals(c.withText(expected,"current")));
            Tests.check(db.unfinished()==0&&db.pending()==0);
            Tests.check(target==Deck.Target.LOCAL?notes.size()==count:
                notes.size()==count+1&&notes.get(count).equals(expected));
        }
        var c=new Study.Card("x","draft","x y x","","retry",2);
        var failure=new CompletableFuture<ContextMeaning.Result>();
        int count=notes.size();
        var job=db.save(c,Deck.Target.BOTH,server,lang,false,failure);
        failure.completeExceptionally(new TimeoutException());
        try{job.get(5,TimeUnit.SECONDS);throw new AssertionError();}
        catch(ExecutionException expected){Tests.check(db.pending()==1&&db.unfinished()==1);}
        db=new Deck(file);db.retry(server);
        Tests.check(notes.size()==count&&c.selection().occurrence()==2);
        try(var tx=new Translations(s->s,s->s,(l,s)->s.contains(" ")?"sentence":"updated")){
            db.retryContexts(tx);
        }
        Tests.check(db.unfinished()==0);
        db.retry(server);
        Tests.check(notes.size()==count+1&&db.pending()==0);
    }
}
