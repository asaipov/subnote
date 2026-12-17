import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.io.*;
import io.github.openspacedrepetition.*;

final class Deck {
    enum Target {
        LOCAL("Subnote","В колоду"), ANKI("Anki","В Anki"), BOTH("Subnote и Anki","В обе");
        final String label,action;
        Target(String label,String action){this.label=label;this.action=action;}
        public String toString(){return label;}
    }
    record Entry(long id,Study.Card card,long due,String state){
        public String toString(){return card.word();}
    }
    final Path file;
    Deck(){this(Path.of(System.getProperty("user.home"),Media.MAC?"Library/Application Support/Subnote":".subnote","cards.sqlite"));}
    Deck(Path file){this.file=file;}
    private Connection open()throws Exception{
        Files.createDirectories(file.getParent());
        var db=DriverManager.getConnection("jdbc:sqlite:"+file);
        try(var st=db.createStatement()){
            st.execute("PRAGMA busy_timeout=3000");
            st.execute("CREATE TABLE IF NOT EXISTS cards(id INTEGER PRIMARY KEY, deck TEXT, word TEXT, meaning TEXT, sentence TEXT, translation TEXT, due INTEGER, state TEXT, UNIQUE(deck,word,sentence))");
            st.execute("CREATE TABLE IF NOT EXISTS reviews(id INTEGER PRIMARY KEY, card INTEGER, reviewed INTEGER, grade INTEGER, state TEXT)");
        }catch(Exception e){db.close();throw e;}
        return db;
    }
    void save(Study.Card card,Target target,Study.Rpc rpc)throws Exception{
        if(card.word().isBlank()||card.meaning().isBlank()||card.deck().isBlank())throw new IOException("Заполните карточку");
        if(target!=Target.ANKI){
            try(var db=open();var st=db.prepareStatement("INSERT INTO cards(deck,word,meaning,sentence,translation,due,state) VALUES(?,?,?,?,?,?,?) ON CONFLICT(deck,word,sentence) DO UPDATE SET meaning=excluded.meaning,translation=excluded.translation")){
                st.setString(1,card.deck());st.setString(2,card.word());st.setString(3,card.meaning());
                st.setString(4,card.sentence());st.setString(5,card.translated());
                st.setLong(6,System.currentTimeMillis());st.setString(7,Card.builder().build().toJson());st.executeUpdate();
            }
        }
        if(target!=Target.LOCAL)try{Study.save(card,rpc);}
        catch(Exception ex){throw new IOException((target==Target.BOTH?"В Subnote сохранено. ":"")+"Anki · "+(ex instanceof java.net.ConnectException?"запустите Anki с AnkiConnect":ex.getMessage()),ex);}
    }
    List<Entry> list(String deck)throws Exception{
        var entries=new ArrayList<Entry>();
        try(var db=open();var st=db.prepareStatement("SELECT * FROM cards WHERE deck=? ORDER BY due,id")){
            st.setString(1,deck);
            try(var r=st.executeQuery()){
                while(r.next())entries.add(new Entry(r.getLong("id"),new Study.Card(r.getString("word"),r.getString("meaning"),r.getString("sentence"),r.getString("translation"),deck),r.getLong("due"),r.getString("state")));
            }
        }
        return entries;
    }
    record Plan(Entry entry,int rating,String state,java.time.Duration interval){}
    static Plan plan(Entry entry,int rating,Instant now){
        var card=Scheduler.builder().build().reviewCard(Card.fromJson(entry.state()),Rating.values()[rating],now).card();
        return new Plan(entry,rating,card.toJson(),java.time.Duration.between(now,card.getDue()));
    }
    List<String> names()throws Exception{
        List<String> names=new ArrayList<>();
        try(var db=open();var st=db.createStatement();var rs=st.executeQuery("SELECT DISTINCT deck FROM cards ORDER BY deck COLLATE NOCASE")){
            while(rs.next())names.add(rs.getString(1));
        }
        return names;
    }
    int[] grades(String name,long start)throws Exception{
        int[] counts=new int[4];
        try(var db=open();var st=db.prepareStatement("SELECT grade,COUNT(*) FROM reviews JOIN cards ON cards.id=reviews.card WHERE deck=? AND reviewed>=? GROUP BY grade")){
            st.setString(1,name);st.setLong(2,start);
            try(var r=st.executeQuery()){while(r.next())counts[r.getInt(1)-1]=r.getInt(2);}
        }return counts;
    }
    void edit(Entry e,Study.Card c)throws Exception{
        if(c.word().isBlank()||c.meaning().isBlank())throw new IOException("Заполните слово и перевод");
        try(var db=open();var st=db.prepareStatement("UPDATE cards SET word=?,meaning=?,sentence=?,translation=? WHERE id=? AND deck=? AND state=?")){
            st.setString(1,c.word());st.setString(2,c.meaning());st.setString(3,c.sentence());st.setString(4,c.translated());
            st.setLong(5,e.id());st.setString(6,c.deck());st.setString(7,e.state());
            if(st.executeUpdate()!=1)throw new IOException("Карточка уже изменилась");
        }
    }
    void review(Entry entry,int rating,Instant now)throws Exception{
        commit(plan(entry,rating,now),now);
    }
    void commit(Plan plan,Instant now)throws Exception{
        // Reuse the displayed interval (including FSRS jitter) starting at the actual click.
        var entry=plan.entry();int rating=plan.rating();
        Card card=Card.fromJson(plan.state());card.setLastReview(now);card.setDue(now.plus(plan.interval()));
        String state=card.toJson();
        try(var db=open();var st=db.prepareStatement("UPDATE cards SET state=?, due=? WHERE id=? AND state=?");
            var log=db.prepareStatement("INSERT INTO reviews(card,reviewed,grade,state) VALUES(?,?,?,?)")){
            db.setAutoCommit(false);
            try{
                st.setString(1,state);st.setLong(2,card.getDue().toEpochMilli());st.setLong(3,entry.id());st.setString(4,entry.state());
                if(st.executeUpdate()!=1)throw new IOException("Карточка уже изменилась");
                log.setLong(1,entry.id());log.setLong(2,now.toEpochMilli());log.setInt(3,rating+1);log.setString(4,state);log.executeUpdate();
                db.commit();
            }catch(Exception e){db.rollback();throw e;}
        }
    }
    static String field(String s){
        String clean=s.replace("\t"," ").replaceAll("\\R"," ");
        return clean.matches("^\\s*[=+@-].*")?"'"+clean:clean;
    }
    void export(String deck,Path dest)throws Exception{
        var rows=list(deck);
        try(var out=Files.newBufferedWriter(dest,StandardOpenOption.CREATE_NEW)){
            out.write("#separator:tab\n#html:false\n#columns:Word\tMeaning\tSentence\tTranslation\n");
            for(var entry:rows){
                var c=entry.card();
                out.write(String.join("\t",field(c.word()),field(c.meaning()),field(c.sentence()),field(c.translated()))+"\n");
            }
        }
    }
}
