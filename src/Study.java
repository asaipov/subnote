import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

final class Study {
    record Cue(double start,double end,String text){}
    record Selection(String word,String sentence){}
    record Card(String word,String meaning,String sentence,String translated,String deck){}
    private static final Pattern SPACES=Pattern.compile("\\s+");
    private static final Pattern EDGES=Pattern.compile("^[^\\p{L}\\d]+|[^\\p{L}\\d]+$");
    static String clean(String s){return SPACES.matcher(s.strip()).replaceAll(" ");}
    static String key(String s){
        // Common token path. Keep Unicode and phrases on the original normalizer.
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(c>='a'&&c<='z'||c>='A'&&c<='Z'||c>='0'&&c<='9'||c=='\''&&i>0&&i<s.length()-1)continue;
            return EDGES.matcher(clean(s).toLowerCase(Locale.ROOT).replace('’','\'')).replaceAll("");
        }
        return s.toLowerCase(Locale.ROOT);
    }
    static Selection select(String text,int a,int b) {
        int i=Math.max(0,Math.min(text.length(),Math.min(a,b)));
        int j=Math.max(i,Math.min(text.length(),Math.max(a,b)));
        if(i==j && (i==text.length() || Character.isWhitespace(text.charAt(i))))return null;
        while(i<j && Character.isWhitespace(text.charAt(i)))i++;
        if(i==j && a!=b)return null;
        while(j>i && Character.isWhitespace(text.charAt(j-1)))j--;
        while(i>0 && !Character.isWhitespace(text.charAt(i-1)))i--;
        while(j<text.length() && !Character.isWhitespace(text.charAt(j)))j++;
        var term=key(text.substring(i,j));
        if(term.isEmpty())return null;
        int end=text.indexOf('\n',j);
        return new Selection(term,clean(text.substring(text.lastIndexOf('\n',i-1)+1,end<0?text.length():end)));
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
    static void save(Card card,Rpc rpc)throws IOException{
        if(card.word.isBlank()||card.meaning.isBlank()||card.deck.isBlank())throw new IOException("Заполните перевод и колоду");
        String model="Subnote EN-RU";
        if(!(rpc.call("modelNames",Map.of()) instanceof List<?> models))throw new IOException("Проверьте AnkiConnect");
        if(!models.contains(model))rpc.call("createModel",Map.of("modelName",model,
            "inOrderFields",List.of("Word","Meaning","Sentence","Translation"),
            "css",".card {text-align:center; font:20px sans-serif; line-height:1.55}",
            "cardTemplates",List.of(Map.of("Name","English → Русский","Front","<b>{{Word}}</b><br>{{Sentence}}",
            "Back","{{FrontSide}}<hr id=answer><b>{{Meaning}}</b><br>{{Translation}}"))));
        rpc.call("createDeck",Map.of("deck",card.deck));
        var fields=Map.of("Word",html(card.word),"Meaning",html(card.meaning),"Sentence",html(card.sentence),"Translation",html(card.translated));
        var id=rpc.call("addNote",Map.of("note",Map.of("deckName",card.deck,"modelName",model,"fields",fields,
            "tags",List.of("subnote"),"options",Map.of("allowDuplicate",false,"duplicateScope","deck"))));
        if(!(id instanceof Number n) || n.longValue()<=0)throw new IOException("Anki не подтвердил запись");
    }
}
