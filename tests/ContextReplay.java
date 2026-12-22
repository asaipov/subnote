import java.nio.file.*;
import java.util.*;

// Same selection and translation path as the click handler. Text-only
// regression cases, intentionally separate from audio recognition scores.
public final class ContextReplay {
    public static void main(String[] args)throws Exception{
        int cases=0,changed=0;
        var rows=Files.readAllLines(Path.of(args[0]));
        try(var tx=new Translations()){
            for(String row:rows.subList(1,rows.size())){
                var fields=row.split("\t",-1);
                var lang=VideoLanguage.valueOf(fields[0]);
                int from=fields[2].indexOf(fields[1]);
                if(from<0)throw new IllegalArgumentException(row);
                var pick=Study.select(fields[2],from,from+fields[1].length(),lang);
                var first=lang.lookup(pick);
                boolean known=!first.isBlank();
                if(!known)first=tx.get(pick.word(),Translations.OPUS,lang);
                var result=tx.contextual(pick,lang,first,known,()->true);
                cases++;
                if(!fields[4].equals(result.meaning())||!fields[5].equals(result.sentence())){
                    System.out.println(lang+" "+pick+" "+result);
                    changed++;
                }
            }
        }
        System.out.printf("Context replay: %d cases, %d changed outputs%n",cases,changed);
        if(cases==0||changed>0)throw new AssertionError("Recheck changed translations");
    }
}
