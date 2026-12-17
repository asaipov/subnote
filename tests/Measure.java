import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
import java.awt.Font;
import java.awt.font.FontRenderContext;

// A time-stamped replay uses the same event path as live capture, without recording anything.
public class Measure {
    static long now(){return System.nanoTime()/1000000;}
    public static void main(String[] args)throws Exception{
        var engine=Captions.Engine.valueOf(args[0]);
        var mode=Captions.Mode.valueOf(args[1]);
        var font=new Font(Font.SANS_SERIF,Font.BOLD,27);
        var frc=new FontRenderContext(null,true,true);
        var done=new CountDownLatch(1);
        var timeline=Executors.newSingleThreadScheduledExecutor(r->{var t=new Thread(r);t.setDaemon(true);return t;});
        long start=now();
        var flow=new Captions(mode,s->Captions.fitsTwoLines(s,740,w->(int)Math.ceil(font.getStringBounds(w,frc).getWidth())),
            p->System.out.println((now()-start)+" PAGE "+p.body()+" | "+p.tail()));
        timeline.scheduleAtFixedRate(()->flow.tick(now()),0,30,TimeUnit.MILLISECONDS);
        AtomicReference<String> failure=new AtomicReference<>();
        try(var recognizer=new Speech(engine,mode==Captions.Mode.INSTANT,mode==Captions.Mode.BALANCED,mode==Captions.Mode.CINEMA,e->timeline.execute(()->{
            System.out.println((now()-start)+" #"+e.segment()+(e.revision()?" REVISION ":" ASR ")+e.words()+" | "+e.tail());
            if(!e.spans().isEmpty())System.out.println((now()-start)+" TIMED "+e.spans().size()+" "+e.spans().get(0).start()+" "+e.spans().get(e.spans().size()-1).end());
            flow.accept(e,now());
        }),msg->{failure.set(msg);done.countDown();})){
            recognizer.notice(msg->System.err.println("NOTICE "+msg));
            String java=Path.of(System.getProperty("java.home"),"bin",Media.WINDOWS?"java.exe":"java").toString();
            recognizer.start(List.of(java,"-cp",System.getProperty("java.class.path"),"Replay",args[2],"source"));
            if(!done.await(180,TimeUnit.SECONDS))throw new Exception("Timeout");
            String transcript=timeline.submit(flow::transcript).get();
            System.out.println("FINAL "+Study.clean(transcript));
            if(transcript.isEmpty()||!failure.get().startsWith("Захват остановлен"))throw new Exception(failure.get());
        }finally{timeline.shutdownNow();}
    }
}
