import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.prefs.Preferences;
import javax.swing.SwingUtilities;

// Replay one continuous capture process through the same apply/save handlers as the UI.
public class LanguageSession {
    static final VideoLanguage[] order={VideoLanguage.EN,VideoLanguage.DE,VideoLanguage.KO,VideoLanguage.EN};
    static Subnote app;
    static void send(Path dir,String[] args)throws Exception{
        Files.createFile(dir.resolve("started")); // a capture restart must fail this test
        for(int i=0;i<order.length;i++){
            for(int j=0;!Files.exists(dir.resolve("play"+i));j++){
                if(j>=1500)throw new AssertionError("Playback timeout");
                Thread.sleep(20);
            }
            System.out.write(Files.readAllBytes(Path.of(args[2+order[i].ordinal()])));
            System.out.write(new byte[128000]);System.out.flush();
        }
        Thread.sleep(30000);
    }
    static <T> T ui(Callable<T> read)throws Exception{
        var task=new FutureTask<T>(read);SwingUtilities.invokeAndWait(task);return task.get();
    }
    static void await(Callable<Boolean> condition)throws Exception{
        for(int i=0;i<600;i++){
            if(ui(condition))return;
            Thread.sleep(40);
        }
        throw new AssertionError(ui(()->app.archive.getText()+" / "+app.notice.getToolTipText()+" / "+app.info.getText()));
    }
    static Options.Values options(VideoLanguage lang){
        return new Options.Values(Captions.Mode.BALANCED,Captions.Engine.NEMOTRON,true,Translations.OPUS,
            Deck.Target.LOCAL,lang.deck,true,27,45,Nemotron.Config.DEFAULT,AudioProfile.DEFAULT,lang);
    }
    public static void main(String[] args)throws Exception{
        if(args.length==5&&args[0].equals("send")){send(Path.of(args[1]),args);return;}
        if(args.length!=3)throw new IllegalArgumentException("Expected EN DE KO float32 16 kHz raw files");
        for(var l:order)if(!LanguagePacks.ready(l))throw new IllegalStateException("Install "+l);
        var dir=Files.createTempDirectory("subnote-session-");
        var prefs=Preferences.userRoot().node("subnote-session-"+System.nanoTime());
        var db=new Deck(dir.resolve("cards.sqlite"));
        try{
            var input=List.of(Path.of(System.getProperty("java.home"),"bin","java").toString(),
                "-cp",System.getProperty("java.class.path"),"LanguageSession","send",dir.toString(),args[0],args[1],args[2]);
            ui(()->{app=new Subnote(prefs,input,db);return null;});
            for(int i=0;i<order.length;i++){
                var lang=order[i];
                boolean start=i==0;
                ui(()->{app.apply(options(lang),start);if(start)app.history.doClick(0);return null;});
                // Feed the next clip immediately, even while the next decoder is loading.
                Files.createFile(dir.resolve("play"+i));
                await(()->prefs.get("videoLanguage","EN").equals(lang.name()));
                var expected=switch(lang){case EN->"dinner";case DE->"zwei";case KO->"당신이";};
                if(i==3&&!ui(()->app.archive.getText()).toLowerCase().contains("dinner"))throw new AssertionError("Lost EN history");
                int lines=i==3?2:1;
                await(()->app.archive.getText().lines().filter(s->s.toLowerCase().contains(expected.toLowerCase())).count()>=lines);
                String history=ui(()->app.archive.getText());
                System.out.println(lang+" · "+history);
                if((lang!=VideoLanguage.EN&&history.contains("dinner"))||(lang!=VideoLanguage.DE&&history.contains("Wurst"))||
                        (lang!=VideoLanguage.KO&&history.contains("조국")))throw new AssertionError("Mixed history");
                if(i==3)break;
                var pick=switch(lang){
                    case EN->new Study.Selection("bank","We sat on the bank of the river.");
                    case DE->new Study.Selection("Häuser","Die Häuser sind groß.");
                    case KO->new Study.Selection("학교에","저는 오늘 학교에 가지 않았어요.");
                };
                ui(()->{app.choose(pick);return null;});
                await(()->!app.meaning.getText().isBlank()&&app.info.getToolTipText()!=null);
                ui(()->{app.add.doClick(0);return null;});
                await(()->app.add.isEnabled());
                var saved=db.list(lang.deck);
                if(saved.size()!=1||!saved.get(0).card().word().equals(pick.word())||
                    saved.get(0).card().translated().isBlank())throw new AssertionError(saved);
                System.out.println(saved.get(0).card());
            }
            if(db.names().size()!=3)throw new AssertionError("Missing deck");
            System.out.println("One capture, four selections, separate histories and three SQLite decks OK");
        }finally{
            ui(()->{if(app!=null)app.stop();return null;});
            prefs.removeNode();
            try(var files=Files.walk(dir)){for(var p:files.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}
        }
    }
}
