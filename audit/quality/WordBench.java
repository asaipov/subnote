import java.nio.file.*;
import java.util.*;

class WordBench {
    public static void main(String[] args)throws Exception{
        try(var tx=new Translations()){
            for(var path:args)for(String row:Files.readAllLines(Path.of(path))){
                var f=row.split("\t",-1);
                var lang=VideoLanguage.valueOf(f[0]);int position=Integer.parseInt(f[2]);
                var source=f[4].split(" ");
                int from=0;
                for(int i=0;i<position;i++)from+=source[i].length()+1;
                var pick=Objects.requireNonNull(Study.select(f[4],from,from+source[position].length(),lang));
                if(!Study.key(f[3]).equals(Study.key(pick.word())))throw new AssertionError(f[1]);
                long start=System.nanoTime();
                String first=lang.lookup(pick);boolean known=!first.isBlank();
                if(!known)first=tx.get(pick.word(),Translations.OPUS,lang);
                var result=tx.contextual(pick,lang,first,known,()->true);
                String marked="";
                try{if(result.getClass().getDeclaredMethod("alignment").invoke(result)!=null)marked="1";}
                catch(NoSuchMethodException legacy){}
                System.out.println(String.join("\t",f[0],f[1],f[3],known?"1":"0",first,result.meaning(),result.sentence(),
                    Long.toString((System.nanoTime()-start)/1000000),marked));
            }
        }
    }
}
