import java.nio.file.*;
import java.sql.DriverManager;
import java.util.*;
import java.io.ByteArrayInputStream;

final class Stress {
    static void deck()throws Exception{
        var folder=Files.createTempDirectory("subnote-stress-");
        try{
            var db=new Deck(folder.resolve("scratch.sqlite"));
            db.save(new Study.Card("sample-1","значение","A sentence for a flashcard.","Предложение для карточки.","stress"),Deck.Target.LOCAL,null);
            int start=2;
            for(int count:new int[]{10000,50000,100000}){
                try(var conn=DriverManager.getConnection("jdbc:sqlite:"+db.file);var st=conn.createStatement()){
                    st.executeUpdate("""
                        WITH RECURSIVE seq(k) AS (SELECT %d UNION ALL SELECT k+1 FROM seq WHERE k<%d)
                        INSERT INTO cards(deck,word,meaning,sentence,translation,due,state,language)
                        SELECT deck,'sample-'||k,meaning,sentence,translation,due,state,language FROM cards,seq WHERE id=1
                        """.formatted(start,count));
                }
                start=count+1;
                for(int cycle=0;cycle<4;cycle++){
                    long a=System.nanoTime();
                    var first=db.first("stress");
                    long b=System.nanoTime();
                    int total=Arrays.stream(db.counts("stress",System.currentTimeMillis())).sum();
                    long c=System.nanoTime();
                    var all=db.list("stress");
                    long d=System.nanoTime();
                    if(total!=count||all.size()!=count||first.size()!=1||!first.get(0).equals(all.get(0)))
                        throw new AssertionError(count+" "+total+" "+all.size());
                    System.out.printf(Locale.ROOT,"deck\t%d\t%d\t%.2f\t%.2f\t%.2f%n",count,cycle,(b-a)/1e6,(c-b)/1e6,(d-c)/1e6);
                }
            }
        }finally{
            try(var paths=Files.list(folder)){for(var file:paths.toList())Files.delete(file);}
            Files.delete(folder);
        }
    }
    static void switches(String[] args)throws Exception{
        var files=Map.of(VideoLanguage.DE,Path.of(args[0]),VideoLanguage.KO,Path.of(args[1]));
        var cold=new EnumMap<VideoLanguage,String>(VideoLanguage.class);
        for(var lang:files.keySet())try(var n=new Nemotron(LanguageReuse.config(lang))){
            cold.put(lang,LanguageReuse.decode(n,files.get(lang)));
        }
        try(var n=new Nemotron(LanguageReuse.config(VideoLanguage.DE))){
            // The helper initially has an active stream. Switch only after its EOF.
            if(!LanguageReuse.decode(n,files.get(VideoLanguage.DE)).equals(cold.get(VideoLanguage.DE)))
                throw new AssertionError("Warmup");
            for(int i=1;i<=100;i++){
                var lang=i%2==0?VideoLanguage.DE:VideoLanguage.KO;
                long start=System.nanoTime();
                if(!n.reuse(LanguageReuse.config(lang),AudioProfile.DEFAULT))throw new AssertionError("Unexpected reload");
                long elapsed=System.nanoTime()-start;
                if(i%9==0||i==100){
                    if(!LanguageReuse.decode(n,files.get(lang)).equals(cold.get(lang)))throw new AssertionError("Stale text "+i);
                }else{
                    n.run(new ByteArrayInputStream(new byte[5120]),()->false,new Speech.Signal(),
                        new Nemotron.Publisher(false,false,e->{if(!e.words().isBlank())throw new AssertionError("Stale words");}),false);
                }
                System.out.printf(Locale.ROOT,"switch\t%d\t%s\t%.2f%n",i,lang,elapsed/1e6);
            }
        }
    }
    public static void main(String[] args)throws Exception{
        deck();
        if(args.length>0)switches(args);
    }
}
