import java.nio.file.*;
import java.util.*;
import java.util.prefs.Preferences;

// Feed a selection manifest through the actual editor and Save button. The DB is disposable.
// Columns: language, start, end (UTF-16), sentence. No text-specific expectations.
public final class ClickReplay {
    public static void main(String[] args)throws Exception{
        var rows=Files.readAllLines(Path.of(args[0]));
        var prefs=Preferences.userRoot().node("click-"+System.nanoTime());
        var dir=Files.createTempDirectory("click-replay-");
        var db=new Deck(dir.resolve("cards.sqlite"));
        var app=LanguageSession.ui(()->new Subnote(prefs,List.of(),db));
        LanguageSession.app=app;
        try{
            System.out.println("language\tindex\tword\tmeaning\tsentence_ru");
            for(int i=1;i<rows.size();i++){
                var row=rows.get(i).split("\t",4);
                var lang=VideoLanguage.valueOf(row[0]);
                var pick=Objects.requireNonNull(Study.select(row[3],Integer.parseInt(row[1]),Integer.parseInt(row[2]),lang));
                LanguageSession.ui(()->{app.apply(LanguageSession.options(lang),false);app.choose(pick);return null;});
                LanguageSession.await(()->!app.meaning.getText().isBlank());
                LanguageSession.ui(()->{app.add.doClick(0);return null;});
                LanguageSession.await(()->app.add.isEnabled());
                Study.Card saved=null;
                for(int wait=0;wait<400&&saved==null;wait++){
                    for(var entry:db.list(lang.deck)){
                        var c=entry.card();
                        if(c.word().equals(pick.word())&&c.sentence().equals(pick.sentence())&&c.occurrence()==pick.occurrence()
                                &&!c.translated().isBlank())saved=c;
                    }
                    if(saved==null)Thread.sleep(50);
                }
                if(saved==null||saved.meaning().isBlank())throw new AssertionError("Missing card "+i);
                System.out.println(lang+"\t"+i+"\t"+pick.word()+"\t"+saved.meaning()+"\t"+saved.translated());
            }
        }finally{
            LanguageSession.ui(()->{app.stop();return null;});
            prefs.removeNode();
            try(var files=Files.list(dir)){for(var file:files.toList())Files.delete(file);}
            Files.delete(dir);
        }
    }
}
