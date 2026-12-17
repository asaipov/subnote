import java.util.*;

// Intervals are always relative to the capture stream, in 16 kHz samples.
// Both backends estimate token positions. Equal adjacent ticks are legal.
final class WordTimes {
    record Span(String word,long start,long end){
        Span{
            if(start<0||end<start)throw new IllegalArgumentException("Invalid audio interval");
        }
    }
    static List<Span> whisper(String text,int[] ticks,long origin,int length){
        String[] parts=text.split(" ");
        if(ticks.length!=2*parts.length || length<=0)return List.of();
        var result=new ArrayList<Span>();
        long last=0;
        for(int i=0;i<parts.length;i++){
            long a=160L*ticks[2*i],b=160L*ticks[2*i+1];
            if(a<last || b<a || a>=length)return List.of();
            result.add(new Span(parts[i],origin+a,origin+Math.min(b,length)));
            last=a;
        }
        return List.copyOf(result);
    }
    static List<Span> nemotron(Map<?,?> data,long origin,int length){
        if(!(data.get("tokens") instanceof List<?> tokens)||!(data.get("timestamps") instanceof List<?> times)
                ||tokens.size()!=times.size()||tokens.isEmpty())return List.of();
        var words=new ArrayList<Span>();
        StringBuilder word=new StringBuilder();
        long first=0,last=0;
        for(int i=0;i<tokens.size();i++){
            String token=tokens.get(i).toString();
            long t=Math.round(((Number)times.get(i)).doubleValue()*16000);
            if(t<last||t>length+16000)return List.of();
            t=Math.min(t,length);
            if(!token.isEmpty()&&Character.isWhitespace(token.charAt(0))&&!word.isEmpty()){
                words.add(new Span(word.toString(),origin+first,origin+Math.min(t,last+1280)));
                word.setLength(0);
            }
            if(word.isEmpty())first=t;
            word.append(token.strip());
            last=t;
        }
        if(!word.isEmpty())words.add(new Span(word.toString(),origin+first,origin+Math.min(length,last+1280)));
        return List.copyOf(words);
    }
    record Timed(List<Span> spans,double[] scores){}
    static Timed cleaned(String text,Map<?,?> data,long origin,int length,boolean score){
        var spans=nemotron(data,origin,length);
        if(spans.isEmpty())return new Timed(List.of(),null);
        double[] values=score?LiveCheck.scores(data,spans.size()):null;
        String raw=Objects.toString(data.get("text"),"");
        if(!text.equals(raw)&&!text.equals(Study.clean(raw))){
            // Drop stage directions in lockstep with the original token times.
            var clean=new ArrayList<Span>();
            var cue=Speech.CUE.matcher(raw);
            boolean more=cue.find();int offset=0;
            for(int i=0;i<spans.size();i++){
                var span=spans.get(i);
                int pos=raw.indexOf(span.word(),offset);
                if(pos<0)return new Timed(List.of(),null);
                offset=pos+span.word().length();
                while(more&&cue.end()<=pos)more=cue.find();
                if(more&&cue.start()<=pos&&cue.end()>=offset)continue;
                if(values!=null)values[clean.size()]=values[i];
                clean.add(span);
            }
            spans=clean;
            if(values!=null)values=Arrays.copyOf(values,clean.size());
        }
        var matched=matching(text,spans);
        return new Timed(matched,matched.isEmpty()?null:values);
    }
    static List<Span> matching(String text,List<Span> spans){
        if(spans.isEmpty())return List.of();
        String[] parts=text.split(" ");
        if(parts.length!=spans.size())return List.of();
        for(int i=0;i<parts.length;i++)if(!Study.key(parts[i]).equals(Study.key(spans.get(i).word)))return List.of();
        return spans;
    }
}
