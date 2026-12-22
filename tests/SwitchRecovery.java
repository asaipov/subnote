import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.prefs.Preferences;
import javax.swing.*;

// Requires the packaged EN recognizer. Use a disposable -Duser.home with
// no multilingual model. Never modify a user's actual language packages.
public class SwitchRecovery {
    public static void main(String[] args)throws Exception{
        if(args.length==3&&args[0].equals("send")){
            for(int i=0;i<2;i++){
                for(int wait=0;!Files.exists(Path.of(args[1],"play"+i));wait++){
                    if(wait>1200)throw new AssertionError("Playback timeout");
                    Thread.sleep(25);
                }
                System.out.write(Files.readAllBytes(Path.of(args[2])));
                System.out.write(new byte[128000]);System.out.flush();
            }
            Thread.sleep(30000);return;
        }
        if(LanguagePacks.speechReady())throw new IllegalStateException("Use an isolated empty profile");
        var dir=Files.createTempDirectory("subnote-recovery-");
        var prefs=Preferences.userRoot().node("recovery-"+System.nanoTime());
        var input=List.of(Path.of(System.getProperty("java.home"),"bin","java").toString(),
            "-cp",System.getProperty("java.class.path"),"SwitchRecovery","send",dir.toString(),args[0]);
        var app=LanguageSession.ui(()->new Subnote(prefs,input,new Deck(dir.resolve("cards.sqlite"))));
        LanguageSession.app=app;
        try{
            LanguageSession.ui(()->{app.apply(LanguageSession.options(VideoLanguage.EN),true);app.history.doClick(0);return null;});
            Files.createFile(dir.resolve("play0"));
            LanguageSession.await(()->app.archive.getText().contains("dinner"));
            LanguageSession.ui(()->{
                app.choose(new Study.Selection("dinner","Last night we went out for dinner"));
                app.meaning.setText("Моя правка");
                app.apply(LanguageSession.options(VideoLanguage.DE),false);return null;
            });
            LanguageSession.await(()->app.notice.getText().equals("Подробнее")&&app.listen.isEnabled());
            Files.createFile(dir.resolve("play1"));
            LanguageSession.await(()->app.archive.getText().lines().filter(s->s.contains("dinner")).count()==2);
            if(!prefs.get("videoLanguage","EN").equals("EN")||
                !LanguageSession.ui(()->app.meaning.getText().equals("Моя правка")))throw new AssertionError();
            System.out.println("Missing model · capture, history, EN and custom gloss preserved");
        }finally{
            LanguageSession.ui(()->{app.stop();return null;});
            prefs.removeNode();
            try(var files=Files.list(dir)){for(var path:files.toList())Files.delete(path);}
            Files.delete(dir);
        }
    }
}
