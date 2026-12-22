import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import static java.nio.charset.StandardCharsets.UTF_8;

// Sorted rows keep the inflection tables independent of the definitions.
// Load only the language used. Avoid one map and one list per inflected form.
final class Inflections {
    private final String language;
    private volatile String[] rows;
    Inflections(String language){this.language=language;}
    private synchronized String[] load(){
        if(rows!=null)return rows;
        try(var stream=Inflections.class.getResourceAsStream("/lexicons/"+language+".forms.gz")){
            if(stream==null)return rows=new String[0];
            try(var in=new BufferedReader(new InputStreamReader(new GZIPInputStream(stream),UTF_8))){
                return rows=in.lines().toArray(String[]::new);
            }
        }catch(IOException|UncheckedIOException ex){return rows=new String[0];}
    }
    List<String> lemmas(String key){
        if(key.isBlank()||key.length()>80)return List.of();
        String[] index=rows==null?load():rows;
        String prefix=key+"\t";
        int pos=Arrays.binarySearch(index,prefix);
        if(pos>=0)return List.of();
        pos=-pos-1;
        if(pos>=index.length||!index[pos].startsWith(prefix))return List.of();
        return List.of(index[pos].substring(prefix.length()).split("\t"));
    }

    // Only the two endpoints can own the translation. A particle in the
    // middle of a clause can be a preposition introducing a noun phrase.
    List<String> separated(Study.Selection pick){
        if(!language.equals("de")||pick.word().contains(" "))return List.of();
        String[] line=pick.sentence().split(" ");
        int clicked=0;
        for(int i=0;i<Math.min(pick.offset(),pick.sentence().length());i++)
            if(pick.sentence().charAt(i)==' ')clicked++;
        if(clicked>=line.length||!Study.key(line[clicked]).equals(Study.key(pick.word())))return List.of();
        int last=clicked,begin=clicked;
        while(last+1<line.length&&!Captions.clause(line[last]))last++;
        while(begin>0&&!Captions.clause(line[begin-1]))begin--;
        if(last-clicked>16)return List.of();
        var roots=new LinkedHashSet<String>();
        for(int i=clicked==last?Math.max(begin,last-16):clicked;i<last;i++){
            if(clicked!=i&&clicked!=last)break;
            roots.addAll(lemmas(Study.key(line[i])+" "+Study.key(line[last])));
        }
        return List.copyOf(roots);
    }
}
