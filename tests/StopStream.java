import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.nio.*;
import javax.sound.sampled.AudioSystem;

// Test-only capture process. Stop after the last block, without artificial silence.
public class StopStream {
    static void send(Path wav,Path marker,boolean wait)throws Exception{
        try(var in=AudioSystem.getAudioInputStream(wav.toFile())){
            var f=in.getFormat();
            if(f.getSampleRate()!=16000||f.getChannels()!=1||f.getSampleSizeInBits()!=16||f.isBigEndian())
                throw new IllegalArgumentException("Expected 16 kHz mono PCM16 LE");
            var pcm=ByteBuffer.wrap(in.readAllBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            var block=ByteBuffer.allocate(1280*4).order(ByteOrder.LITTLE_ENDIAN);
            while(pcm.hasRemaining()){
                block.clear();
                while(block.hasRemaining())block.putFloat(pcm.hasRemaining()?pcm.get()/32768f:0);
                System.out.write(block.array());
                System.out.flush();
            }
            Files.createFile(marker);
            if(wait)Thread.sleep(15000);
        }
    }
    static String replay(String file,boolean finish)throws Exception{
        Path marker=Files.createTempFile("subnote-stop",".tmp");
        Files.delete(marker);
        var flow=new Captions(Captions.Mode.BALANCED,s->s.length()<=80,p->{});
        var done=new CountDownLatch(1);
        var failure=new AtomicReference<String>();
        try(var speech=new Speech(Captions.Engine.NEMOTRON,false,e->flow.accept(e,0),
                s->{if(finish)failure.set(s);done.countDown();})){
            String java=Path.of(System.getProperty("java.home"),"bin",Media.WINDOWS?"java.exe":"java").toString();
            boolean half=Boolean.getBoolean("subnote.half");
            var notices=new java.util.concurrent.CopyOnWriteArrayList<String>();
            speech.notice(notices::add);
            speech.configure(new Nemotron.Config(true,"",Boolean.getBoolean("subnote.dual"),true,true,half));
            speech.start(List.of(java,"-cp",System.getProperty("java.class.path"),"StopStream",file,marker.toString(),""+finish));
            long limit=System.nanoTime()+TimeUnit.SECONDS.toNanos(40);
            while(!Files.exists(marker)&&System.nanoTime()<limit&&done.getCount()!=0)Thread.sleep(10);
            if(!Files.exists(marker))throw new AssertionError("Capture failed");
            if(half){
                boolean fallback=notices.stream().anyMatch(s->s.contains("Nemotron INT8"));
                if(fallback!=Boolean.getBoolean("subnote.expectFallback")||notices.size()!=(fallback?1:0))
                    throw new AssertionError("Unexpected fallback "+notices);
            }
            long start=System.nanoTime();
            if(finish&&!speech.finish(done::countDown))throw new AssertionError("No streaming worker");
            if(!done.await(finish?speech.finishTimeoutMillis():15000,TimeUnit.MILLISECONDS)||failure.get()!=null)
                throw new AssertionError("Drain failed "+failure.get());
            if(finish)System.out.println("Drain ms "+TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start));
            return Study.clean(flow.transcript());
        }finally{Files.deleteIfExists(marker);}
    }
    public static void main(String[] args)throws Exception{
        if(args.length==3){send(Path.of(args[0]),Path.of(args[1]),Boolean.parseBoolean(args[2]));return;}
        var natural=replay(args[0],false);
        var stopped=replay(args[0],true);
        System.out.println("EOF "+natural+"\nStop "+stopped);
        if(natural.isBlank()||!natural.equals(stopped))throw new AssertionError("End mismatch");
    }
}
