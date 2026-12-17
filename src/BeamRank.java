import java.util.*;

// Compare surviving acoustic paths from a single beam. Only an uncommitted
// suffix with matching words on both sides may change. Never generate words.
final class BeamRank {
    private static List<String> keys(String s){
        return Arrays.stream(s.split(" ")).map(Study::key).toList();
    }
    private static boolean eligible(List<String> span){
        for(String word:span)if(!word.matches("[a-z]+")||SpeechLanguage.frequency(word)<2)return false;
        return true;
    }
    static Map<?,?> choose(Map<?,?> raw,int locked,LiveCheck counters){
        if(!(raw.get("nbest") instanceof List<?> paths) || !(raw.get("text") instanceof String text))return raw;
        counters.candidates+=paths.size();
        text=Speech.cleanHypothesis(text);
        List<String> base=keys(text);
        if(base.size()<3||locked>=base.size())return raw;
        double best=.28,second=Double.NEGATIVE_INFINITY;
        var seen=new HashSet<List<String>>();
        double[] primary=LiveCheck.scores(raw,base.size());
        Map<?,?> result=raw;
        for(Object entry:paths){
            if(!(entry instanceof Map<?,?> item)||!(item.get("gap") instanceof Number number)
                ||!(item.get("path") instanceof Map<?,?> other)||!(other.get("text") instanceof String phrase))continue;
            double gap=number.doubleValue();
            if(!Double.isFinite(gap)||gap<0||gap>1.5)continue;
            phrase=Speech.cleanHypothesis(phrase);
            var alt=keys(phrase);
            int common=Math.min(base.size(),alt.size());
            int i=0;
            while(i<common&&base.get(i).equals(alt.get(i)))i++;
            if(i<Math.max(1,locked)||i>=common||base.size()-i>8)continue;
            int k=0;
            while(k<common-i&&base.get(base.size()-k-1).equals(alt.get(alt.size()-k-1)))k++;
            int x=base.size()-k,y=alt.size()-k;
            if(k==0||x-i>2||y-i>2||!eligible(base.subList(i,x))||!eligible(alt.subList(i,y))
                ||!Revision.safe(text,phrase)||LiveCheck.scores(other,alt.size())==null)continue;
            double boost;
            if(x==i+1&&y==i+1){
                boost=SpeechLanguage.gain(i<2?"":base.get(i-2),base.get(i-1),base.get(i),alt.get(i),alt.get(y));
            }else{
                // Require stronger evidence for changing the number of words.
                if(k<2)continue;
                boost=SpeechLanguage.phraseGain(base,i,x,alt,y)-.25;
            }
            counters.comparisons++;
            // Acoustic uncertainty can break close ties. Never promote a
            // weaker token over an already confident single-word decision.
            double margin=boost-gap;
            if(primary!=null&&x==i+1&&y==i+1){
                double delta=LiveCheck.scores(other,alt.size())[i]-primary[i];
                if(primary[i]>-.15&&delta<-.35)continue;
                margin+=Math.max(-.25,Math.min(.18,delta*.15));
            }
            if(!seen.add(alt))continue;
            if(margin>best){
                if(result!=raw)second=best;
                best=margin;result=other;
            }else second=Math.max(second,margin);
        }
        if(result!=raw&&best-second<.08)return raw;
        if(result!=raw)counters.changes++;
        return result;
    }
}
