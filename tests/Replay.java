import java.util.*;
import java.util.concurrent.*;
import java.nio.*;
import java.nio.file.*;
import java.io.*;
import javax.sound.sampled.AudioSystem;

// This fixture runs in place of a capture process. It never uses live audio.
public final class Replay {
    public static void main(String[] args)throws Exception{
        if(args.length==2){
            try(var in=AudioSystem.getAudioInputStream(new File(args[0]))){
                var samples=ByteBuffer.wrap(in.readAllBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                var frame=ByteBuffer.allocate(480*4).order(ByteOrder.LITTLE_ENDIAN);
                float level=Float.parseFloat(System.getenv().getOrDefault("SUBNOTE_TEST_GAIN","1"));
                int tail=0;
                long deadline=System.nanoTime();
                while(samples.hasRemaining()||tail++<65){
                    frame.clear();
                    while(frame.hasRemaining())frame.putFloat(samples.hasRemaining()?samples.get()/32768f*level:0f);
                    deadline+=30000000L;
                    TimeUnit.NANOSECONDS.sleep(Math.max(0,deadline-System.nanoTime()));
                    System.out.write(frame.array());System.out.flush();
                }
            }
            return;
        }
        var done=new CountDownLatch(1);
        var transcript=new StringBuffer();
        long t=System.nanoTime();
        try(var engine=new Speech(s->{
            System.out.printf(Locale.ROOT,"+%.3fs %s%n",(System.nanoTime()-t)*1e-9,s);
            transcript.append(s).append(' ');
        },message->done.countDown(),draft->{
            if(!draft.isBlank())System.out.printf(Locale.ROOT,"draft +%.3fs %s%n",(System.nanoTime()-t)*1e-9,draft);
        })){
            engine.start(List.of(Path.of(System.getProperty("java.home"),"bin",Media.WINDOWS?"java.exe":"java").toString(),
                "-cp",System.getProperty("java.class.path"),"Replay",args[0],"source"));
            if(!done.await(90,TimeUnit.SECONDS))throw new IOException("Timeout");
            if(transcript.isEmpty())throw new IOException("No transcript");
        }
    }
}
