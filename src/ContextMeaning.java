import java.util.*;
import java.util.regex.Pattern;

// Source-independent. Only the target language (Russian) has morphology here.
// Glossaries propose senses. The translation of the selected utterance votes
// for one of them. A tie must not silently discard the other senses.
final class ContextMeaning {
    record Result(String meaning,List<String> choices,String sentence,WordAlignment.Match alignment){
        Result(String meaning,List<String> choices,String sentence){this(meaning,choices,sentence,null);}
    }
    static int agreement(String word,String token){
        String a=Study.key(word).replace('ё','е'),b=Study.key(token).replace('ё','е');
        if(a.isEmpty()||!a.matches("[а-я]+")||!b.matches("[а-я]+"))return 0;
        return normalizedAgreement(a,b);
    }
    private static int normalizedAgreement(String a,String b){
        if(a.equals(b))return 6;
        String left=RussianForms.lemma(a),right=RussianForms.lemma(b);
        if(left.equals(right))return 5;
        if(!a.equals(left)||!b.equals(right))return 0;
        return stem(a).equals(stem(b))?4:0;
    }
    private static final Pattern ENDING=Pattern.compile("(?:иями|ами|ями|ыми|ими|ого|его|ому|ему|ий|ый|ой|ая|яя|ое|ее|ие|ые|ую|юю|ом|ем|ам|ям|ах|ях|ов|ев|ей|ью|ет|ют|ут|ат|ят|ит|ил|ла|ли|ть|а|у|е|и|ы|я|ю|ь|й|о)$");
    private static String stem(String word){
        String base=ENDING.matcher(word).replaceFirst("");
        return base.length()<3?word:base;
    }
    private static String[] tokens(String text){
        return Study.key(text).replace('ё','е').split("[^а-я]+");
    }
    // A package can supply contiguous or separable expressions. Only
    // literal pieces containing the click match, never a word in the gap.
    static String expression(Study.Selection pick,List<String> expressions){
        if(expressions.isEmpty()||pick.word().contains(" "))return "";
        String[] parts=pick.sentence().split(" ");
        int clicked=0;
        for(int i=0;i<Math.min(pick.offset(),pick.sentence().length());i++)if(pick.sentence().charAt(i)==' ')clicked++;
        for(String row:expressions){
            int bar=row.indexOf('|');
            String[] pattern=row.substring(0,bar).split(" ");
            for(int start=0;start<=clicked&&start<parts.length;start++){
                int pos=start;
                boolean hit=false,match=true;
                for(int j=0;j<pattern.length;j++){
                    boolean gap=pattern[j].equals("…");
                    String token=pattern[gap?++j:j];
                    int last=Math.min(parts.length-1,pos+(gap?8:0));
                    while(pos<=last&&!matches(Study.key(parts[pos]),token)){
                        if(Captions.stop(parts[pos])){pos=last+1;break;}
                        pos++;
                    }
                    if(pos>last||(pos>start&&Captions.stop(parts[pos-1]))){match=false;break;}
                    if(pos==clicked)hit=true;
                    pos++;
                }
                // A separated final particle cannot start the following noun phrase.
                if(match&&hit&&(!row.substring(0,bar).contains("…")||pos==parts.length
                        ||Captions.clause(parts[pos-1])))return row.substring(bar+1);
            }
        }
        return "";
    }
    private static boolean matches(String word,String token){
        return token.endsWith("*")?word.startsWith(token.substring(0,token.length()-1)):token.equals(word);
    }
    static String mask(Study.Selection pick){
        int at=pick.offset(),n=pick.word().length();
        String s=pick.sentence();
        if(at<0||at+n>s.length()||s.length()>200||s.contains("XYZ")||
            !Study.key(s.substring(at,at+n)).equals(Study.key(pick.word())))return "";
        return s.substring(0,at)+"XYZ"+s.substring(at+n);
    }
    static String aligned(String translation,String masked){
        String[] full=translation.split(" "),probe=masked.split(" ");
        if(full.length<3||full.length!=probe.length)return "";
        String candidate="";
        for(int i=0;i<probe.length;i++){
            if(Study.key(probe[i]).equals("xyz")){
                if(!candidate.isEmpty()||!Study.key(full[i]).matches("[а-яё]{3,}"))return "";
                candidate=Study.key(full[i]);
            }else if(!Study.key(probe[i]).equals(Study.key(full[i])))return "";
        }
        return candidate;
    }
    static Result rank(Study.Selection pick,String initial,Collection<String> alternatives,String sentence){
        var choices=new LinkedHashSet<String>();
        for(String word:initial.split(",\\s+"))if(!word.isBlank())choices.add(word);
        choices.addAll(alternatives);
        return decide(pick,initial,choices,sentence);
    }
    static Result decide(Study.Selection pick,String initial,Collection<String> alternatives,String sentence){
        return decide(pick,initial,alternatives,sentence,false);
    }
    static Result decide(Study.Selection pick,String initial,Collection<String> alternatives,String sentence,boolean contextual){
        var choices=new LinkedHashSet<String>();
        for(String word:alternatives)if(!word.isBlank())choices.add(word);
        if(choices.isEmpty()&&!initial.isBlank())choices.add(initial);
        String[] target=tokens(sentence);
        boolean repeated=pick.repeated();
        int high=0;String best=initial;
        for(String sense:choices){
            String[] words=tokens(sense);
            // Isolated one-letter words are too common in Russian to locate
            // an unrelated source word. Keep them available as manual choices.
            if(words.length==0||words.length==1&&words[0].length()==1&&target.length>1)continue;
            int score=0;
            for(int i=0;i+words.length<=target.length;i++){
                int points=0,literal=0;
                for(int j=0;j<words.length;j++){
                    String w=words[j],t=target[i+j];
                    if(w.isEmpty()){points=0;break;}
                    int value=normalizedAgreement(w,t);
                    if(value==0){points=0;break;}
                    if(value==6)literal++;
                    points+=value>=5?6:value;
                }
                if(points>0){
                    // Position is only a tie-breaker, never lexical evidence.
                    int near=repeated||contextual?Math.max(0,4-(int)(5*Math.abs(pick.position()-(i+.5)/target.length))):0;
                    score=Math.max(score,10*points+near+literal);
                }
            }
            if(score>high){high=score;best=sense;}
            else if(score>0&&score==high)best=initial;
        }
        return new Result(best,List.copyOf(choices),sentence);
    }
}
