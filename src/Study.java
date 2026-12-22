import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

final class Study {
    record Cue(double start,double end,String text){}
    record Selection(String word,String sentence,int offset){
        Selection(String word,String sentence){this(word,sentence,Math.max(0,sentence.toLowerCase(Locale.ROOT).indexOf(word.toLowerCase(Locale.ROOT))));}
        double position(){return (offset+word.length()*.5)/Math.max(1,sentence.length());}
        // A single match keeps its legacy identity. Repeated terms use a 1-based ordinal.
        int occurrence(){
            String[] parts=key(word).split(" ");
            String[] line=sentence.split(" ");
            int count=0, ordinal=0, pos=0;
            for(int i=0;i+parts.length<=line.length;i++){
                boolean match=true;
                for(int j=0;j<parts.length;j++)
                    if(!key(line[i+j]).equals(key(parts[j]))){match=false;break;}
                if(match){
                    count++;
                    if(offset>=pos&&offset<pos+line[i].length())ordinal=count;
                }
                pos+=line[i].length()+1;
            }
            return count>1?ordinal:0;
        }
        boolean repeated(){return occurrence()>0;}
    }
    record Card(String word,String meaning,String sentence,String translated,String deck,int occurrence){
        Card(String word,String meaning,String sentence,String translated,String deck){
            this(word,meaning,sentence,translated,deck,0);
        }
        Selection selection()throws IOException{
            if(occurrence==0)return new Selection(word,sentence);
            for(int start=0;start<sentence.length();){
                var pick=new Selection(word,sentence,start);
                if(pick.occurrence()==occurrence)return pick;
                int next=sentence.indexOf(' ',start);
                if(next<0)break;
                start=next+1;
            }
            throw new IOException("Не удалось восстановить выделение в предложении");
        }
        Card withText(String gloss,String line){return new Card(word,gloss,sentence,line,deck,occurrence);}
    }
    private static final Pattern SPACES=Pattern.compile("\\s+");
    private static final Pattern EDGES=Pattern.compile("^[^\\p{L}\\d]+|[^\\p{L}\\d]+$");
    static String clean(String s){return SPACES.matcher(java.text.Normalizer.normalize(s.strip(),java.text.Normalizer.Form.NFC)).replaceAll(" ");}
    static String key(String s){
        // Common token path. Keep Unicode and phrases on the original normalizer.
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(c>='a'&&c<='z'||c>='A'&&c<='Z'||c>='0'&&c<='9'||c=='\''&&i>0&&i<s.length()-1)continue;
            return EDGES.matcher(clean(s).toLowerCase(Locale.ROOT).replace('’','\'')).replaceAll("");
        }
        return s.toLowerCase(Locale.ROOT);
    }
    static Selection select(String text,int a,int b){return select(text,a,b,VideoLanguage.EN);}
    static Selection select(String text,int a,int b,VideoLanguage lang) {
        int i=Math.max(0,Math.min(text.length(),Math.min(a,b)));
        int j=Math.max(i,Math.min(text.length(),Math.max(a,b)));
        if(i==j && (i==text.length() || Character.isWhitespace(text.charAt(i))))return null;
        while(i<j && Character.isWhitespace(text.charAt(i)))i++;
        if(i==j && a!=b)return null;
        while(j>i && Character.isWhitespace(text.charAt(j-1)))j--;
        while(i>0 && !Character.isWhitespace(text.charAt(i-1)))i--;
        while(j<text.length() && !Character.isWhitespace(text.charAt(j)))j++;
        var term=lang==VideoLanguage.EN?key(text.substring(i,j)):EDGES.matcher(clean(text.substring(i,j))).replaceAll("");
        if(term.isEmpty())return null;
        int end=text.indexOf('\n',j);
        int start=text.lastIndexOf('\n',i-1)+1;
        String prefix=clean(text.substring(start,i));
        String sentence=clean(text.substring(start,end<0?text.length():end));
        int offset=prefix.isEmpty()?0:prefix.length()+1;
        while(offset<sentence.length()&&!Character.isLetterOrDigit(sentence.codePointAt(offset)))
            offset+=Character.charCount(sentence.codePointAt(offset));
        return new Selection(term,sentence,offset);
    }
    static double seconds(String s){
        double n=0;
        for(var part:s.replace(',','.').split(":")) n=n*60+Double.parseDouble(part);
        return n;
    }
    static List<Cue> parse(String text){
        List<Cue> cues=new ArrayList<>();
        var time=Pattern.compile("((?:\\d+:)?\\d{1,2}:\\d{2}[.,]\\d+)\\s*-->\\s*((?:\\d+:)?\\d{1,2}:\\d{2}[.,]\\d+).*");
        var lines=text.replace("\ufeff","").split("\\R");
        for(int i=0;i<lines.length;i++){
            var match=time.matcher(lines[i].strip());
            if(!match.matches())continue;
            double a=seconds(match.group(1)),b=seconds(match.group(2));
            var words=new StringJoiner(" ");
            while(i+1<lines.length && !lines[i+1].isBlank() && !lines[i+1].contains("-->"))words.add(lines[++i]);
            String line=clean(words.toString().replaceAll("<[^>]+>","").replace("&amp;","&").replace("&nbsp;"," "));
            if(b>a && b<=604800 && !line.isBlank())cues.add(new Cue(a,b,line));
        }
        cues.sort(Comparator.comparingDouble(Cue::start));
        return cues;
    }
    static final class Pause {
        boolean owned;
        boolean hold(boolean playing){if(!playing || owned)return false;owned=true;return true;}
        boolean saved(boolean success){if(!success || !owned)return false;owned=false;return true;}
        void reset(){owned=false;}
    }
    static String html(String s){
        return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");
    }
    static Map<?,?> post(String url,Map<?,?> req) throws IOException {
        var http=(HttpURLConnection)new URL(url).openConnection(Proxy.NO_PROXY);
        try{
            http.setConnectTimeout(1200);http.setReadTimeout(6000);http.setInstanceFollowRedirects(false);
            http.setRequestMethod("POST");http.setDoOutput(true);http.setRequestProperty("Content-Type","application/json");
            try(var os=http.getOutputStream()){os.write(Json.encode(req).getBytes(StandardCharsets.UTF_8));}
            if(http.getResponseCode()!=200)throw new IOException("HTTP "+http.getResponseCode());
            try(var in=http.getInputStream()){return Json.object(new String(in.readNBytes(1048576),StandardCharsets.UTF_8));}
        }finally{http.disconnect();}
    }
    interface Rpc { Object call(String action,Map<String,Object> args) throws IOException; }
    static Object anki(String action,Map<String,Object> args)throws IOException{
        var response=post("http://127.0.0.1:8765/",Map.of("action",action,"params",args,"version",6));
        if(!response.containsKey("error")||!response.containsKey("result"))throw new IOException("Проверьте AnkiConnect");
        if(response.get("error")!=null)throw new IOException(response.get("error").toString());
        return response.get("result");
    }
    static void save(Card card,Rpc rpc)throws IOException{save(card,rpc,VideoLanguage.EN);}
    static String identity(Card card,VideoLanguage lang){
        return "subnote_id_"+UUID.nameUUIDFromBytes(Json.encode(card.occurrence==0?List.of(lang.name(),card.deck,card.word,card.sentence):List.of(lang.name(),card.deck,card.word,card.sentence,card.occurrence))
            .getBytes(StandardCharsets.UTF_8)).toString().replace("-","");
    }
    private static String quoted(String value){
        return "\""+value.replace("\\","\\\\").replace("\"","\\\"").replace("*","\\*")+"\"";
    }
    private static String field(Map<?,?> fields,String name)throws IOException{
        if(fields.get(name) instanceof Map<?,?> f&&f.get("value") instanceof String v)return v;
        throw new IOException("Проверьте поля модели Anki");
    }
    static long save(Card card,Rpc rpc,VideoLanguage lang)throws IOException{
        return save(card,rpc,lang,0,"",false);
    }
    static String snapshot(Card c){return Json.encode(List.of(html(c.word),html(c.sentence),html(c.meaning),html(c.translated)));}
    static synchronized long save(Card card,Rpc rpc,VideoLanguage lang,long previous,String snapshot,boolean manual)throws IOException{
        if(card.word.isBlank()||card.meaning.isBlank()||card.deck.isBlank())throw new IOException("Заполните перевод и колоду");
        String model="Subnote "+lang.name()+"-RU";
        if(!(rpc.call("modelNames",Map.of()) instanceof List<?> models))throw new IOException("Проверьте AnkiConnect");
        if(!models.contains(model))rpc.call("createModel",Map.of("modelName",model,
            "inOrderFields",List.of("Word","Meaning","Sentence","Translation"),
            "css",".card {text-align:center; font:20px sans-serif; line-height:1.55}",
            "cardTemplates",List.of(Map.of("Name",lang==VideoLanguage.EN?"English → Русский":lang.label+" → Русский","Front","<b>{{Word}}</b><br>{{Sentence}}",
            "Back","{{FrontSide}}<hr id=answer><b>{{Meaning}}</b><br>{{Translation}}"))));
        rpc.call("createDeck",Map.of("deck",card.deck));
        var fields=Map.of("Word",html(card.word),"Meaning",html(card.meaning),"Sentence",html(card.sentence),"Translation",html(card.translated));
        String tag=identity(card,lang);
        if(models.contains(model)){
            // Include v1 notes which lack the contextual tag. Check actual
            // fields before accepting Anki's case-insensitive search results.
            String query=previous>0?"nid:"+previous:"tag:"+tag;
            if(previous==0&&card.occurrence==0)
                query+=" OR ("+quoted("note:"+model)+" "+quoted("deck:"+card.deck)+" "+quoted("Word:"+card.word)+")";
            if(!(rpc.call("findNotes",Map.of("query",query)) instanceof List<?> ids))throw new IOException("Не удалось проверить повтор");
            if(!ids.isEmpty()){
                if(!(rpc.call("notesInfo",Map.of("notes",ids)) instanceof List<?> notes))throw new IOException("Не удалось прочитать карточку");
                for(var value:notes){
                    if(!(value instanceof Map<?,?> note)||!(note.get("noteId") instanceof Number id)
                            ||!(note.get("fields") instanceof Map<?,?> existing))throw new IOException("Нет данных заметки");
                    if(!model.equals(note.get("modelName")))continue;
                    boolean linked=note.get("tags") instanceof List<?> tags&&tags.contains(tag);
                    if(previous>0){
                        if(id.longValue()!=previous)continue;
                    }else if(!linked){
                        if(card.occurrence!=0 || note.get("tags") instanceof List<?> labels &&
                                labels.stream().anyMatch(t->t.toString().startsWith("subnote_id_")))continue;
                        if(!field(existing,"Word").equals(fields.get("Word"))||
                                !field(existing,"Sentence").equals(fields.get("Sentence")))continue;
                    }
                    String remote=Json.encode(List.of(field(existing,"Word"),field(existing,"Sentence"),
                        field(existing,"Meaning"),field(existing,"Translation")));
                    if(!remote.equals(snapshot(card))){
                        if(!snapshot.isEmpty()&&!remote.equals(snapshot))
                            throw new IOException("Карточка изменена в Anki. Сверьте правки перед повтором.");
                        var changes=new LinkedHashMap<String,String>();
                        for(var f:fields.entrySet()){
                            String old=field(existing,f.getKey());
                            if(old.equals(f.getValue()))continue;
                            if(!snapshot.isEmpty()||manual&&linked&&f.getKey().equals("Meaning")
                                    ||f.getKey().equals("Translation")&&old.isBlank())
                                changes.put(f.getKey(),f.getValue());
                            else throw new IOException("Значения в Anki отличаются. Сверьте карточку.");
                        }
                        rpc.call("updateNoteFields",Map.of("note",Map.of("id",id.longValue(),"fields",changes)));
                    }
                    return id.longValue();
                }
            }
        }
        if(previous>0)throw new IOException("Связанная заметка Anki не найдена");
        var id=rpc.call("addNote",Map.of("note",Map.of("deckName",card.deck,"modelName",model,"fields",fields,
            "tags",List.of("subnote",tag),"options",Map.of("allowDuplicate",true,"duplicateScope","deck"))));
        if(!(id instanceof Number n) || n.longValue()<=0)throw new IOException("Anki не подтвердил запись");
        return n.longValue();
    }
}
