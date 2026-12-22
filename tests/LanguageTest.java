import java.io.*;
import java.util.*;
import javax.swing.*;
import java.util.concurrent.atomic.*;
import java.nio.file.*;

final class LanguageTest {
    static void run()throws Exception{
        Tests.check(Translations.sentenceInput("um we should go home").equals("We should go home."));
        Tests.check(Translations.sentenceInput("can you hear me?").equals("Can you hear me?"));
        Tests.check(Translations.sentenceInput("put up with").equals("put up with"));
        Tests.check(Translations.sentenceInput("a museum and a stadium").equals("A museum and a stadium."));
        var de=VideoLanguage.DE;
        var ko=VideoLanguage.KO;
        Tests.check(de.lookup(Study.select("Häusern",1,1,de)).equals("дом"));
        Tests.check(Study.select("Die Häuser sind groß",4,10,de).word().equals("Häuser"));
        Tests.check(ko.lookup(Study.select("학교에서",0,0,ko)).equals("школа"));
        Tests.check(ko.lookup(Study.select("먹었어요",1,1,ko)).equals("есть, кушать"));
        Tests.check(ko.lookup(new Study.Selection("bank","bank")).isEmpty());
        Tests.check(!de.deckKey().equals(ko.deckKey()));
        var cfg=new Nemotron.Config(true,"English",true,true,true,true).forLanguage(de);
        Tests.check(!cfg.fp16()&&!cfg.topics()&&!cfg.verify()&&cfg.terms().isEmpty()&&cfg.language()==de);
        var calls=new AtomicInteger();
        try(var tx=new Translations(q->{throw new AssertionError();},q->{throw new AssertionError();},
                (lang,text)->{calls.incrementAndGet();Tests.check(!text.contains("\n"));return lang.name();})){
            Tests.check(tx.get("one\ntwo",Translations.OPUS,de).equals("DE"));
            Tests.check(tx.get("one two",Translations.OPUS,de).equals("DE")&&calls.get()==1);
            Tests.check(tx.get("one two",Translations.OPUS,ko).equals("KO")&&calls.get()==2);
            try{tx.get("one two","MyMemory",de);throw new AssertionError();}catch(IOException ok){}
        }
        for(var lang:List.of(de,ko)){
            Study.save(new Study.Card("Wort","слово","Wort","слово",lang.deck),(op,args)->{
                if(op.equals("modelNames"))return List.of();
                if(op.equals("createModel"))Tests.check(args.get("modelName").equals("Subnote "+lang.name()+"-RU"));
                if(op.equals("addNote"))Tests.check(Json.encode(args).contains(lang.deck));
                return 1L;
            },lang);
        }
        SwingUtilities.invokeAndWait(()->{
            var options=new Options(new Options.Values(Captions.Mode.BALANCED,Captions.Engine.NEMOTRON,true,"Словарь",
                Deck.Target.LOCAL,"My EN",true,27,45),5,false);
            for(var lang:List.of(de,ko,VideoLanguage.EN)){
                options.switchLanguage(lang);
                for(int page:List.of(1,2,5)){
                    options.select(page);AppearanceTest.render(options.root,752,608);
                    for(var child:options.body.getComponents())Tests.check(child.getY()+child.getHeight()<=options.body.getHeight());
                }
            }
            Tests.check(options.name.getText().equals("My EN")&&options.source.equals("Словарь"));
        });
        if(LanguagePacks.ready(VideoLanguage.EN))local();
    }
    static void local()throws Exception{
        try(var t=new Translations()){
            String line=t.get("We sat on the bank of the river.",Translations.OPUS,VideoLanguage.EN);
            Tests.check(line.contains("берег"));
            Tests.check(t.get("Good morning.\nHow are you?",Translations.OPUS,VideoLanguage.EN).contains("утро"));
        }
        var result=new AtomicReference<Subnote>();
        SwingUtilities.invokeAndWait(()->{
            var app=new Subnote();result.set(app);
            app.choose(new Study.Selection("bank","We sat on the bank of the river."));
        });
        var done=new AtomicBoolean();
        for(int i=0;i<200&&!done.get();i++){
            Thread.sleep(25);
            SwingUtilities.invokeAndWait(()->{
                Subnote app=result.get();
                done.set(app.meaning.getText().equals("берег")&&app.info.getText().contains("берег"));
            });
        }
        Tests.check(done.get());
        SwingUtilities.invokeAndWait(()->{
            var app=result.get();
            app.choose(new Study.Selection("book","Can you book a table for two?"));
            app.choose(new Study.Selection("i have to go home","I have to go home."));
            app.meaning.setText("Мой вариант");
        });
        Thread.sleep(350);
        SwingUtilities.invokeAndWait(()->Tests.check(result.get().meaning.getText().equals("Мой вариант")));
    }
}
