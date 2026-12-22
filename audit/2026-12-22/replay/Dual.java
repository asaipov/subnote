import java.nio.file.*;
import java.util.*;
public class Dual {
 static final class View {
    final StringJoiner first=new StringJoiner(" ");
    final Captions display=new Captions(Captions.Mode.BALANCED,s->true,p->{});
    final Nemotron.Publisher publisher=new Nemotron.Publisher(false,false,this::accept);
    final List<Integer> issued=new ArrayList<>();int revisions;
    void accept(Captions.Event e){
        if(!e.revision()&&!e.words().isEmpty()){
           first.add(e.words());
           for(int i=0;i<Speech.wordCount(e.words());i++)issued.add(sample);
        } else if(e.revision())revisions++;
        display.accept(e,0);
    }
 }
 static View control,live;
 static StringJoiner raw;
 static long updateCost,flush,load;
 static int sample,scored,updates;
 static boolean compare;
 static void tap(Nemotron.Publisher pub,String json,int samples,boolean end) {
    sample=samples;
    if(end)raw.add(Objects.toString(Json.object(json).get("text"),""));
    control.publisher.english=pub.english;control.publisher.lead=pub.lead;
    compare=true;
    try{control.publisher.update(json,samples,end);}finally{compare=false;}
 }
 public static void main(String[] args)throws Exception{
    var root=Path.of(args[0]);var lang=VideoLanguage.valueOf(args[1]);
    // The control consumes the same cumulative decoder replies with only LiveCheck.limit bypassed.
    boolean chars=lang==VideoLanguage.KO;
    var cfg=new Nemotron.Config(true,"",false,true,false,false,lang);
    long start=System.nanoTime();
    try(var model=new Nemotron(cfg)){
      load=(System.nanoTime()-start)/1000000;
      for(var row:Files.readAllLines(root.resolve(lang.code+".ref"))){
        if(row.isBlank())continue;
        var col=row.split("\t");control=new View();live=new View();raw=new StringJoiner(" ");
        scored=updates=0;updateCost=flush=0;start=System.nanoTime();
        try(var stream=Files.newInputStream(root.resolve(col[0]))){model.run(stream,()->false,new Speech.Signal(),live.publisher,false);}
        long elapsed=(System.nanoTime()-start)/1000000;
        var ref=FleursReplay.units(col[3],chars);
        int[] errors=List.of(raw.toString(),control.first.toString(),live.first.toString(),live.display.transcript()).stream().mapToInt(s->FleursReplay.distance(ref,FleursReplay.units(s,chars))).toArray();
        int delayed=0,sum=0,same=0;
        var x=control.first.toString().split(" ");var y=live.first.toString().split(" ");
        for(int i=0;i<Math.min(x.length,y.length);i++)if(Study.key(x[i]).equals(Study.key(y[i]))){
          int d=(live.issued.get(i)-control.issued.get(i))/16;
          if(d>0){delayed++;sum+=d;}same++;
        }
        System.out.printf(Locale.ROOT,"%s\t%s\t%s\t%.2f\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%s%n",lang,col[1],col[2],Integer.parseInt(col[4])/16000.,ref.size(),errors[0],errors[1],errors[2],errors[3],live.revisions,same,delayed,sum,scored,updates,live.publisher.resets,load,elapsed,flush/1000000,updateCost/1000000,col[5]);
        Files.writeString(root.resolve(col[0]+".out"),String.join("\n",col[3],raw.toString(),control.first.toString(),live.first.toString(),Study.clean(live.display.transcript())));
      }
    }
 }
}
