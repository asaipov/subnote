import java.io.*;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;

// One persistent CPU worker. Keep the line protocol serialized across concurrent selections.
final class Opus implements AutoCloseable {
    private static final ScheduledThreadPoolExecutor timer=new ScheduledThreadPoolExecutor(1,r->{
        var thread=new Thread(r,"Subnote OPUS idle");thread.setDaemon(true);return thread;
    });
    static {timer.setRemoveOnCancelPolicy(true);}
    private ScheduledFuture<?> idle;
    private long serial;
    private Process child;
    private BufferedReader reader;
    private VideoLanguage active;
    record Reply(String text,WordAlignment alignment){}
    String request(VideoLanguage lang,Path path,String text)throws Exception{
        return translate(lang,path,text).text();
    }
    synchronized Reply translate(VideoLanguage lang,Path path,String text)throws Exception{
        String line=Study.clean(text);
        if(line.isEmpty()||line.getBytes(UTF_8).length>1000)throw new IOException("Проверьте длину фразы");
        if(child==null||!child.isAlive()||active!=lang){
            close();
            LanguagePacks.verify(lang,path);
            var launch=new ProcessBuilder(Speech.find("SubnoteOpus").toString(),path.toString(),lang.code);
            launch.environment().put("SUBNOTE_WORD_LINKS","1");
            child=Speech.launch(launch);
            reader=child.inputReader(UTF_8);
            active=lang;
        }
        try{
            var output=child.getOutputStream();
            output.write((line+"\n").getBytes(UTF_8));output.flush();
            String reply=Media.work.submit(reader::readLine).get(12,TimeUnit.SECONDS);
            if(reply==null||reply.isBlank())throw new IOException("OPUS-MT не вернул перевод");
            WordAlignment alignment=null;
            int marker=reply.indexOf(WordAlignment.MARK);
            if(marker>=0){
                String target=reply.substring(0,marker);
                alignment=WordAlignment.parse(line,target,reply.substring(marker+WordAlignment.MARK.length()));
                reply=target;
            }
            if(reply.isBlank())throw new IOException("Пустой перевод");
            retire(90);
            return new Reply(reply,alignment);
        }catch(Exception e){close();throw e;}
    }
    synchronized void retire(int seconds){
        if(idle!=null)idle.cancel(false);
        long ticket=++serial;
        if(child!=null)idle=timer.schedule(()->{
            synchronized(this){if(serial==ticket)close();}
        },seconds,TimeUnit.SECONDS);
    }
    public synchronized void close(){
        serial++;
        if(idle!=null){idle.cancel(false);idle=null;}
        if(child!=null){child.destroyForcibly();child=null;reader=null;}
    }
}
