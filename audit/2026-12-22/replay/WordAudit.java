import java.nio.file.*;
import java.util.*;
public class WordAudit {
    static int calls;
    static String mask;
    static long maskMs;
    static long clock(){return System.nanoTime()/1000000;}
    static void run(Translations tx,VideoLanguage lang,String id,Study.Selection pick)throws Exception{
        calls=0;mask="";maskMs=0;
        var start=clock();
        String answer=lang.lookup(pick);boolean known=!answer.isBlank();
        if(!known)answer=tx.get(pick.word(),Translations.OPUS,lang);
        long first=clock()-start;
        var result=tx.contextual(pick,lang,answer,known,()->true);
        long total=clock()-start;
        String anchor=ContextMeaning.aligned(result.sentence(),mask);
        System.out.println(String.join("\t",lang.name(),id,pick.word(),known?"D":"M",""+calls,""+first,""+total,""+maskMs,answer,result.meaning(),anchor,result.sentence(),pick.sentence(),mask));
    }
    public static void main(String[] args)throws Exception{
        var root=Path.of(args[0]);
        Random rand=new Random(640931);
        for(var lang:VideoLanguage.values()){
            try(var op=new Opus();var tx=new Translations(q->q,q->q,(l,s)->{
                    calls++;long start=clock();String out=op.request(l,LanguagePacks.translation(l),s);
                    if(s.contains("XYZ")){mask=out;maskMs=clock()-start;}
                    return out;
                })){
                // Optional, unscored examples. No word, language or expected answer is hardcoded.
                if (args.length > 1) {
                    var lines = Files.readAllLines(Path.of(args[1]));
                    for (String row : lines.subList(1, lines.size())) {
                        String[] cols = row.split("\\t", 4);
                        if (!cols[0].equals(lang.name())) continue;
                        var pick = Study.select(cols[3], Integer.parseInt(cols[1]),
                                Integer.parseInt(cols[2]), lang);
                        if (pick == null) throw new IllegalArgumentException(row);
                        run(tx, lang, "case", pick);
                    }
                }
                var seen=new HashSet<String>();
                for(String row:Files.readAllLines(root.resolve(lang.code+".ref"))){
                    String[] f=row.split("\t");String line=Study.clean(f[3]);
                    if(line.length()>200)continue;
                    var words=new ArrayList<Study.Selection>();int pos=0;
                    for(String word:line.split(" ")){
                        var pick=Study.select(line,pos,pos+word.length(),lang);
                        if(pick!=null&&pick.word().length()>=3&&pick.word().codePoints().allMatch(Character::isLetter)&&!seen.contains(pick.word())&&lang.lookup(pick).isBlank())words.add(pick);
                        pos+=word.length()+1;
                    }
                    if(words.isEmpty())continue;
                    var pick=words.get(rand.nextInt(words.size()));seen.add(pick.word());run(tx,lang,f[1],pick);
                }
            }
        }
    }
}
