import java.nio.file.*;
import java.util.*;
import java.util.prefs.Preferences;

public final class ColdStartRecovery {
    public static void main(String[] args)throws Exception{
        var dir=Files.createTempDirectory("cold-recovery-");
        var prefs=Preferences.userRoot().node("recovery-"+System.nanoTime());
        var db=new Deck(dir.resolve("cards.sqlite"));
        var app=LanguageSession.ui(()->new Subnote(prefs,List.of(dir.resolve("missing-input").toString()),db));
        LanguageSession.app=app;
        try{
            for(var lang:VideoLanguage.values()){
                var next=VideoLanguage.values()[(lang.ordinal()+1)%VideoLanguage.values().length];
                LanguageSession.ui(()->{
                    app.apply(LanguageSession.options(lang),false);
                    app.apply(LanguageSession.options(next),true);
                    return null;
                });
                LanguageSession.await(()->app.notice.getText().equals("Подробнее")&&app.listen.isEnabled());
                if(!prefs.get("videoLanguage","EN").equals(lang.name()))throw new AssertionError("Lost "+lang);
            }
            System.out.println("Cold capture failure restored previous language for each source");
        }finally{
            LanguageSession.ui(()->{app.stop();return null;});
            prefs.removeNode();
            try(var files=Files.list(dir)){for(var file:files.toList())Files.delete(file);}
            Files.delete(dir);
        }
    }
}
