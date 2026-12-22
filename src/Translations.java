import java.io.*;
import java.net.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Translations implements AutoCloseable {
    static final String OPUS="OPUS-MT";
    private final Opus opus=new Opus();
    private final java.util.concurrent.Semaphore queue=new java.util.concurrent.Semaphore(8);
    private final java.util.concurrent.locks.ReentrantLock modelLock=new java.util.concurrent.locks.ReentrantLock(true);
    interface ModelReply {Opus.Reply get(VideoLanguage lang,String text)throws Exception;}
    private final ModelReply translateModel;
    interface TranslateModel {String get(VideoLanguage lang,String text)throws Exception;}
    static String restore(VideoLanguage lang,String saved){
        if("Словарь".equals(saved))return saved;
        if(lang==VideoLanguage.EN&&Media.MAC&&"Apple".equals(saved))return saved;
        if(LanguagePacks.ready(lang))return OPUS;
        return lang==VideoLanguage.EN&&Media.MAC?"Apple":"Словарь";
    }
    void release(){
        cache.clear();
        // The idle timer owns shutdown. A new request may already be queued.
    }
    public void close(){opus.close();apple.close();}

    final Bridge apple=new Bridge("translate");
    interface Translate {String get(String source)throws Exception;}
    final Translate local,remote;
    private final java.util.concurrent.ConcurrentMap<String,java.util.concurrent.CompletableFuture<Opus.Reply>> requests=
        new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String,Opus.Reply> cache=Collections.synchronizedMap(new LinkedHashMap<>(){
        protected boolean removeEldestEntry(Map.Entry<String,Opus.Reply> entry){return size()>256;}
    });
    Translations(){
        local=apple::request;remote=Translations::online;
        translateModel=(lang,text)->opus.translate(lang,LanguagePacks.translation(lang),text);
    }
    Translations(ModelReply model){
        local=apple::request;remote=Translations::online;translateModel=model;
    }
    Translations(Translate local,Translate remote){this(local,remote,(lang,text)->{throw new IOException();});}
    Translations(Translate local,Translate remote,TranslateModel translateModel){
        this.local=local;this.remote=remote;this.translateModel=(lang,text)->new Opus.Reply(translateModel.get(lang,text),null);
    }
    String get(String text,boolean useNetwork)throws Exception{
        return get(text,useNetwork?"MyMemory":"Apple",VideoLanguage.EN);
    }
    String get(String text,String engine,VideoLanguage lang)throws Exception{
        return get(text,engine,lang,()->true);
    }
    String get(String text,String engine,VideoLanguage lang,java.util.function.BooleanSupplier valid)throws Exception{
        return response(text,engine,lang,valid).text();
    }
    private Opus.Reply response(String text,String engine,VideoLanguage lang,java.util.function.BooleanSupplier valid)throws Exception{
        boolean model=OPUS.equals(engine);
        if(!model && (lang!=VideoLanguage.EN||!("MyMemory".equals(engine)||"Apple".equals(engine))))
            throw new IOException("Недоступная языковая пара");
        text=Study.clean(text);
        String key=lang+"/"+engine+"/"+text;
        var old=cache.get(key);
        if(old!=null)return old;
        if(!valid.getAsBoolean())throw new java.util.concurrent.CancellationException();
        var task=new java.util.concurrent.CompletableFuture<Opus.Reply>();
        var active=requests.putIfAbsent(key,task);
        if(active!=null){
            try{return active.get();}
            catch(java.util.concurrent.CancellationException cancelled){
                requests.remove(key,active);
                return response(text,engine,lang,valid);
            }catch(java.util.concurrent.ExecutionException error){
                if(error.getCause() instanceof Exception cause)throw cause;
                throw error;
            }
        }
        try{
            var result=cache.get(key);
            if(result==null){
                result=translate(text,engine,lang,model,valid);
                cache.put(key,result);
            }
            task.complete(result);
            return result;
        }catch(Exception error){task.completeExceptionally(error);throw error;}
        finally{requests.remove(key,task);}
    }
    private Opus.Reply translate(String text,String engine,VideoLanguage lang,boolean model,
                             java.util.function.BooleanSupplier valid)throws Exception{
        WordAlignment alignment=null;
        Translate fn="MyMemory".equals(engine)?remote:local;
        var output=new StringJoiner(" ");
        for(String chunk:chunks(text,model?460:"MyMemory".equals(engine)?490:2400)){
            if(!valid.getAsBoolean())throw new java.util.concurrent.CancellationException();
            String input=model&&lang==VideoLanguage.EN?sentenceInput(chunk):chunk;
            String piece;
            if(model){
                if(!queue.tryAcquire())throw new IOException("Очередь переводов заполнена");
                try{
                    if(!modelLock.tryLock(12,java.util.concurrent.TimeUnit.SECONDS))
                        throw new IOException("Истекло время ожидания перевода");
                    try{
                        if(!valid.getAsBoolean())throw new java.util.concurrent.CancellationException();
                        var reply=translateModel.get(lang,input);
                        piece=reply.text().strip();
                        if(chunk.equals(text))alignment=reply.alignment();
                    }finally{modelLock.unlock();}
                }finally{queue.release();}
            }else piece=fn.get(input).strip();
            if(piece.isBlank())throw new IOException("Нет перевода");
            output.add(piece);
        }
        String result=output.toString().strip();
        if(result.isEmpty())throw new IOException("Нет перевода");
        if(alignment!=null&&!alignment.target().equals(result))alignment=null;
        return new Opus.Reply(result,alignment);
    }
    ContextMeaning.Result contextual(Study.Selection pick,VideoLanguage lang,String initial,boolean known,
                                      java.util.function.BooleanSupplier valid)throws Exception{
        var reply=response(pick.sentence(),OPUS,lang,valid);
        String line=reply.text();
        // Preserve model output as one phrase, even when it contains commas.
        var choices=known?lang.alternatives(pick):List.of(initial);
        WordAlignment links=reply.alignment();
        if(links!=null){
            var local=links.match(pick,choices);
            if(local!=null)return new ContextMeaning.Result(local.meaning(),List.copyOf(choices),line,local);
        }
        if(pick.repeated()&&choices.size()>1){
            String mask=ContextMeaning.mask(pick);
            if(!mask.isEmpty()&&valid.getAsBoolean()){
                try{
                    String anchor=ContextMeaning.aligned(line,get(mask,OPUS,lang,valid));
                    if(!anchor.isBlank()){
                        var local=ContextMeaning.decide(pick,initial,choices,anchor);
                        if(pick.repeated()&&!local.meaning().contains(",")&&local.choices().contains(local.meaning())
                                &&!local.meaning().equals(initial))
                            return new ContextMeaning.Result(local.meaning(),local.choices(),line);
                    }
                }catch(InterruptedException ex){throw ex;}
                catch(Exception ignored){/* optional alignment */}
            }
        }
        if(lang!=VideoLanguage.EN)return ContextMeaning.decide(pick,initial,choices,line);
        String window=links==null?"":links.window(pick);
        var ranked=ContextMeaning.decide(pick,initial,choices,window.isBlank()?line:window,window.isBlank());
        return new ContextMeaning.Result(ranked.meaning(),ranked.choices(),line);
    }
    // Normalize only the model input. Keep the subtitle and card verbatim.
    static String sentenceInput(String line){
        if(Speech.wordCount(line)<4)return line;
        String cleaned=Study.clean(line.replaceAll("(?i)\\b(?:umm*|uhh*)\\b,?"," "));
        if(cleaned.isBlank()||cleaned.codePoints().noneMatch(Character::isLetterOrDigit))return line;
        cleaned=Character.toUpperCase(cleaned.charAt(0))+cleaned.substring(1);
        return cleaned.matches(".*[\\p{L}\\p{N},]$")?cleaned.replaceFirst(",$","")+".":cleaned;
    }
    static List<String> chunks(String s,int limit){
        var pieces=new ArrayList<String>();
        while(!s.isEmpty()){
            int pos=0,space=0,clause=0,bytes=0;
            while(pos<s.length()){
                int ch=s.codePointAt(pos);
                bytes+=ch<128?1:ch<2048?2:ch<65536?3:4;
                if(bytes>limit)break;
                pos+=Character.charCount(ch);
                if(Character.isWhitespace(ch)){
                    space=pos;
                    if(pos>=2&&".!?。！？".indexOf(s.charAt(pos-2))>=0)clause=pos;
                }
            }
            if(pos<s.length()&&space>0)pos=clause>0?clause:space;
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
