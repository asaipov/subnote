import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;

// One private stdin/stdout stream per subsystem. A slow translation cannot delay pause.
final class Bridge implements AutoCloseable {
    private final String mode;
    private Process child;
    private BufferedReader reader;
    private boolean closed;
    Bridge(String mode){this.mode=mode;}
    synchronized String request(String text)throws Exception{
        if(closed)throw new IOException("Сеанс закрыт");
        boolean player=mode.equals("player");
        if(child==null||!child.isAlive()){
            if(player && !"media".equals(text))
                throw new IOException("Неизвестная команда");
            child=Speech.launch(List.of(Speech.find("SubnoteBridge").toString(),mode));
            reader=new BufferedReader(new InputStreamReader(child.getInputStream(),UTF_8));
        }
        try{
            var output=child.getOutputStream();
            output.write(((player?text:Json.encode(text))+"\n").getBytes(UTF_8));
            output.flush();
            Future<String> reply=Media.work.submit(reader::readLine);
            var line=reply.get(player?4:12,TimeUnit.SECONDS);
            if(line==null)throw new EOFException("Системный модуль завершился");
            var data=Json.object(line);
            if(data.get("result") instanceof String value && !value.isBlank())return value;
            throw new IOException(String.valueOf(data.get("error")));
        }catch(TimeoutException e){
            child.destroyForcibly();throw new IOException("Нет ответа от macOS");
        }
    }
    public synchronized void close(){closed=true;if(child!=null)child.destroyForcibly();}
}
