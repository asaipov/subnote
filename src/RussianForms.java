import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import static java.nio.charset.StandardCharsets.UTF_8;

// Keep the compressed index resident, expand only the blocks needed for a click.
final class RussianForms {
    private static final NavigableMap<String,byte[]> blocks=load();
    private static final Map<String,Map<String,String>> cache=new LinkedHashMap<>(64,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<String,Map<String,String>> e){return size()>48;}
    };
    private static NavigableMap<String,byte[]> load(){
        var index=new TreeMap<String,byte[]>();
        var resource=RussianForms.class.getResourceAsStream("/lexicons/ru.forms");
        if(resource==null)return index;
        try(var in=new DataInputStream(new BufferedInputStream(resource))){
            for(int high;(high=in.read())!=-1;){
                int length=(high<<8)+in.readUnsignedByte(),size=in.readInt();
                if(length>1024||size<1||size>1048576)throw new IOException();
                var key=new String(in.readNBytes(length),UTF_8);
                var block=new byte[size];in.readFully(block);index.put(key,block);
            }
        }catch(IOException e){index.clear();}
        return index;
    }
    private static Map<String,String> unpack(String key){
        var rows=new HashMap<String,String>();
        try(var in=new BufferedReader(new InputStreamReader(new GZIPInputStream(
                new ByteArrayInputStream(blocks.get(key))),UTF_8))){
            for(String line;(line=in.readLine())!=null;){
                int split=line.indexOf('\t');
                if(split>0)rows.put(line.substring(0,split),line.substring(split+1));
            }
        }catch(IOException e){return Map.of();}
        return rows;
    }
    static synchronized String lemma(String word){
        if(word.length()<3)return word;
        var block=blocks.floorKey(word);
        return block==null?word:cache.computeIfAbsent(block,RussianForms::unpack).getOrDefault(word,word);
    }
}
