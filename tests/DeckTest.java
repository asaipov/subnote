import java.nio.file.*;
import java.time.*;
import java.io.IOException;

final class DeckTest {
    static void run()throws Exception{
        var dir=Files.createTempDirectory("subnote-test-");
        try{
            var db=new Deck(dir.resolve("test.sqlite"));
            var c=new Study.Card("bank","берег","I sat by the river bank.","Я сидел на берегу.","test");
            Study.Rpc offline=(action,args)->{throw new IOException("offline");};
            db.save(c,Deck.Target.LOCAL,offline);
            Tests.check(db.list("other").isEmpty());
            Tests.check(db.list("test").get(0).card().equals(c));
            for(int i=0;i<4;i++){
                var before=db.list("test").get(0);
                var now=Instant.ofEpochMilli(before.due()+1000);
                db.review(before,i,now);
                var after=db.list("test").get(0);
                Tests.check(after.due()>now.toEpochMilli());
                try{db.review(before,0,now);throw new AssertionError();}
                catch(IOException expected){Tests.check(expected.getMessage().contains("изменилась"));}
                db.save(c,Deck.Target.LOCAL,offline);
                Tests.check(db.list("test").size()==1&&db.list("test").get(0).state().equals(after.state()));
            }
            var other=new Study.Card("bank","банк","I paid the bank.","","test");
            try{db.save(other,Deck.Target.ANKI,offline);throw new AssertionError();}catch(IOException ex){Tests.check(db.list("test").size()==1);}
            try{db.save(other,Deck.Target.BOTH,offline);throw new AssertionError();}catch(IOException ex){Tests.check(db.list("test").size()==2&&ex.getMessage().contains("сохранено"));}
            db.export("test",dir.resolve("test.tsv"));Tests.check(Files.readString(dir.resolve("test.tsv")).contains("bank\tберег"));
            for(var lang:VideoLanguage.values()){
                var term=switch(lang){case EN->"bank";case DE->"Häuser";case KO->"학교에";};
                var card=new Study.Card(term,lang.lookup(new Study.Selection(term,term)),term,"тест",lang.deck);
                db.save(card,Deck.Target.LOCAL,offline,lang);
                db.save(card,Deck.Target.LOCAL,offline,lang);
                var rows=new Deck(db.file).list(lang.deck);
                Tests.check(rows.size()==1&&rows.get(0).card().equals(card));
            }
            Tests.check(Deck.field("=1+1").startsWith("'"));
        }finally{
            try(var files=Files.list(dir)){for(var path:files.toList())Files.delete(path);}
            Files.delete(dir);
        }
    }
}
