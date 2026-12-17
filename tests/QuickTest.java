import java.util.*;
final class QuickTest {
    static void run(){
        var installed=Nemotron.available()?Captions.Engine.NEMOTRON:Captions.Engine.SMALL;
        for(String old: List.of("WHISPER","SMALL_Q5","QWEN","HYBRID","ZIP","DUAL","NEMOTRON"))
            Tests.check(Captions.Engine.restore(old)==installed);
        Tests.check(Captions.Engine.values().length==2);
        Tests.check(Captions.Engine.SMALL.asset==Model.SMALL);
        Tests.check(Captions.Engine.restore("SMALL")== (Model.SMALL.available()?Captions.Engine.SMALL:installed));
        var signal=new Speech.Signal();
        Tests.check(signal.label(1100,1000).equals("Запуск…"));
        Tests.check(signal.label(6000,1000).equals("Нет потока"));
        signal.frame(6100,false);
        Tests.check(signal.label(6100,1000).equals("Нет звука"));
        for(int i=6200;i<20000;i+=100)signal.frame(i,true);
        Tests.check(signal.label(20000,1000).equals("Нет речи"));
        signal.text(20000);
        Tests.check(signal.label(20000,1000).equals("Слушаю"));
        signal.frame(30000,false);signal.frame(30100,true);
        Tests.check(signal.label(30100,1000).equals("Слушаю"));
        var recovery=new Speech.Chunks(true);
        var invalid=new float[160];invalid[0]=Float.NaN;invalid[1]=Float.POSITIVE_INFINITY;
        recovery.add(invalid);
        Arrays.fill(invalid,.02f);
        Speech.Window recovered=null;
        for(int i=0;i<27;i++)recovered=recovery.add(invalid);
        Tests.check(recovered!=null && Float.isFinite(recovered.samples()[0]));
        var chunks=new Speech.Chunks(true);
        var block=new float[160];
        Arrays.fill(block,0.01f);
        int last=0,steps=0;
        int boundaries=0,base=0;
        for(int i=1;i<=1800;i++){
            var frame=chunks.add(block);
            if(frame==null)continue;
            if(frame.end()){Tests.check(i-base<=730);base=i;last=0;boundaries++;continue;}
            if(frame.speculative() || frame.samples().length!=(i-base)*160L||frame.samples().length>116800)
                throw new AssertionError("Invalid live window");
            if(last==0?i-base!=27:(i-last!=10&&i-last!=12&&!(last-base==27&&i-last==6)))throw new AssertionError("Cadence");
            last=i;steps++;
        }
        Tests.check(boundaries==2 && steps>140);
        Speech.Window end=null;
        for(int i=0;i<25;i++)end=chunks.add(new float[160]);
        Tests.check(end!=null&&end.end());
        for(int i=0;i<27;i++)end=chunks.add(block);
        Tests.check(end!=null&&end.offset()==1825L*160&&!end.end());
        var s=new Speech.Agreement(true,true);
        Tests.check(s.accept("Do your best",false,0).isEmpty());
        Tests.check(s.accept("Do your best",false,0).isEmpty());
        Tests.check(s.accept("Do you remember",false,0).equals("Do"));
        Tests.check(s.accept("Do you remember how",false,0).equals("you remember"));
        Tests.check(s.accept("Do you remember how",true,0).equals("how"));
        // A shorter hypothesis containing the same word twice must not replay text.
        for(int i=0;i<5;i++)s.accept("look at me and look at you",false,0);
        for(int i=0;i<4;i++)Tests.check(s.accept("look at me",false,0).isEmpty());
        Tests.check(s.accept("look at me and look at you again",true,0).equals("again"));
        for(int i=0;i<5;i++)s.accept("this is a long sentence",false,0);
        Tests.check(s.accept("a long sentence about books",true,38400).equals("about books"));
        Tests.check(s.accept("fresh start",true,0).equals("fresh start"));
    }
}
