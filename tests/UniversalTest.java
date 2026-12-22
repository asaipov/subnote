import java.util.*;
import java.util.concurrent.*;
import java.io.*;
import java.nio.file.*;

final class UniversalTest {
    static void run()throws Exception{
        for(String word:List.of("mer","Fluss","바다","mar","البحر")){
            var pick=new Study.Selection(word,word+" ...");
            Tests.check(ContextMeaning.rank(pick,"мир, море",List.of(),"Мы идём к морю.").meaning().equals("море"));
            var check=new LiveCheck();
            var keys=List.of(word,"next");
            Tests.check(check.limit(keys,0,1,1,8000,new double[]{-2,-.01},false,false)==0);
            Tests.check(check.limit(keys,0,1,1,10560,new double[]{-2,-.01},false,false)==0);
            Tests.check(check.limit(keys,0,1,1,13120,new double[]{-2,-.01},false,false)==1);
            Tests.check(check.limit(keys,0,2,8,13120,null,false,false)==2);
        }
        Tests.check(ContextMeaning.aligned("На улице снег.","На улице XYZ.").equals("снег"));
        Tests.check(ContextMeaning.aligned("На улице снег.","В доме XYZ.").isBlank());
        var pick=Study.select("Bank und Bank.",10,10,VideoLanguage.DE);
        Tests.check(ContextMeaning.mask(pick).equals("Bank und XYZ."));
        Tests.check(ContextMeaning.rank(pick,"банк, скамейка",List.of(),"Банк и скамейка.").meaning().equals("скамейка"));
        Tests.check(VideoLanguage.DE.lookup(Study.select("Wir stehen morgens auf.",19,19,VideoLanguage.DE)).equals("вставать"));
        Tests.check(VideoLanguage.DE.lookup(Study.select("Ich stehe heute auf.",11,11,VideoLanguage.DE)).equals("сегодня"));
        Tests.check(VideoLanguage.KO.lookup(Study.select("배가 고파요.",0,0,VideoLanguage.KO)).equals("хотеть есть"));
        Tests.check(ContextMeaning.rank(new Study.Selection("x","x"),"банк, берег",List.of(),"На берегу реки").meaning().equals("берег"));
        Tests.check(Nemotron.Publisher.complete("은행 중단","은행중단 중단").equals("은행 중단"));
        Tests.check(Nemotron.Publisher.complete("wie im","wieder im").equals("wie im"));
        Tests.check(Nemotron.Publisher.complete("카","카탈로니아어로만").equals("카탈로니아어로만"));
        var pages=new ArrayList<Captions.Page>();
        var flow=new Captions(Captions.Mode.BALANCED,s->true,pages::add);
        flow.trackPaint(()->false);
        var pub=new Nemotron.Publisher(false,false,e->flow.accept(e,10));pub.english=false;
        pub.update("{\"text\":\"카\",\"num_trailing_blanks\":9}",16000,false);
        flow.tick(2000);flow.painted("카",2001,(a,b)->true);
        var token=flow.locate("카",0,1);
        Tests.check(token!=null);
        pub.update("{\"text\":\"카탈로니아어로만\",\"num_trailing_blanks\":9}",20000,true);
        flow.tick(3000);
        Tests.check(flow.transcript().equals("카탈로니아어로만"));
        Tests.check(flow.selection(token,VideoLanguage.KO).word().equals("카탈로니아어로만"));
        Tests.check(pages.get(pages.size()-1).body().equals("카"));
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        var entered=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        try(var tx=new Translations(q->q,q->q,(lang,value)->{
            calls.incrementAndGet();entered.countDown();release.await(3,TimeUnit.SECONDS);return "текст";
        })){
            Callable<String> request=()->tx.get("idem",Translations.OPUS,VideoLanguage.DE);
            var first=Media.work.submit(request);
            Tests.check(entered.await(3,TimeUnit.SECONDS));
            var other=Media.work.submit(request);
            release.countDown();
            Tests.check(first.get().equals(other.get())&&calls.get()==1);
        }
        cards();
    }
    static void cards()throws Exception{
        Path dir=Files.createTempDirectory("subnote-delivery");
        try{
            Deck db=new Deck(dir.resolve("review.sqlite"));
            var c=new Study.Card("Bank","скамейка","Die Bank ist alt.","Скамейка старая.","test");
            var auto=new Study.Card(c.word(),"банк",c.sentence(),"",c.deck());
            Study.Rpc offline=(action,args)->{throw new IOException("offline");};
            db.save(c,Deck.Target.LOCAL,offline);
            db.save(auto,Deck.Target.LOCAL,offline);
            Tests.check(db.first("test").get(0).card().equals(c));
            db.edit(db.first("test").get(0),auto);
            db.save(c,Deck.Target.LOCAL,offline);
            Tests.check(db.first("test").get(0).card().equals(auto));
            try{db.save(auto,Deck.Target.BOTH,offline,VideoLanguage.DE);throw new AssertionError();}
            catch(IOException expected){Tests.check(db.pending()==1);}
            var sent=new ArrayList<String>();
            Study.Rpc rpc=(action,args)->{
                if(action.equals("modelNames"))return List.of("Subnote DE-RU");
                if(action.equals("findNotes"))return List.of();
                if(action.equals("addNote"))sent.add(Json.encode(args));
                return 100L;
            };
            var reopened=new Deck(db.file);
            reopened.retry(rpc);reopened.retry(rpc);
            Tests.check(sent.size()==1&&sent.get(0).contains("DE-RU")&&reopened.pending()==0);
            Tests.check(!Study.identity(auto,VideoLanguage.DE).equals(Study.identity(
                new Study.Card("Bank","банк","Die Bank ist zu.","","test"),VideoLanguage.DE)));
            Tests.check(Arrays.equals(db.counts("test",Long.MAX_VALUE),Review.counts(db.list("test"),Long.MAX_VALUE)));
        }finally{
            try(var files=Files.list(dir)){for(Path p:files.toList())Files.delete(p);}
            Files.delete(dir);
        }
    }
}
