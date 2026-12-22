import java.util.*;

// All decisions happen BEFORE publication. ys_probs are token log scores,
// not calibrated probabilities of word correctness. Missing scores use agreement between successive hypotheses.
final class LiveCheck {
    boolean rank;
    int disputed=-1,disagreements,delayed;
    int comparisons,changes,candidates,published;
    // Keep a contraction or a cut-off piece private until another token or a real pause.
    static boolean openTail(String word,int blanks){
        if(blanks>=8||Captions.clause(word))return false;
        String key=Study.key(word);
        return CONTRACT.contains(key)||key.endsWith("n't")||key.equals("cannot")||word.endsWith("-")||word.endsWith("'")||word.endsWith("’")
            ||(key.length()>=3&&!SpeechLanguage.complete(key)&&!Nemotron.Publisher.EARLY.contains(key));
    }
    static boolean splitContraction(List<String> keys){
        int n=keys.size();
        if(n<2||!CONTRACT.contains(keys.get(n-2)))return false;
        return switch(keys.get(n-1)){case "n","nt","n't" -> true;default -> false;};
    }
    private List<String> previous=List.of();
    private int held=-1, since;
    private static final Set<String> CONTRACT=Set.of("can","will","do","does","did","has","had","is","was","are","were",
        "have","could","would","must","should","might","need","he","she","there","it","we","you","they","that","i");
    static double[] scores(Map<?,?> data,int count){
        if(!(data.get("tokens") instanceof List<?> ts)||!(data.get("ys_probs") instanceof List<?> ps)
                ||ts.size()!=ps.size()||ts.isEmpty())return null;
        double[] result=new double[count];
        int w=-1;
        boolean boundary=true;
        for(int i=0;i<ts.size();i++){
            if(!(ts.get(i) instanceof String t)||t.isEmpty()
                    ||!(ps.get(i) instanceof Number n)||!Double.isFinite(n.doubleValue())||n.doubleValue()>0)return null;
            // SentencePiece may emit a word separator separately. It has no
            // acoustic confidence of its own. Score the next non-blank piece.
            if(t.isBlank()){boundary=true;continue;}
            if(boundary||Character.isWhitespace(t.charAt(0)))w++;
            boundary=false;
            if(w>=count)return null;
            result[w]=Math.min(result[w],n.doubleValue());
        }
        return w==count-1?result:null;
    }
    int limit(List<String> keys,int start,int normal,int blanks,int samples,double[] score,boolean punctuated){
        return limit(keys,start,normal,blanks,samples,score,punctuated,true);
    }
    int limit(List<String> keys,int start,int normal,int blanks,int samples,double[] score,boolean punctuated,boolean english){
        int n=keys.size(),limit=normal;
        if(score!=null && n>start && score.length==n){
            if(english){
                int last=n-1;
                String k=keys.get(last);
                boolean stable=last<previous.size()&&previous.get(last).equals(k);
                // A stable high score on a subword does not prove a word boundary.
                // Only fast-track common complete forms, and leave punctuation alone.
                boolean common=Nemotron.Publisher.EARLY.contains(k);
                boolean certain=score[last]>-.15;
                boolean known=!CONTRACT.contains(k)&&k.length()>=3&&SpeechLanguage.complete(k);
                if(limit==last && certain){
                    if(common && ((blanks>=2&&stable)||(blanks>=2&&k.length()>=3&&!CONTRACT.contains(k)&&score[last]>-.02)))limit=n;
                    else if(known && blanks>=2 && (stable||score[last]>-.08))limit=n;
                }
                if(limit==n && !punctuated){
                    if(common && score[last]<=-.20 && blanks<6 && !(stable&&blanks>=4&&score[last]>-.55))limit--;
                    else if(!common && blanks>=6 && blanks<8 && !(stable&&certain&&k.length()>=3&&SpeechLanguage.frequency(k)>0))limit--;
                }
            }
        }
        if(limit>start&&blanks<8){
            // A batch can contain several new words. Bound the total wait for the
            // batch instead of starting another timer for every uncertain token.
            if(held!=start){held=start;since=samples;}
            for(int i=start;i<limit;i++){
                boolean observed=i<previous.size();
                boolean stable=observed&&previous.get(i).equals(keys.get(i));
                int wait;
                if(score!=null&&score.length==n&&Double.isFinite(score[i]))
                    wait=score[i]<-1.6?5120:score[i]<-.65&&!stable?2560:0;
                else wait=observed&&!stable&&!punctuated?2560:0;
                if(i==disputed){
                    disagreements++;
                    if(!stable&&wait<2560&&samples-since<2560){
                        delayed++;wait=2560;
                    }
                }
                if(samples-since<wait){limit=i;break;}
            }
        }
        previous=keys;
        return limit;
    }
    void reset(){previous=List.of();held=-1;disputed=-1;}
    // A shifted audio grid yields another acoustic candidate without duplicating
    // the model. Require a matching left anchor and a closed right boundary.
    record Alternate(List<WordTimes.Span> spans,double[] scores,int blanks){}
    static Alternate alternate(String json,long origin,int samples){
        if(json.isEmpty())return null;
        var data=Json.object(json);
        var spans=WordTimes.nemotron(data,origin,samples+1280);
        double[] scores=scores(data,spans.size());
        return scores==null?null:new Alternate(spans,scores,data.get("num_trailing_blanks") instanceof Number n?n.intValue():0);
    }
    private final ArrayDeque<String> recent=new ArrayDeque<>();
    void remember(List<String> keys){
        for(String key:keys){
            if(recent.size()==100)recent.removeFirst();
            recent.addLast(key);
        }
    }
    String pick(Alternate alt, List<WordTimes.Span> main, int i, double score){
        if(alt==null||i<1||main.isEmpty())return null;
        var base=main.get(i);
        String original=Study.key(base.word());
        if(!base.word().matches("[a-z]{2,}[.,?!]?")||CONTRACT.contains(original))return null;
        String left=Study.key(main.get(i-1).word());
        String earlier=i>=2?Study.key(main.get(i-2).word()):"";
        for(int j=alt.spans.size()-1;j>=1;j--){
            var other=alt.spans.get(j);
            // Correct for the shifted stream's initial 80 ms of silence.
            long diff=other.start()-base.start()-1280;
            if(diff < -3840)break;
            if(diff>3840||!left.equals(Study.key(alt.spans.get(j-1).word())))continue;
            String candidate=Study.key(other.word());
            if(!other.word().matches("[a-z]{2,}[.,?!]?")||candidate.equals(original)
                ||!Revision.safe(original,candidate)||CONTRACT.contains(candidate))continue;
            boolean familiar=recent.contains(candidate);
            boolean right=i+1<main.size()&&j+1<alt.spans.size()&&
                    Study.key(main.get(i+1).word()).equals(Study.key(alt.spans.get(j+1).word()));
            if(!rank){
                if(score<=-.65 && !recent.contains(original) && Math.abs(diff)<=1280
                    && (j+1<alt.spans.size()||alt.blanks>=6) && alt.scores[j]>-.35
                    && alt.scores[j]-score>(familiar?.50:1.55) && (familiar||right))return candidate;
                continue;
            }
            // Rank all aligned alternatives. Keep the primary if it is confident,
            // or if the second word is still open, truncated, or poorly aligned.
            String next=right?Study.key(main.get(i+1).word()):"";
            double gain=SpeechLanguage.gain(earlier,left,original,candidate,next);
            double advantage=alt.scores[j]-score+gain+(familiar?.35:0)-(recent.contains(original)?.45:0);
            comparisons++;
            if(score>-.48||alt.scores[j]<-.75||alt.scores[j]-score<.12||advantage<.94)continue;
            if(!right && (Math.abs(diff)>1280||(!familiar&&gain<.60)))continue;
            if(j+1==alt.spans.size()&&alt.blanks<6)continue;
            if(original.startsWith(candidate)||candidate.startsWith(original))continue;
            changes++;
            return candidate+base.word().substring(original.length());
        }
        return null;
    }
}
