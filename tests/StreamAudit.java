import java.io.*;
import java.util.*;
import java.nio.file.*;
public class StreamAudit {
 public static void main(String[] args)throws Exception{
  var audio=new AudioProfile("",Boolean.getBoolean("subnote.vad"),Boolean.getBoolean("subnote.level"),true);
  var stats=new AudioStats();
  if(Boolean.getBoolean("subnote.dual")&&!Nemotron.nbestAvailable())throw new IOException("Missing N-best");
  try(var stream=new Nemotron(new Nemotron.Config(true,"",Boolean.getBoolean("subnote.dual"),Boolean.getBoolean("subnote.context"),Boolean.getBoolean("subnote.topics"),Boolean.getBoolean("subnote.half")),audio,stats)){

   for(String path:args){
    var view=new Captions(Captions.Mode.BALANCED,s->s.length()<=80,p->{});
    var events=new StringBuilder(); int[] timed={0,0};
    var pub=new Nemotron.Publisher(false,false,e->{
      if(!e.revision()&&!e.words().isEmpty()){
        events.append(e.words()).append(" ");
        timed[0]+=e.spans().size(); timed[1]+=Speech.wordCount(e.words());
      }
      view.accept(e,0);
    });
    try(var in=new BufferedInputStream(Files.newInputStream(Path.of(path)))){
     stream.run(in,()->false,new Speech.Signal(),pub,!Boolean.getBoolean("subnote.offline"));
    }
    if(stats.gateFailed)throw new IOException("Silero failed");
    System.err.printf("%s resets=%d replay=%d dictionaries=%d active=%s candidates=%d compared=%d switched=%d published=%d%n",Path.of(path).getFileName(),pub.resets,pub.replayed,pub.updates,pub.active,pub.check.candidates,pub.check.comparisons,pub.check.changes,pub.check.published);
    System.out.println(Path.of(path).getFileName()+"\t"+Study.clean(events.toString())+"\t"+Study.clean(view.transcript())+"\t"+timed[0]+"\t"+timed[1]);
   }
  }
 }
}
