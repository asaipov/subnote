import java.util.*;
import java.util.function.Consumer;

// Re-read a longer stretch in the background. Keep the original line ids and
// times so that a user selecting a word never sees the live subtitle rewritten.
record Revision(float[] audio,List<Line> lines) {
    record Line(long id,String text){}
    private static final Set<String> SENSITIVE=Set.of("not","never","no","none","nothing","nobody","neither","nor","cannot","without",
        "zero","one","two","three","four","five","six","seven","eight","nine","ten","eleven","twelve","thirteen","fourteen",
        "fifteen","sixteen","seventeen","eighteen","nineteen","twenty","thirty","forty","fifty","sixty","seventy","eighty","ninety",
        "hundred","thousand","million","billion");
    private static final Set<String> NEGATIONS=Set.of("nicht","nie","niemals","niemand","nichts","kein","keine",
        "keinen","keinem","keiner","keines","ohne","안","못","아니","없다","않다");
    private static List<String> protectedWords(String text){
        return Arrays.stream(text.split(" ")).map(Study::key).filter(w->w.endsWith("n't")||SENSITIVE.contains(w)||NEGATIONS.contains(w)
            ||w.chars().anyMatch(Character::isDigit)).toList();
    }
    static boolean safe(String before,String after){
        if(after.isBlank()||before.isBlank())return false;
        int n=Speech.wordCount(before),m=Speech.wordCount(after);
        if(m*4<n*3||m>n*2+1||!protectedWords(before).equals(protectedWords(after)))return false;
        var keys=Arrays.stream(after.split(" ")).map(Study::key).toList();
        var original=before.split(" ");
        for(int i=1;i<original.length;i++){
            String w=original[i];
            if(w.matches("[A-Z][a-z]+[.,!?]?")&&!Captions.stop(original[i-1])&&!keys.contains(Study.key(w))
                    &&(i>=keys.size()||!keys.get(i).startsWith(Study.key(w))))return false;
        }
        return true;
    }
    static final class Group {
        private record Piece(Line line,float[] pcm){}
        private final ArrayDeque<Piece> pieces=new ArrayDeque<>();
        private int size,fresh;
        void add(long id,float[] pcm,String text,Consumer<Revision> submit){
            if(text.isBlank()||pcm.length==0||pcm.length>16000*24){
                flush(submit);reset();return;
            }
            if(!pieces.isEmpty()&&id!=pieces.getLast().line.id()+1)reset();
            while(size+pcm.length>16000*24)size-=pieces.removeFirst().pcm.length;
            pieces.addLast(new Piece(new Line(id,text),pcm));
            size+=pcm.length;fresh+=pcm.length;
            if(size>=16000*8 && fresh>=16000*6)flush(submit);
        }
        void reset(){pieces.clear();size=fresh=0;}
        void flush(Consumer<Revision> submit){
            if(fresh==0||pieces.size()<2||size<16000*3)return;
            var buffer=new float[size];
            int i=0;
            for(var p:pieces){System.arraycopy(p.pcm,0,buffer,i,p.pcm.length);i+=p.pcm.length;}
            fresh=0;submit.accept(new Revision(buffer,pieces.stream().map(Piece::line).toList()));
        }
    }
    // Only the background worker accesses this state. Overlapping windows often
    // disagree. Require another vote for a rewrite, or for a large deletion.
    static final class Review {
        private final Map<Long,String> accepted=new HashMap<>(), pending=new HashMap<>();
        private static String key(String text){
            return String.join(" ",Arrays.stream(text.split(" ")).map(Study::key).toList());
        }
        void apply(Revision job,String answer,Consumer<Captions.Event> sink){
            if(job.lines.isEmpty())return;
            long first=job.lines.get(0).id;
            accepted.keySet().removeIf(id->id<first);
            pending.keySet().removeIf(id->id<first);
            job.publish(answer,event->{
                var id=event.segment();
                Line original=job.lines.get((int)(id-first));
                String value=key(event.words()), prior=accepted.get(id);
                if(!safe(original.text,event.words()) || value.equals(prior)){pending.remove(id);return;}
                String initial=key(original.text);
                if(prior==null && initial.equals(value)){accepted.put(id,value);pending.remove(id);return;}
                int before=original.text.split(" ").length,after=event.words().split(" ").length;
                boolean risky=prior!=null || after<=before || after>before+2;
                if(risky && !value.equals(pending.put(id,value)))return;
                pending.remove(id);
                accepted.put(id,value);
                sink.accept(event);
            });
        }
    }
    void publish(String answer,Consumer<Captions.Event> sink){
        if(answer.isBlank()||lines.isEmpty())return;
        var original=new ArrayList<String>();int[] bounds=new int[lines.size()];
        for(int i=0;i<lines.size();i++){
            Collections.addAll(original,lines.get(i).text().split(" "));bounds[i]=original.size();
        }
        var words=answer.split(" ");int n=original.size(),m=words.length;
        if(m>n*1.45+2||m<n*.65||m>140)return;
        var a=original.stream().map(Study::key).toList();
        var b=Arrays.stream(words).map(Study::key).toList();
        int[][] cost=new int[n+1][m+1];
        for(int i=0;i<=n;i++)cost[i][0]=i;
        for(int j=0;j<=m;j++)cost[0][j]=j;
        for(int i=1;i<=n;i++)for(int j=1;j<=m;j++)
            cost[i][j]=Math.min(Math.min(cost[i-1][j],cost[i][j-1])+1,
                cost[i-1][j-1]+(a.get(i-1).equals(b.get(j-1))?0:1));
        if(cost[n][m]>n*.55)return;
        int[] mapped=new int[n+1];int i=n,j=m;
        while(i>0){
            mapped[i]=j;
            if(j>0&&cost[i][j]==cost[i-1][j-1]+(a.get(i-1).equals(b.get(j-1))?0:1)){i--;j--;}
            else if(cost[i][j]==cost[i-1][j]+1)i--;
            else j--;
        }
        int start=0;
        for(int k=0;k<lines.size();k++){
            int end=mapped[bounds[k]];
            String phrase=String.join(" ",Arrays.asList(words).subList(start,end));
            // The longer decode can skip a whole turn or the start of a
            // repeated question. Never erase a line or replace it with a fragment.
            int before=bounds[k]-(k==0?0:bounds[k-1]),after=end-start;
            boolean lostQuestion=lines.get(k).text().chars().filter(c->c=='?').count()>
                phrase.chars().filter(c->c=='?').count() && after+1<before;
            if(!lostQuestion && after>0 && after*2>=before && after<=before*2+1)
                sink.accept(new Captions.Event(lines.get(k).id(),phrase,"",true,true));
            start=end;
        }
    }
}
