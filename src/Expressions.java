import java.util.*;
import java.util.regex.*;

// Only expand a click. A drag is an exact user selection. Preserve the surface
// form for playback and cards, use the canonical form for dictionary matching.
final class Expressions {
    record Hit(int start,int end,String lemma){}
    private static final Map<String,String> meanings=new HashMap<>();
    private static final Set<String> SEPARABLE=Set.of("look up","pick up","turn down","turn off","turn on",
        "figure out","give up","put off","bring up","take off","try on","throw away","find out","call off","work out");
    private static final Set<String> OBJECT=Set.of("it","him","her","them","me","you","us");
    static {
        for(String row:("""
            make up|мириться, придумывать, составлять
            give up|бросить, отказаться
            look up|найти в справочнике
            look after|присматривать за
            look for|искать
            look forward to|ждать с нетерпением
            look into|разобраться в
            look out|осторожно
            run out of|исчерпать запас
            run into|случайно встретить
            come across|случайно наткнуться на
            come up with|придумать
            get along with|ладить с
            get rid of|избавиться от
            get used to|привыкнуть к
            get over|оправиться от
            put off|отложить
            put up with|мириться с
            turn down|отклонить
            turn off|выключить
            turn on|включить
            turn out|оказаться
            take off|снять, взлететь
            take care of|позаботиться о
            take part in|участвовать в
            find out|выяснить
            work out|разобраться, решить
            figure out|разобраться
            pick up|подобрать, забрать
            bring up|поднять тему
            carry on|продолжать
            set up|организовать, настроить
            call off|отменить
            try on|примерить
            throw away|выбросить
            break down|сломаться
            end up|в итоге оказаться
            show up|появиться
            grow up|вырасти
            hang out|проводить время вместе
            under the weather|нездоровится
            once in a while|время от времени
            by the way|кстати
            on the other hand|с другой стороны
            out of the blue|совершенно неожиданно
            a piece of cake|проще простого
            as soon as|как только
            in the long run|в долгосрочной перспективе
            """).strip().split("\n")){
            var pair=row.split("[|]");meanings.put(pair[0],pair[1]);
        }
    }
    private static final Pattern TOKEN=Pattern.compile("[a-zA-Z]+(?:['’][a-zA-Z]+)?");
    static final int RADIUS=72;
    static Hit at(String body,int offset){
        int from=Math.max(0,offset-RADIUS),to=Math.min(body.length(),offset+RADIUS);
        var m=TOKEN.matcher(body).region(from,to);
        var tokens=new ArrayList<String>();var starts=new ArrayList<Integer>();var ends=new ArrayList<Integer>();
        int clicked=-1;
        while(m.find()){
            if(m.start()<=offset&&offset<m.end())clicked=tokens.size();
            tokens.add(Study.key(m.group()));starts.add(m.start());ends.add(m.end());
        }
        if(clicked<0)return null;
        for(int i=Math.max(0,clicked-4);i<=clicked;i++){
            for(int j=Math.min(tokens.size(),i+5);j>Math.max(i+1,clicked);j--){
                int a=starts.get(i),b=ends.get(j-1);
                if(!body.substring(a,b).matches("[a-zA-Z’' \\t]+"))continue;
                String lemma=lemma(tokens.subList(i,j));
                if(lemma!=null){
                    if(j==i+3&&OBJECT.contains(tokens.get(i+1))&&clicked==i+1)continue;
                    return new Hit(a,b,lemma);
                }
            }
        }
        return null;
    }
    static String lemma(List<String> terms){
        if(terms.size()<2||terms.size()>5)return null;
        String suffix=" "+String.join(" ",terms.subList(1,terms.size()));
        for(String form:Lexicon.forms(terms.get(0))){
            if(meanings.containsKey(form+suffix))return form+suffix;
            if(terms.size()==3&&OBJECT.contains(terms.get(1))&&SEPARABLE.contains(form+" "+terms.get(2)))
                return form+" "+terms.get(2);
        }
        return null;
    }
    static String translate(String word,Set<String> near){
        String base=lemma(List.of(word.split(" ")));
        if(base==null)return "";
        if(base.equals("give up")&&Lexicon.matches(near,"never","don't","won't","can't","refuse","refused"))return "сдаваться";
        if(base.equals("turn down")&&Lexicon.matches(near,"music","radio","volume","sound","heat","tv"))return "убавить";
        if(base.equals("look up")&&Lexicon.matches(near,"sky","ceiling","stars","clouds"))return "поднять взгляд";
        if(base.equals("work out")&&Lexicon.matches(near,"gym","exercise","fitness"))return "тренироваться";
        return meanings.get(base);
    }
}
