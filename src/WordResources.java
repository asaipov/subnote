import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Optional language data. A stripped form is accepted only if it exists. */
final class WordResources {
    final Map<String,String> glossary;
    private final String language;
    final Inflections forms;
    private final List<String> particles, verbEndings;
    private volatile Map<String,List<String>> senses;
    WordResources(String language,Map<String,String> glossary,List<String> particles,List<String> verbEndings){
        this.language=language;this.forms=new Inflections(language);this.glossary=glossary;
        this.particles=List.copyOf(particles);this.verbEndings=List.copyOf(verbEndings);
    }
    private synchronized Map<String,List<String>> load(){
        if(senses!=null)return senses;
        var index=new HashMap<String,List<String>>();
        try(var bytes=WordResources.class.getResourceAsStream("/lexicons/"+language+".tsv.gz")){
            if(bytes==null)return senses=Map.of();
            try(var in=new BufferedReader(new InputStreamReader(new GZIPInputStream(bytes),UTF_8))){
                for(String line;(line=in.readLine())!=null;){
                    var row=line.split("\t");
                    if(row.length>=2)index.put(row[0],List.of(row).subList(1,row.length));
                }
            }
        }catch(IOException e){return senses=Map.of();}
        return senses=Map.copyOf(index);
    }
    String defaultGloss(String key){
        if(glossary.containsKey(key))return glossary.get(key);
        for(String suffix:particles)if(key.endsWith(suffix)){
            var hint=glossary.get(key.substring(0,key.length()-suffix.length()));
            if(hint!=null)return hint;
        }
        return "";
    }
    private Map<String,List<String>> index(){return senses==null?load():senses;}
    private void expand(Set<String> result,String key){
        var curated=glossary.get(key);
        if(curated!=null)Collections.addAll(result,curated.split(", "));
        result.addAll(index().getOrDefault(key,List.of()));
    }
    List<String> separated(Study.Selection pick){
        var found=new LinkedHashSet<String>();
        for(String root:forms.separated(pick))expand(found,root);
        return List.copyOf(found);
    }
    private void addForm(Set<String> found,String word){
        expand(found,word);
        for(String root:forms.lemmas(word))expand(found,root);
    }
    List<String> lookup(String key){
        var result=new LinkedHashSet<String>();
        addForm(result,key);
        if(particles.isEmpty()||key.contains(" ")||key.length()>64)return List.copyOf(result);
        // Keep exact forms first. Handle stacked plural/topic/case markers
        // without recursively stripping syllables from an arbitrary stem.
        for(String suffix:particles)if(key.endsWith(suffix)&&key.length()>suffix.length()){
            String base=key.substring(0,key.length()-suffix.length());
            addForm(result,base);
            if(base.length()>1&&base.endsWith("들"))addForm(result,base.substring(0,base.length()-1));
        }
        if(result.isEmpty())for(String ending:verbEndings)if(key.endsWith(ending)&&key.length()>ending.length()){
            expand(result,key.substring(0,key.length()-ending.length())+"다");
        }
        return List.copyOf(result);
    }

    private String part(String key){
        if(key.length()<3)return "";
        if(index().containsKey(key)||glossary.containsKey(key))return key;
        var roots=forms.lemmas(key);
        return roots.size()==1?roots.get(0):"";
    }
    // A plausible split is a hint, not a Russian translation. Do not silently
    // replace a compound with its head or concatenate two independent glosses.
    List<String> compound(String key){
        if(!language.equals("de")||key.length()<6||key.length()>48||
                !key.codePoints().allMatch(Character::isLetter)||!part(key).isEmpty())return List.of();
        var candidates=new LinkedHashSet<List<String>>();
        for(int i=3;i<=key.length()-3;i++){
            String head=part(key.substring(i));
            if(head.isEmpty())continue;
            String modifier=key.substring(0,i);
            for(String connector:List.of("","s","es","n","en","er")){
                if(!modifier.endsWith(connector))continue;
                String first=part(modifier.substring(0,modifier.length()-connector.length()));
                if(first.isEmpty())continue;
                candidates.add(List.of(first,head));break;
            }
            if(candidates.size()>1)return List.of();
        }
        return candidates.isEmpty()?List.of():candidates.iterator().next();
    }
}
