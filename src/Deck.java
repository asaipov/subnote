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
    private volatile boolean initialized;
    private static final String SCHEMA="""
        CREATE TABLE IF NOT EXISTS cards(id INTEGER PRIMARY KEY, deck TEXT, word TEXT, meaning TEXT,
        sentence TEXT, translation TEXT, due INTEGER, state TEXT, language TEXT NOT NULL DEFAULT 'und',
        occurrence INTEGER NOT NULL DEFAULT 0, UNIQUE(deck,language,word,sentence,occurrence))""";
    private static boolean column(Statement st,String table,String name)throws SQLException{
        try(var r=st.executeQuery("PRAGMA table_info("+table+")")){
            while(r.next())if(name.equals(r.getString("name")))return true;
            return false;
        }
    }
    private synchronized void initialize(Connection db)throws SQLException{
        if(initialized)return;
        db.setAutoCommit(false);
        try(var st=db.createStatement()){
            st.execute("CREATE TABLE IF NOT EXISTS delivery(card INTEGER PRIMARY KEY,language TEXT,token TEXT,note INTEGER)");
            if(!column(st,"delivery","remote")){
                st.execute("ALTER TABLE delivery ADD COLUMN remote INTEGER");
                st.execute("ALTER TABLE delivery ADD COLUMN synced TEXT NOT NULL DEFAULT ''");
                st.execute("ALTER TABLE delivery ADD COLUMN manual INTEGER NOT NULL DEFAULT 0");
                st.execute("UPDATE delivery SET remote=note");
            }
            st.execute(SCHEMA);
            if(!column(st,"cards","language")){
                st.execute("ALTER TABLE cards RENAME TO cards_legacy");
                st.execute(SCHEMA);
                // Old records do not identify which occurrence was selected. Preserve them as slot zero.
                st.execute("""
                    INSERT INTO cards(id,deck,word,meaning,sentence,translation,due,state,language)
                    SELECT c.id,c.deck,c.word,c.meaning,c.sentence,c.translation,c.due,c.state,
                        COALESCE(d.language,'und') FROM cards_legacy c LEFT JOIN delivery d ON d.card=c.id""");
                try(var update=db.prepareStatement("UPDATE cards SET language=? WHERE language='und' AND deck=?")){
                    for(var lang:VideoLanguage.values()){
                        update.setString(1,lang.name());update.setString(2,lang.deck);update.executeUpdate();
                    }
                }
                st.execute("DROP TABLE cards_legacy");
            }
            if(!column(st,"cards","meaningLocked"))st.execute("ALTER TABLE cards ADD COLUMN meaningLocked INTEGER NOT NULL DEFAULT 0");
            if(!column(st,"cards","pendingContext"))st.execute("ALTER TABLE cards ADD COLUMN pendingContext TEXT");
            st.execute("CREATE INDEX IF NOT EXISTS cards_due ON cards(deck,due,id)");
            st.execute("CREATE TABLE IF NOT EXISTS edits(card INTEGER PRIMARY KEY)");
            st.execute("CREATE TABLE IF NOT EXISTS reviews(id INTEGER PRIMARY KEY, card INTEGER, reviewed INTEGER, grade INTEGER, state TEXT)");
            db.commit();
        }catch(SQLException ex){db.rollback();throw ex;}
        finally{db.setAutoCommit(true);}
        initialized=true;
    }
    private Connection open()throws Exception{
        Files.createDirectories(file.toAbsolutePath().getParent());
        var db=DriverManager.getConnection("jdbc:sqlite:"+file);
        try(var st=db.createStatement()){
            st.execute("PRAGMA busy_timeout=3000");
            if(!initialized)initialize(db);
        }catch(Exception e){db.close();throw e;}
        return db;
    }
    void save(Study.Card card,Target target,Study.Rpc rpc)throws Exception{save(card,target,rpc,VideoLanguage.EN);}
    void save(Study.Card card,Target target,Study.Rpc rpc,VideoLanguage lang)throws Exception{
        save(card,target,rpc,lang,false);
    }
    void save(Study.Card card,Target target,Study.Rpc rpc,VideoLanguage lang,boolean manual)throws Exception{
        save(card,target,rpc,lang,manual,null);
    }
    // A provisional local row is durable before the editor closes. A later manual
    // edit or duplicate save revokes this request's permission to enrich it.
    java.util.concurrent.CompletableFuture<Void> save(Study.Card card,Target target,Study.Rpc rpc,
            VideoLanguage lang,boolean manual,java.util.concurrent.CompletableFuture<ContextMeaning.Result> pending)throws Exception{
        if(card.word().isBlank()||card.meaning().isBlank()||card.deck().isBlank())throw new IOException("Заполните карточку");
        long id=0;
        String token=UUID.randomUUID().toString();
        if(target!=Target.ANKI){
            boolean locked;
            try(var db=open()){
                db.setAutoCommit(false);
                try(var st=db.prepareStatement("""
                    INSERT INTO cards(deck,word,meaning,sentence,translation,due,state,language,occurrence,pendingContext,meaningLocked) VALUES(?,?,?,?,?,?,?,?,?,?,?)
                    ON CONFLICT(deck,language,word,sentence,occurrence) DO UPDATE SET
                    pendingContext=CASE
                        WHEN excluded.meaningLocked OR cards.pendingContext IS NOT NULL AND
                            (excluded.pendingContext IS NOT NULL OR excluded.translation<>'') THEN excluded.pendingContext
                        ELSE cards.pendingContext END,
                    meaningLocked=MAX(cards.meaningLocked,excluded.meaningLocked),
                    meaning=CASE WHEN excluded.meaningLocked OR
                        (cards.pendingContext IS NOT NULL AND NOT cards.meaningLocked AND
                         excluded.pendingContext IS NULL AND excluded.translation<>'')
                        THEN excluded.meaning ELSE cards.meaning END,
                    translation=CASE WHEN cards.translation='' AND NOT EXISTS(SELECT 1 FROM edits WHERE card=cards.id)
                                     THEN excluded.translation ELSE cards.translation END
                    RETURNING id,meaning,translation,meaningLocked""")){
                    st.setString(1,card.deck());st.setString(2,card.word());st.setString(3,card.meaning());
                    st.setString(4,card.sentence());st.setString(5,card.translated());
                    st.setLong(6,System.currentTimeMillis());st.setString(7,Card.builder().build().toJson());
                    st.setString(8,lang.name());st.setInt(9,card.occurrence());
                    st.setString(10,pending==null?null:token);st.setBoolean(11,manual);
                    try(var row=st.executeQuery()){
                        if(!row.next())throw new IOException("Карточка не сохранена");
                        id=row.getLong(1);locked=row.getBoolean(4);
                        card=card.withText(row.getString(2),row.getString(3));
                    }
                    if(target==Target.BOTH)try(var q=db.prepareStatement("INSERT INTO delivery(card,language,token,manual) VALUES(?,?,?,?) ON CONFLICT(card) DO UPDATE SET token=excluded.token,manual=excluded.manual,note=NULL")){
                        q.setLong(1,id);q.setString(2,lang.name());q.setString(3,token);q.setBoolean(4,locked);q.executeUpdate();
                    }
                    db.commit();
                }catch(Exception e){db.rollback();throw e;}
            }
        }
        if(pending!=null&&target!=Target.ANKI){
            long saved=id;
            return pending.copy().orTimeout(15,java.util.concurrent.TimeUnit.SECONDS).handleAsync((answer,error)->{
                try{
                    if(error!=null){
                        if(isPending(saved,token))throw new java.util.concurrent.CompletionException(error);
                        return null;
                    }
                    enrich(saved,token,answer);
                    if(target==Target.BOTH)deliver(saved,token,rpc);
                }catch(Exception failure){throw new java.util.concurrent.CompletionException(failure);}
                return null;
            },Media.work);
        }
        if(target!=Target.LOCAL)try{
            if(target==Target.BOTH)deliver(id,token,rpc);
            else Study.save(card,rpc,lang,0,"",manual);
        }catch(Exception ex){throw new IOException((target==Target.BOTH?"В Subnote сохранено. Отправка в очереди. ":"")+"Anki · "+(ex instanceof java.net.ConnectException?"запустите Anki с AnkiConnect":ex.getMessage()),ex);}
        return java.util.concurrent.CompletableFuture.completedFuture(null);
    }
    private synchronized void enrich(long id,String token,ContextMeaning.Result result)throws Exception{
        try(var db=open();var update=db.prepareStatement("""
                UPDATE cards SET pendingContext=NULL,
                    meaning=CASE WHEN ? AND NOT meaningLocked THEN ? ELSE meaning END,
                    translation=CASE WHEN translation='' THEN ? ELSE translation END
                WHERE id=? AND pendingContext=?""")){
            db.setAutoCommit(false);
            update.setBoolean(1,!result.meaning().isBlank());update.setString(2,result.meaning());
            update.setString(3,result.sentence());update.setLong(4,id);update.setString(5,token);
            if(update.executeUpdate()>0)try(var mark=db.prepareStatement("UPDATE delivery SET note=NULL WHERE card=? AND token=?")){
                mark.setLong(1,id);mark.setString(2,token);mark.executeUpdate();
            }
            db.commit();
        }
    }
    // Never hold a SQLite connection during a network operation.
    private synchronized void deliver(long id,String token,Study.Rpc rpc)throws Exception{
        Study.Card value;
        VideoLanguage lang;
        long remote;
        String synced;
        boolean manual;
        try(var db=open();var st=db.prepareStatement("""
                SELECT cards.*,delivery.remote,delivery.synced,delivery.manual FROM cards JOIN delivery
                ON cards.id=delivery.card WHERE cards.id=? AND token=? AND note IS NULL AND cards.pendingContext IS NULL""")){
            st.setLong(1,id);st.setString(2,token);
            try(var r=st.executeQuery()){
                if(!r.next())return;
                value=entry(r).card();lang=VideoLanguage.valueOf(r.getString("language"));
                remote=r.getLong("remote");synced=r.getString("synced");manual=r.getBoolean("manual");
            }
        }
        long note=Study.save(value,rpc,lang,remote,synced,manual);
        try(var db=open();var st=db.prepareStatement("""
              UPDATE delivery SET remote=?,synced=?,note=CASE WHEN token=? THEN ? ELSE NULL END WHERE card=?""")){
            st.setLong(1,note);st.setString(2,Study.snapshot(value));st.setString(3,token);
            st.setLong(4,note);st.setLong(5,id);st.executeUpdate();
        }
    }
    private boolean isPending(long id,String token)throws Exception{
        try(var db=open();var st=db.prepareStatement("SELECT 1 FROM cards WHERE id=? AND pendingContext=?")){
            st.setLong(1,id);st.setString(2,token);
            try(var row=st.executeQuery()){return row.next();}
        }
    }
    int unfinished()throws Exception{
        try(var db=open();var st=db.createStatement();var row=st.executeQuery("SELECT count(*) FROM cards WHERE pendingContext IS NOT NULL")){
            return row.getInt(1);
        }
    }
    // Snapshot the work without keeping SQLite open during model inference.
    void retryContexts(Translations tx)throws Exception{
        record Job(long id,Study.Card card,VideoLanguage lang,String token){}
        var jobs=new ArrayList<Job>();
        try(var db=open();var st=db.createStatement();var rows=st.executeQuery("SELECT * FROM cards WHERE pendingContext IS NOT NULL ORDER BY id")){
            while(rows.next())jobs.add(new Job(rows.getLong("id"),entry(rows).card(),
                VideoLanguage.valueOf(rows.getString("language")),rows.getString("pendingContext")));
        }
        Exception first=null;
        for(var job:jobs)try{
            if(!isPending(job.id,job.token))continue;
            var c=job.card;
            Study.Selection pick=c.selection();
            var lang=job.lang;
            String value=lang.lookup(pick);
            boolean known=!value.isBlank();
            if(!known)value=tx.get(c.word(),Translations.OPUS,lang);
            var result=Study.key(pick.word()).equals(Study.key(pick.sentence()))||pick.sentence().isBlank()
                ?ContextMeaning.decide(pick,value,lang.alternatives(pick),"")
                :tx.contextual(pick,lang,value,known,()->true);
            enrich(job.id,job.token,result);
        }catch(Exception e){if(first==null)first=e;}
        if(first!=null)throw first;
    }
    int pending()throws Exception{
        try(var db=open();var st=db.createStatement();var row=st.executeQuery("SELECT count(*) FROM delivery WHERE note IS NULL")){
            return row.getInt(1);
        }
    }
    void retry(Study.Rpc rpc)throws Exception{
        record Job(long id,String token){}
        var jobs=new ArrayList<Job>();
        try(var db=open();var st=db.createStatement();var r=st.executeQuery("SELECT card,token FROM delivery WHERE note IS NULL ORDER BY card")){
            while(r.next())jobs.add(new Job(r.getLong(1),r.getString(2)));
        }
        Exception first=null;
        for(var job:jobs)try{deliver(job.id,job.token,rpc);}
        catch(Exception ex){
            if(first==null)first=ex;
            if(ex instanceof java.net.ConnectException||ex instanceof java.net.SocketTimeoutException)break;
        }
        if(first!=null)throw first;
    }
    private static Entry entry(ResultSet r)throws SQLException{
        return new Entry(r.getLong("id"),new Study.Card(r.getString("word"),r.getString("meaning"),r.getString("sentence"),r.getString("translation"),r.getString("deck"),r.getInt("occurrence")),r.getLong("due"),r.getString("state"));
    }
    Map<String,int[]> counts(long now)throws Exception{
        var all=new LinkedHashMap<String,int[]>();
        try(var db=open();var st=db.prepareStatement("""
            SELECT deck, CASE WHEN due>? THEN -1 WHEN json_extract(state,'$.lastReview') IS NULL THEN 0
            WHEN json_extract(state,'$.state')='REVIEW' THEN 2 ELSE 1 END AS stage, count(*)
            FROM cards GROUP BY deck,stage ORDER BY deck COLLATE NOCASE""")){
            st.setLong(1,now);
            try(var r=st.executeQuery()){while(r.next()){
                int[] counts=all.computeIfAbsent(r.getString(1),key->new int[3]);
                if(r.getInt(2)>=0)counts[r.getInt(2)]=r.getInt(3);
            }}
        }
        return all;
    }
    int[] counts(String name,long now)throws Exception{
        int[] counts=new int[3];
        try(var db=open();var st=db.prepareStatement("""
            SELECT CASE WHEN json_extract(state,'$.lastReview') IS NULL THEN 0
            WHEN json_extract(state,'$.state')='REVIEW' THEN 2 ELSE 1 END AS stage,count(*)
            FROM cards WHERE deck=? AND due<=? GROUP BY stage""")){
            st.setString(1,name);st.setLong(2,now);
            try(var r=st.executeQuery()){while(r.next())counts[r.getInt(1)]=r.getInt(2);}
        }
        return counts;
    }
    List<Entry> first(String deck)throws Exception{return list(deck," LIMIT 1");}
    List<Entry> list(String deck)throws Exception{return list(deck,"");}
    private List<Entry> list(String deck,String suffix)throws Exception{
        var entries=new ArrayList<Entry>();
        try(var db=open();var st=db.prepareStatement("SELECT * FROM cards WHERE deck=? ORDER BY due,id"+suffix)){
            st.setString(1,deck);
            try(var r=st.executeQuery()){
                while(r.next())entries.add(entry(r));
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
        try(var db=open();var st=db.prepareStatement("UPDATE cards SET pendingContext=NULL,meaningLocked=1,word=?,meaning=?,sentence=?,translation=? WHERE id=? AND deck=? AND state=? AND word=? AND meaning=? AND sentence=? AND translation=?")){
            db.setAutoCommit(false);
            st.setString(1,c.word());st.setString(2,c.meaning());st.setString(3,c.sentence());st.setString(4,c.translated());
            st.setLong(5,e.id());st.setString(6,c.deck());st.setString(7,e.state());
            st.setString(8,e.card().word());st.setString(9,e.card().meaning());st.setString(10,e.card().sentence());st.setString(11,e.card().translated());
            if(st.executeUpdate()!=1)throw new IOException("Карточка уже изменилась");
            try(var mark=db.prepareStatement("UPDATE delivery SET token=?,note=NULL,manual=1 WHERE card=?")){
                mark.setString(1,UUID.randomUUID().toString());mark.setLong(2,e.id());mark.executeUpdate();
            }
            if(!c.translated().equals(e.card().translated()))try(var lock=db.prepareStatement("INSERT OR IGNORE INTO edits VALUES(?)")){
                lock.setLong(1,e.id());lock.executeUpdate();
            }
            db.commit();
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
