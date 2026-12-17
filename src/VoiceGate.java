import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.*;

// The frame clock belongs to capture, not to the (slower) Whisper worker.
// A failed or incompatible Silero worker leaves the energy gate available.
final class VoiceGate implements AutoCloseable {
    private final ByteBuffer frame=ByteBuffer.allocate(512*4).order(ByteOrder.LITTLE_ENDIAN);
    private final Process worker;
    private int probability=-1;
    private float envelope;
    private boolean failed;

    static VoiceGate open(){
        Path binary=Speech.find("SubnoteSpeech");
        Path model=binary.resolveSibling("ggml-silero-v6.2.0.bin");
        if("off".equals(System.getenv("SUBNOTE_VAD"))||!Files.isRegularFile(model))return null;
        try{return new VoiceGate(Speech.launch(List.of(binary.toString(),model.toString(),"--vad")));}
        catch(IOException unavailable){return null;}
    }
    private VoiceGate(Process p){worker=p;}
    int add(float[] block){
        int strongest=-1;
        if(failed)return -1;
        for(float x:block){
            frame.putFloat(Float.isFinite(x)?x:0);
            if(frame.hasRemaining())continue;
            var pcm=frame.rewind().asFloatBuffer();
            // Slow release avoids pumping the gain on gaps inside a sentence.
            envelope*=.97f;
            for(int i=0;i<512;i++)envelope=Math.max(envelope,Math.abs(pcm.get(i)));
            float gain=Math.max(1,Math.min(32,.16f/Math.max(.001f,envelope)));
            if(gain>1)for(int i=0;i<512;i++)pcm.put(i,pcm.get(i)*gain);
            var result=Media.work.submit(()->{
                worker.getOutputStream().write(frame.array());
                worker.getOutputStream().flush();
                return worker.getInputStream().read();
            });
            try{
                probability=result.get(probability<0?800:120,TimeUnit.MILLISECONDS);
                if(probability<0)throw new EOFException();
                strongest=Math.max(strongest,probability);
            }catch(Exception e){
                if(e instanceof InterruptedException)Thread.currentThread().interrupt();
                if(System.getenv("SUBNOTE_DEBUG")!=null)System.err.println("Subnote VAD fallback: "+e);
                failed=true;close();return -1;
            }
            frame.clear();
        }
        return strongest<0?probability:strongest;
    }
    boolean failed(){return failed;}
    public void close(){worker.destroyForcibly();}
}
