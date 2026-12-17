import java.nio.file.*;
import java.util.*;
import java.awt.Font;
import java.awt.font.FontRenderContext;

// Benchmark adapter for whole-stream hypotheses, with a simulated 30 ms UI timer.
// Never used in the installed application.
final class Trace {
    private long clock;
    private final Speech.Agreement agreement=new Speech.Agreement(true,false);
    private final Captions display;
    Trace(){
        var font=new Font(Font.SANS_SERIF,Font.BOLD,27);
        var frc=new FontRenderContext(null,true,true);
        display=new Captions(Captions.Mode.BALANCED,
            s->Captions.fitsTwoLines(s,740,w->(int)Math.ceil(font.getStringBounds(w,frc).getWidth())),
            p->System.out.println(clock+" PAGE "+p.body()+" | "+p.tail()));
    }
    void advance(long time){
        while(clock+30<time){clock+=30;display.tick(clock);}
        clock=time;
    }
    void run(Path input)throws Exception{
        int base=0;
        for(var row:Files.readAllLines(input)){
            var fields=row.split("\t",-1);
            advance(Long.parseLong(fields[0]));
            boolean end=fields[1].equals("1");
            String[] words=Study.clean(fields[2]).split(" ");
            // Keep a few confirmed anchors when a file exceeds the live
            // utterance limit. These transducers emit a cumulative prefix.
            if(agreement.shown.size()>20){
                int drop=agreement.shown.size()-8;
                agreement.shown.subList(0,drop).clear();
                base+=drop;
            }
            // The last SentencePiece word may still be incomplete after
            // multiple identical chunks. Wait for a boundary before commitment.
            int limit=end?words.length:Math.max(0,words.length-1);
            String tail=String.join(" ",Arrays.asList(words).subList(Math.min(limit,base),limit));
            String delta=agreement.accept(tail,end);
            if(!delta.isEmpty()||end){
                System.out.println(clock+" #0 ASR "+delta+" | ");
                display.accept(Captions.Event.text(0,delta,"",end),clock);
            }
            if(end)System.out.println("RAW "+fields[2]);
        }
        advance(clock+4000);
        System.out.println("FINAL "+Study.clean(display.transcript()));
    }
    public static void main(String[] args)throws Exception{new Trace().run(Path.of(args[0]));}
}
