import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.nio.charset.StandardCharsets;

// Smoothed, interpolated word trigram model. Only scores candidates emitted by ASR.
final class SpeechLanguage {
    private static final Map<String,Integer> counts=new HashMap<>();
    private static int total;
    static {
        try(var raw=SpeechLanguage.class.getResourceAsStream("/english-ngram.gz");
            var input=new BufferedReader(new InputStreamReader(new GZIPInputStream(raw),StandardCharsets.UTF_8))){
            for(String line;(line=input.readLine())!=null;){
                int tab=line.indexOf('\t');
                String key=line.substring(0,tab);
                int n=Integer.parseInt(line.substring(tab+1));
                counts.put(key,n);
                if(key.indexOf(' ')<0)total+=n;
            }
        }catch(IOException|RuntimeException ex){counts.clear();total=0;}
    }
    static int frequency(String key){return counts.getOrDefault(key,0);}
    // A high acoustic score for a prefix such as "but" can still mean
    // "buttons". Only promote words rarely continued in the English corpus.
    private static final class Boundaries {
        static final Set<String> whole=build();
        static Set<String> build(){
            Map<String,Integer> longer=new HashMap<>();
            counts.forEach((word,n)->{
                if(word.indexOf(' ')>=0)return;
                for(int i=3;i<word.length();i++){
                    String prefix=word.substring(0,i);
                    if(frequency(prefix)>=12)longer.merge(prefix,n,Integer::sum);
                }
            });
            Set<String> result=new HashSet<>();
            counts.forEach((word,n)->{
                if(n>=12&&word.length()>=3&&word.indexOf(' ')<0&&
                        longer.getOrDefault(word,0)*20<=n)result.add(word);
            });
            return Set.copyOf(result);
        }
    }
    static boolean complete(String word){return Boundaries.whole.contains(word);}
    private static double log(String a,String b,String c){
        double p=(frequency(c)+.5)/(total+counts.size()*.5+1);
        if(!b.isEmpty()){
            p=(frequency(b+" "+c)+40*p)/(frequency(b)+40.);
            if(!a.isEmpty())p=(frequency(a+" "+b+" "+c)+8*p)/(frequency(a+" "+b)+8.);
        }
        return Math.log(p);
    }
    private static double contextScore(List<String> seq,int i,int end){
        double score=0;
        for(int j=i;j<end+2;j++){
            String w=seq.get(j);
            score+=log(j<2?"":seq.get(j-2),seq.get(j-1),w)-log("","",w);
        }
        return score;
    }
    static double phraseGain(List<String> base,int i,int end,List<String> alt,int altEnd){
        return Math.max(-1,Math.min(1,.24*(contextScore(alt,i,altEnd)-contextScore(base,i,end))));
    }
    static double gain(String a,String b,String old,String alt,String next){
        if(frequency(old)==0||frequency(alt)==0)return 0;
        double before=log(a,b,old),after=log(a,b,alt);
        if(!next.isEmpty()){
            before+=log(b,old,next);
            after+=log(b,alt,next);
        }
        // The global word frequency alone must not replace a rarer word.
        double prior=log("","",alt)-log("","",old);
        return Math.max(-1,Math.min(1,(after-before-prior)*.32));
    }
    // A window of recent, stable content words. No data crosses listening sessions.
    static final class Topic {
        private record Term(String spelling,int position){}
        private final LinkedHashMap<String,Term> hits=new LinkedHashMap<>();
        private final Map<String,Integer> repeated=new HashMap<>();
        private int position;
        void add(String word,double score){
            position++;
            String key=Study.key(word);
            if(score<-.48||!Double.isFinite(score)||!key.matches("[a-z]{5,32}")
                    ||frequency(key)>70||key.matches("really|actually|basically|probably|something|everything|anything|usually|sometimes|because|people|should|would|think|about|their|going|there|could|these|which|where|other|every|thing|those|pretty|maybe|being|first|second|another|always|never|often|through|quite|exactly|different|example|right|guess|course|little|thank|thanks|doing|years|things|having|saying|talking"))return;
            Term last=hits.get(key);
            if(last!=null&&position-last.position<5)return;
            if(last==null||position-last.position>180)repeated.remove(key);
            else repeated.put(key,Math.min(5,repeated.getOrDefault(key,0)+1));
            String spelling=word.replaceAll("[^A-Za-z]","");
            if(!spelling.matches("[A-Z]{3,}|[A-Z]?[a-z]+[A-Z][a-z]+"))spelling=key;
            hits.remove(key);hits.put(key,new Term(spelling,position));
            if(hits.size()>180){
                String expired=hits.keySet().iterator().next();hits.remove(expired);repeated.remove(expired);
            }
        }
        List<String> hints(String manual){
            var excluded=new HashSet<>(Arrays.asList(manual.toLowerCase(Locale.ROOT).split(", ")));
            return hits.keySet().stream().filter(k->!excluded.contains(k)&&repeated.containsKey(k)&&position-hits.get(k).position<=120)
                .sorted(Comparator.<String>comparingInt(repeated::get).thenComparingInt(k->hits.get(k).position).reversed())
                .limit(6).map(k->hits.get(k).spelling).toList();
        }
    }
}
