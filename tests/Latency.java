import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.sound.sampled.AudioSystem;

// Same source clock for all engines. First utterance warms the worker and is not scored.
// The marker file synchronizes the real-time PCM sender with the caption pipeline.
public class Latency {
    static long now(){return System.nanoTime()/1_000_000;}
    static void send(String[] args)throws Exception{
        var buf=ByteBuffer.allocate(160*4).order(ByteOrder.LITTLE_ENDIAN);
        var audio=new ArrayList<byte[]>();
        for(int i=2;i<args.length;i++)try(var in=AudioSystem.getAudioInputStream(Path.of(args[i]).toFile())){
            if(in.getFormat().getSampleRate()!=16000||in.getFormat().getChannels()!=1||in.getFormat().getSampleSizeInBits()!=16)
                throw new IllegalArgumentException("Expected 16 kHz mono PCM16");
            audio.add(in.readAllBytes());
        }
        long start=System.nanoTime();int frame=0;
        var markers=new StringBuilder();
        for(byte[] pcm:audio){
            markers.append(start/1000000+10L*frame).append("\n");
            var src=ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            int tail=0;
            while(src.hasRemaining()||tail++<150){
                buf.clear();
                while(buf.hasRemaining())buf.putFloat(src.hasRemaining()?src.get()/32768f*.02f:0f);
                TimeUnit.NANOSECONDS.sleep(Math.max(0,start+10000000L*(++frame)-System.nanoTime()));
                System.out.write(buf.array());System.out.flush();
            }
        }
        Files.writeString(Path.of(args[1]),markers.toString());
    }
    public static void main(String[] args)throws Exception{
        if(args[0].equals("send")){send(args);return;}
        var marker=Files.createTempFile("subnote-clock",".txt");
        var done=new CountDownLatch(1);
        var thread=Executors.newSingleThreadScheduledExecutor();
        var reason=new AtomicReference<String>();
        var font=new java.awt.Font("SansSerif",java.awt.Font.BOLD,27);
        var frc=new java.awt.font.FontRenderContext(null,true,true);
        java.util.function.ToIntFunction<String> width=s->(int)Math.ceil(font.getStringBounds(s,frc).getWidth());
        width.applyAsInt("warmup");
        var flow=new Captions(Captions.Mode.BALANCED,s->Captions.fitsTwoLines(s,740,width),
            p->System.out.println(now()+" PAGE "+p.body()));
        thread.scheduleAtFixedRate(()->flow.tick(now()),0,30,TimeUnit.MILLISECONDS);
        try(var recognizer=new Speech(Captions.Engine.valueOf(args[0]),false,e->thread.execute(()->flow.accept(e,now())),
                s->{reason.set(s);done.countDown();})){
            String java=Path.of(System.getProperty("java.home"),"bin",Media.WINDOWS?"java.exe":"java").toString();
            var cmd=new ArrayList<>(List.of(java,"-cp",System.getProperty("java.class.path"),"Latency","send",marker.toString()));
            cmd.addAll(Arrays.asList(args).subList(1,args.length));
            recognizer.configure(new Nemotron.Config(true,"",Boolean.getBoolean("subnote.dual"),
                Boolean.getBoolean("subnote.context"),Boolean.getBoolean("subnote.topics"),Boolean.getBoolean("subnote.half")));
            recognizer.start(cmd);
            if(!done.await(150,TimeUnit.SECONDS))throw new Exception("Timeout");
            var times=Files.readAllLines(marker);
            if(times.size()!=args.length-1)throw new Exception(reason.get());
            for(int i=0;i<times.size();i++)System.out.println(times.get(i)+" SOURCE "+args[i+1]);
            System.out.println("FINAL "+Study.clean(thread.submit(flow::transcript).get()));
        }finally{thread.shutdownNow();Files.deleteIfExists(marker);}
    }
}
