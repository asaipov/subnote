import java.io.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

// Only the user's play/pause button sends a command. No browser connection or polling.
final class Player implements AutoCloseable {
    interface Toggle {void press()throws Exception;}
    private final Bridge bridge=new Bridge("player");
    private final Toggle toggle;
    private final Consumer<String> failure;
    private final ExecutorService serial=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"Playback");t.setDaemon(true);return t;});
    private volatile boolean closed;
    Player(Consumer<String> failure){this.failure=failure;toggle=this::system;}
    Player(Toggle toggle,Consumer<String> failure){this.toggle=toggle;this.failure=failure;}
    private void system()throws Exception{
        if(Media.MAC){
            if(!"media".equals(bridge.request("media")))throw new IOException("Медиаклавиша недоступна");
            return;
        }
        var cmd=Media.WINDOWS?new ProcessBuilder(Speech.find("SubnoteCapture").toString(),"--media"):
            new ProcessBuilder("playerctl","play-pause");
        var p=cmd.start();
        try{
            if(!p.waitFor(3,TimeUnit.SECONDS)||p.exitValue()!=0)
                throw new IOException("Проверьте, что плеер открыт и поддерживает медиаклавиши.");
        }finally{if(p.isAlive())p.destroyForcibly();}
    }
    void toggle(){if(!closed)serial.execute(this::run);}
    void run(){
        if(closed)return;
        try{toggle.press();}
        catch(Exception e){if(!closed)failure.accept(e.getMessage()==null?"Медиаклавиша недоступна":e.getMessage());}
    }
    public void close(){closed=true;serial.shutdownNow();Media.work.execute(bridge::close);}
}
