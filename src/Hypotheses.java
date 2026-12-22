import java.util.*;

// All indices refer to the current recognition stream, never the translated text.
final class Hypotheses {
    // A decoder may change only the spacing of an already committed prefix.
    // Accept the new boundary only when the entire prefix matches exactly and
    // ends on a word. Never skip a partly matching next token or a repetition.
    static int aligned(List<String> past,List<String> next){
        int n=past.size();
        if(n==0)return 0;
        if(next.size()>=n&&next.subList(0,n).equals(past))return n;
        int i=0,offset=0;
        for(int j=0;j<next.size();j++){
            String current=next.get(j);
            if(current.isEmpty())break;
            for(int pos=0;pos<current.length();pos++){
                if(i==n||past.get(i).isEmpty()||current.charAt(pos)!=past.get(i).charAt(offset))
                    return Speech.Agreement.aligned(past,next);
                if(++offset==past.get(i).length()){i++;offset=0;}
            }
            if(i==n)return j+1;
        }
        return Speech.Agreement.aligned(past,next);
    }

    // Only the first disagreement after a matching left prefix is comparable.
    // Log gaps are relative beam scores, not calibrated word confidences.
    static int disputed(Map<?,?> response,List<String> primary,int from,int to){
        if(from>=to||!(response.get("nbest") instanceof List<?> paths))return -1;
        int earliest=to;
        for(Object value:paths){
            if(!(value instanceof Map<?,?> candidate)||!(candidate.get("gap") instanceof Number x)
                    ||!(candidate.get("path") instanceof Map<?,?> path)||!(path.get("text") instanceof String raw))continue;
            double gap=x.doubleValue();
            if(!Double.isFinite(gap)||gap<0||gap>Math.log(2))continue;
            String[] alternative=Speech.cleanHypothesis(raw).split(" ");
            int limit=Math.min(earliest,alternative.length);
            for(int i=0;i<limit;i++){
                String word=Study.key(alternative[i]);
                if(word.equals(primary.get(i)))continue;
                if(i>=from&&!word.isEmpty())earliest=i;
                break;
            }
        }
        return earliest==to?-1:earliest;
    }
}
