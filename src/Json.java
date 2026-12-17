import java.util.*;

final class Json {
    static String encode(Object x) {
        if (x==null || x instanceof Number || x instanceof Boolean) return String.valueOf(x);
        if (x instanceof Map<?,?> m) {
            var out=new StringJoiner(",","{","}");
            m.forEach((k,v)->out.add(encode(k)+":"+encode(v)));
            return out.toString();
        }
        if (x instanceof Iterable<?> values) {
            var out=new StringJoiner(",","[","]");
            for (var v:values) out.add(encode(v));
            return out.toString();
        }
        var b=new StringBuilder("\"");
        for(char c:x.toString().toCharArray()){
            if(c=='"' || c=='\\') b.append('\\').append(c);
            else if(c<32) b.append(String.format("\\u%04x",(int)c));
            else b.append(c);
        }
        return b.append('"').toString();
    }
    private static boolean integer(String s){
        int i=s.startsWith("-")?1:0;
        if(i==s.length())return false;
        for(;i<s.length();i++)if(s.charAt(i)<'0'||s.charAt(i)>'9')return false;
        return true;
    }
    private final String s;
    private int pos;
    private Json(String s){this.s=s;}
    static Map<?,?> object(String s) {
        var parser=new Json(s);
        var obj=parser.value(0);
        parser.space();
        if(parser.pos!=s.length() || !(obj instanceof Map<?,?> m)) throw new IllegalArgumentException("Invalid JSON");
        return m;
    }
    private void space(){while(pos<s.length() && s.charAt(pos)<=' ') pos++;}
    private boolean take(char c){space();if(pos<s.length() && s.charAt(pos)==c){pos++;return true;}return false;}
    private void expect(char c){if(!take(c)) throw new IllegalArgumentException("Invalid JSON");}
    private String string(){
        expect('"'); var b=new StringBuilder();
        while(true){
            char c=s.charAt(pos++);
            if(c=='"')return b.toString();
            if(c=='\\'){
                c=s.charAt(pos++);
                if(c=='u'){c=(char)Integer.parseInt(s.substring(pos,pos+4),16);pos+=4;}
                else c="\"\\/\b\f\n\r\t".charAt("\"\\/bfnrt".indexOf(c));
            }
            b.append(c);
        }
    }
    private Object value(int depth){
        if(depth>40)throw new IllegalArgumentException("JSON depth");
        space();
        if(s.charAt(pos)=='"')return string();
        if(take('{')){
            var m=new LinkedHashMap<String,Object>();
            if(!take('}')){
                do{var key=string();expect(':');m.put(key,value(depth+1));}while(take(','));
                expect('}');
            }
            return m;
        }
        if(take('[')){
            var a=new ArrayList<>();
            if(!take(']')){do{a.add(value(depth+1));}while(take(','));expect(']');}
            return a;
        }
        int begin=pos;
        while(pos<s.length() && ",]} \t\r\n".indexOf(s.charAt(pos))<0)pos++;
        String raw=s.substring(begin,pos);
        return switch(raw){
            case "null" -> null;
            case "true" -> true;
            case "false" -> false;
            default -> {if(integer(raw)) yield Long.valueOf(raw);yield Double.valueOf(raw);}
        };
    }
}
