import java.util.*;
import java.util.function.*;

// All times are monotonic milliseconds. No dependency on Swing or on the recognizer.
final class Captions {
    enum Mode {
        INSTANT("Instant · ранний показ"), BALANCED("Balanced · стабильные слова"), CINEMA("Cinema · целые фразы");
        final String label;
        Mode(String label){this.label=label;}
        public String toString(){return label;}
    }
    enum Engine {
        SMALL("Whisper · small.en",Model.SMALL),
        NEMOTRON("Nemotron · потоковое распознавание",null);
        final Model.Asset asset;
        final String label;
        Engine(String label,Model.Asset asset){this.label=label;this.asset=asset;}
        static Engine restore(String name){
            // Retired profiles migrate to the bundled recognizer. Standalone
            // source builds without the native module can still use full small.en.
            if(!Nemotron.available()&&!java.nio.file.Files.isDirectory(Nemotron.folder()))return SMALL;
            return "SMALL".equals(name)&&Model.SMALL.available()?SMALL:NEMOTRON;
        }
        public String toString(){return label;}
    }
    record Event(long segment,String words,String tail,boolean end,boolean revision,long sample,List<WordTimes.Span> spans){
        Event{spans=List.copyOf(spans);}
        Event(long segment,String words,String tail,boolean end,boolean revision,long sample){
            this(segment,words,tail,end,revision,sample,List.of());
        }
        Event(long segment,String words,String tail,boolean end,boolean revision){
            this(segment,words,tail,end,revision,-1);
        }
        static Event text(long id,String confirmed,String draft,boolean end){
            return new Event(id,confirmed,draft,end,false);
        }
    }
    record Page(String body,String tail){}
    private Mode mode;
    private final Predicate<String> fits;
    private final Consumer<Page> sink;
    private final LinkedHashMap<Long,String> history=new LinkedHashMap<>();
    private final Map<Long,List<WordTimes.Span>> timing=new HashMap<>();
    List<WordTimes.Span> times(long id){return timing.getOrDefault(id,List.of());}
    AudioStats stats=new AudioStats();
    private static final class Token {
        final long id,sent,sound;
        final int index;
        String word;
        boolean painted,held;
        Token(long id,int index,String word,long sent,long sound,boolean held){
            this.id=id;this.index=index;this.word=word;this.sent=sent;this.sound=sound;this.held=held;
        }
    }
    private static final class Line extends ArrayList<Token>{
        String text(){var s=new StringJoiner(" ");for(var t:this)s.add(t.word);return s.toString();}
        int unseen(){int n=0;for(var t:this)if(!t.painted)n++;return n;}
    }
    private final ArrayDeque<Line> pages=new ArrayDeque<>();
    private Line pending=new Line(),body=new Line();
    private String draft="";
    private BooleanSupplier reading=()->false;
    private boolean track,redraw,onHold;
    void trackPaint(BooleanSupplier hold){track=true;reading=hold;}
    void mode(Mode next,long now){flush(now);mode=next;draft="";boundary=true;}
    void catchUp(long now){
        flush(now);
        while(pages.size()>1)stats.skippedWords+=pages.removeFirst().size();
        if(!pages.isEmpty())replace(pages.removeFirst(),now);
        tick(now);
    }
    void seek(){
        stats.seekDiscarded+=body.unseen()+pending.size();
        for(var line:pages)stats.seekDiscarded+=line.size();
        body=new Line();pages.clear();pending=new Line();draft="";last=new Page("","");boundary=true;
        sink.accept(last);
    }
    void end(){
        stats.skippedWords+=body.unseen()+pending.size();
        for(var line:pages)stats.skippedWords+=line.size();
    }
    void painted(String value,long now,java.util.function.BiPredicate<Integer,Integer> visible){
        if(reading.getAsBoolean()||body.isEmpty())return;
        String expected=body.text();
        if(!value.equals(expected)&&!value.startsWith(expected+" "))return;
        int offset=0;
        for(var token:body){
            int end=offset+token.word.length();
            if(!token.painted&&visible.test(offset,end)){
                token.painted=true;stats.paint(token.sent,token.sound,now,token.held);
                lastWord=now;
            }
            offset=end+1;
        }
    }
    private void correct(Line line,long id,String[] words){
        for(var token:line)if(!token.painted&&token.id==id&&token.index<words.length){
            String old=token.word;
            token.word=words[token.index];
            if(!fits.test(line.text()))token.word=old;
        }
    }
    private Page last=new Page("","");
    private long started,visibleSince,lastChange=-10000,lastWord=-10000;
    private boolean boundary;
    Captions(Mode mode,Predicate<String> fits,Consumer<Page> sink){
        this.mode=mode;this.fits=fits;this.sink=sink;
    }
    static String join(String s,String w){return s.isEmpty()?w:w.isEmpty()?s:s+" "+w;}
    static boolean stop(String word){
        String last=word.substring(word.lastIndexOf(' ')+1);
        if(last.matches("(?i)(mr|mrs|ms|dr|prof|sr|jr|st|vs|e[.]g|i[.]e)[.]|([A-Z][.])+"))return false;
        return word.matches(".*[.?!…][’'”)]*$");}
    static boolean clause(String word){return stop(word)||word.matches(".*[,;:]$");}
    List<Long> ids(){return List.copyOf(history.keySet());}
    String line(long id){return history.getOrDefault(id,"");}
    private record Growth(int index,String before,String after){}
    private final Map<Long,Set<Growth>> completed=new HashMap<>();
    record Anchor(long id,int index,int count,String selected,String prefix){}
    Anchor locate(String shown,int start,int end){
        String visible=body.text();
        if(!shown.equals(visible)&&!(shown.startsWith(visible+" ")&&end<=visible.length()))return null;
        int offset=0;
        Token first=null,last=null;
        for(var t:body){
            if(offset<end&&offset+t.word.length()>start){
                if(first==null)first=t;
                last=t;
            }
            offset+=t.word.length()+1;
        }
        if(first==null||last.id!=first.id)return null;
        var selected=new StringJoiner(" ");
        var prefix=new StringJoiner(" ");
        for(var t:body)if(t.id==first.id){
            if(t.index<first.index)prefix.add(t.word);
            else if(t.index<=last.index)selected.add(t.word);
        }
        return new Anchor(first.id,first.index,last.index-first.index+1,selected.toString(),prefix.toString());
    }
    Study.Selection selection(Anchor anchor,VideoLanguage language){
        String line=line(anchor.id());String[] words=line.split(" ");
        if(anchor.index()+anchor.count()>words.length)return null;
        String[] clicked=anchor.selected().split(" ");
        String[] before=anchor.prefix().isEmpty()?new String[0]:anchor.prefix().split(" ");
        for(int i=0;i<before.length;i++)
            if(!Study.key(before[i]).equals(Study.key(words[anchor.index()-before.length+i])))return null;
        for(int i=0;i<clicked.length;i++){
            String old=Study.key(clicked[i]),candidate=Study.key(words[anchor.index()+i]);
            if(old.equals(candidate))continue;
            if(old.isEmpty()||!candidate.startsWith(old)||!completed.getOrDefault(anchor.id(),Set.of())
                    .contains(new Growth(anchor.index()+i,old,candidate)))return null;
        }
        int start=0;
        for(int i=0;i<anchor.index();i++)start+=words[i].length()+1;
        int end=start;
        for(int i=0;i<anchor.count();i++)end+=words[anchor.index()+i].length()+1;
        return Study.select(line,start,end-1,language);
    }
    String transcript(){return String.join("\n",history.values());}
    void accept(Event event,long now){accept(event,now,now);}
    void accept(Event event,long now,long sent){
        String words=Study.clean(event.words);
        if(event.revision){
            if(Revision.safe(history.getOrDefault(event.segment,""),words)){
                String old=history.replace(event.segment,words);
                completed.remove(event.segment);
                if(Speech.wordCount(old)==Speech.wordCount(words)){
                    String[] parts=words.split(" ");
                    String[] original=old.split(" ");
                    var confirmed=new HashSet<Growth>();
                    for(int i=0;i<original.length;i++){
                        String a=Study.key(original[i]),b=Study.key(parts[i]);
                        if(a.isEmpty()||a.equals(b)||!b.startsWith(a))continue;
                        // A shared prefix alone cannot establish that an interior
                        // token grew. Require overlapping audio at that position.
                        if(i+1<parts.length){
                            var earlier=times(event.segment);
                            if(earlier.size()!=parts.length||event.spans.size()!=parts.length)continue;
                            var src=earlier.get(i);var dst=event.spans.get(i);
                            if(src.start()>=dst.end()||src.end()<=dst.start())continue;
                        }
                        confirmed.add(new Growth(i,a,b));
                    }
                    if(!confirmed.isEmpty())completed.put(event.segment,confirmed);
                    correct(pending,event.segment,parts);
                    for(var line:pages)correct(line,event.segment,parts);
                    if(track)correct(body,event.segment,parts);
                }
                var spans=WordTimes.matching(words,event.spans.isEmpty()?times(event.segment):event.spans);
                if(spans.isEmpty())timing.remove(event.segment);else timing.put(event.segment,spans);
            }
            return;
        }
        int index=Speech.wordCount(history.getOrDefault(event.segment,""));
        if(!words.isEmpty()){
            history.merge(event.segment,words,Captions::join);
            if(!event.spans.isEmpty()){
                var merged=new ArrayList<>(times(event.segment));merged.addAll(event.spans);
                var spans=WordTimes.matching(history.get(event.segment),merged);
                if(!spans.isEmpty())timing.put(event.segment,List.copyOf(spans));
                else timing.remove(event.segment);
            }
        }
        draft=mode==Mode.INSTANT && !event.end ? Study.clean(event.tail):"";
        if(!words.isEmpty()){
            var batch=new Line();
            int i=0;
            for(String word:words.split(" ")){
                long sound=i<event.spans.size()?stats.estimate(event.spans.get(i).end()):-1;
                batch.add(new Token(event.segment,index+i++,word,sent,sound,reading.getAsBoolean()));
                stats.confirmed++;
            }
            if(mode==Mode.CINEMA){
                for(var token:batch){
                    if(!pending.isEmpty()&&!fits.test(join(pending.text(),token.word)))flush(now);
                    if(pending.isEmpty())started=now;
                    pending.add(token);
                    int n=pending.text().length();
                    if(stop(token.word)||n>=65||clause(token.word)&&n>=22)flush(now);
                }
            }else if(mode==Mode.BALANCED)pending.addAll(batch);
            else append(batch,now);
        }
        if(event.end){flush(now);boundary=true;}
        tick(now);
    }
    void tick(long now){
        if(!pending.isEmpty()&&((mode==Mode.BALANCED&&now-lastChange>=120)||
                (mode==Mode.CINEMA&&now-started>=1350)))flush(now);
        while(pages.size()>64)stats.skippedWords+=pages.removeFirst().size();
        if(reading.getAsBoolean()){
            if(!onHold){
                for(var token:body)if(!token.painted)token.held=true;
                for(var line:pages)for(var token:line)token.held=true;
                for(var token:pending)token.held=true;
            }
            onHold=true;redraw=true;return;
        }
        onHold=false;
        int dwell=pages.size()>6?240:pages.size()>3?360:500;
        boolean blocked=track&&body.unseen()>0&&(redraw||now-lastChange<1800);
        if(!pages.isEmpty()&&!blocked&&(body.isEmpty()||now-lastWord>=dwell &&
                now-visibleSince>=(mode==Mode.CINEMA?Math.max(dwell,1100-200*pages.size()):dwell))){
            if(pages.size()>6)stats.latePages++;
            replace(pages.remove(),now);
        }
        String text=body.text(),tail=draft;
        if(!tail.isEmpty()&&(!pages.isEmpty()||!fits.test(join(text,tail))))tail="";
        Page page=new Page(text,tail);
        if(!text.equals(last.body()))lastWord=now;
        if(redraw||!page.equals(last)){
            redraw=false;lastChange=now;last=page;sink.accept(page);
        }
    }
    private void replace(Line line,long now){
        if(track)stats.skippedWords+=body.unseen();
        body=line;visibleSince=lastWord=now;redraw=true;
    }
    private void flush(long now){
        if(pending.isEmpty())return;
        if(mode==Mode.CINEMA)pages.add(pending);
        else append(pending,now);
        pending=new Line();
    }
    private void append(Line batch,long now){
        String word=batch.text();
        if(!fits.test(word)&&batch.size()>1){
            var chunk=new Line();
            for(var token:batch){
                if(!chunk.isEmpty()&&!fits.test(join(chunk.text(),token.word))){pages.add(chunk);chunk=new Line();}
                chunk.add(token);
            }
            pages.add(chunk);return;
        }
        if(!pages.isEmpty()||reading.getAsBoolean()){
            if(!pages.isEmpty()&&fits.test(join(pages.peekLast().text(),word)))pages.peekLast().addAll(batch);
            else pages.add(batch);
            return;
        }
        String current=body.text();
        boolean newPhrase=(boundary||stop(current))&&now-visibleSince>=800&&!word.equals(current);
        if(body.isEmpty()||newPhrase||!fits.test(join(current,word))){
            if(!body.isEmpty()&&(now-lastWord<500||track&&body.unseen()>0))pages.add(batch);
            else replace(batch,now);
        }else body.addAll(batch);
        boundary=false;
    }
    // Same word wrap as the text area, with a small margin for fractional glyph widths.
    static boolean fitsTwoLines(String text,int width,ToIntFunction<String> measure){
        String line="";
        int rows=1;
        for(String word:text.split(" ")){
            String next=join(line,word);
            if(measure.applyAsInt(next)>width){
                if(++rows>2||measure.applyAsInt(word)>width)return false;
                line=word;
            }else line=next;
        }
        return true;
    }
}
