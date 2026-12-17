import java.io.*;
import java.net.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Translations {
    final Bridge apple=new Bridge("translate");
    interface Translate {String get(String source)throws Exception;}
    final Translate local,remote;
    private final Map<String,String> cache=Collections.synchronizedMap(new LinkedHashMap<>(){
        protected boolean removeEldestEntry(Map.Entry<String,String> entry){return size()>256;}
    });
    Translations(){local=apple::request; remote=Translations::online;}
    Translations(Translate local, Translate remote){this.local=local;this.remote=remote;}
    String get(String text,boolean useNetwork)throws Exception{
        String key=(useNetwork?"net/":"mac/")+text;
        String old=cache.get(key);
        if(old!=null)return old;
        var fn=useNetwork?remote:local;
        var output=new StringJoiner(" ");
        for(String chunk:chunks(text,useNetwork?490:2400))output.add(fn.get(chunk).strip());
        String result=output.toString().strip();
        if(result.isEmpty())throw new IOException("Нет перевода");
        cache.put(key,result);
        return result;
    }
    static List<String> chunks(String s,int limit){
        var pieces=new ArrayList<String>();
        while(!s.isEmpty()){
            int pos=0,space=0,bytes=0;
            while(pos<s.length()){
                int ch=s.codePointAt(pos);
                bytes+=ch<128?1:ch<2048?2:ch<65536?3:4;
                if(bytes>limit)break;
                pos+=Character.charCount(ch);
                if(Character.isWhitespace(ch))space=pos;
            }
            if(pos<s.length()&&space>0)pos=space;
            if(pos==0)throw new IllegalArgumentException();
            String piece=s.substring(0,pos).strip();
            if(!piece.isEmpty())pieces.add(piece);
            s=s.substring(pos);
        }
        return pieces;
    }
    static String decode(String body)throws IOException{
        var data=Json.object(body);
        if(!"200".equals(String.valueOf(data.get("responseStatus")))||Boolean.TRUE.equals(data.get("quotaFinished"))
            || !(data.get("responseData") instanceof Map<?,?> object)
            || !(object.get("translatedText") instanceof String result) || result.isBlank())
            throw new IOException("Перевод недоступен");
        return result.replace("&#39;","'").replace("&quot;","\"").replace("&lt;","<").replace("&gt;",">").replace("&amp;","&");
    }
    static String verified(String request,String body)throws IOException{
        var result=decode(body);
        if(!result.matches("(?s).*[а-яА-ЯёЁ].*")||result.length()>Math.max(90,request.length()*5))
            throw new IOException("Проверьте перевод");
        var data=Json.object(body);
        if(!request.contains(" ") && data.get("matches") instanceof List<?> matches){
            // A perfect memory match is not a quality score. Never trust a disputed
            // single-word human segment just because it happened to be first.
            var votes=new HashMap<String,Integer>();String machine=null;
            for(var item:matches)if(item instanceof Map<?,?> m&&m.get("translation") instanceof String translated
                    &&m.get("segment") instanceof String src && Study.key(src).equals(Study.key(request))
                    &&translated.matches(".*[а-яА-ЯёЁ].*")&&translated.length()<80){
                if("MT!".equals(m.get("created-by")))machine=translated;
                votes.merge(Study.key(translated),1,Integer::sum);
            }
            if(machine!=null)return machine;
            if(votes.size()>1&&votes.getOrDefault(Study.key(result),0)<2)
                throw new IOException("Противоречивые варианты");
        }
        return result;
    }
    private static String online(String s)throws IOException{
        var connection=(HttpURLConnection)new URL("https://api.mymemory.translated.net/get?langpair=en%7Cru&q="+URLEncoder.encode(s,UTF_8)).openConnection();
        try{
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(2500);connection.setReadTimeout(5500);
            connection.setUseCaches(false);
            if(connection.getResponseCode()!=200)throw new IOException("Нет ответа");
            try(var in=connection.getInputStream()){return verified(s,new String(in.readNBytes(1048576),UTF_8));}
        }finally{connection.disconnect();}
    }
}
