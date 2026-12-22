import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import static java.nio.charset.StandardCharsets.UTF_8;

// Private English context is used only to rank senses on this device.
final class Lexicon {
    private static final Map<String,String> plural=Map.ofEntries(
        Map.entry("children","дети"),Map.entry("women","женщины"),Map.entry("men","мужчины"),
        Map.entry("people","люди"),Map.entry("feet","ступни"),Map.entry("teeth","зубы"),
        Map.entry("mice","мыши"),Map.entry("geese","гуси"),Map.entry("friends","друзья"),
        Map.entry("parents","родители"),Map.entry("kids","дети"),Map.entry("birthdays","дни рождения"));
    private static final Map<String,String> irregular=new HashMap<>();
    static {
        for(String row:("be am is was were are been being;have has had;do does did done;go went gone;"+
            "get got gotten;give gave given;say said;come came;know knew known;take took taken;see saw seen;"+
            "think thought;make made;keep kept;buy bought;bring brought;tell told;find found;leave left;"+
            "feel felt;begin began begun;meet met;run ran;eat ate eaten;write wrote written;hear heard;"+
            "speak spoke spoken;choose chose chosen;stand stood;grow grew grown;break broke broken;throw threw thrown;hang hung;pay paid;drive drove driven;fly flew flown;teach taught;win won;lose lost;understand understood").split(";")){
            String[] forms=row.split(" ");for(int i=1;i<forms.length;i++)irregular.put(forms[i],forms[0]);
        }
    }
    private static final class Data {
        static final Map<String,List<String>> words=load();
        private static Map<String,List<String>> load(){
            var map=new HashMap<String,List<String>>(80000);
            try(var in=Lexicon.class.getResourceAsStream("/dictionary.tsv.gz")){
                if(in==null)return Map.of();
                try(var reader=new BufferedReader(new InputStreamReader(new GZIPInputStream(in),UTF_8))){
                    for(String row;(row=reader.readLine())!=null;){
                        int i=row.indexOf('\t');
                        map.computeIfAbsent(row.substring(0,i),k->new ArrayList<>(1)).add(row.substring(i+1));
                    }
                }
            }catch(IOException e){return Map.of();}
            return map;
        }
    }
    static int size(){return Data.words.size();}
    static List<String> forms(String w){
        var all=new ArrayList<String>();all.add(w);
        if(w.contains(" "))return all;
        if(irregular.containsKey(w))all.add(irregular.get(w));
        if(w.endsWith("'s"))all.add(w.substring(0,w.length()-2));
        if(w.endsWith("ies")||w.endsWith("ied"))all.add(w.substring(0,w.length()-3)+"y");
        if(w.endsWith("s")&&!w.endsWith("ss"))all.add(w.substring(0,w.length()-1));
        if(w.endsWith("es"))all.add(w.substring(0,w.length()-2));
        if(w.length()>4&&(w.endsWith("ed")||w.endsWith("ing"))){
            var stem=w.substring(0,w.length()-(w.endsWith("ed")?2:3));
            all.add(stem);all.add(stem+"e");
            if(stem.length()>2&&stem.charAt(stem.length()-1)==stem.charAt(stem.length()-2))all.add(stem.substring(0,stem.length()-1));
        }
        return all;
    }
    record Answer(String text,List<String> options){
        Answer(String text){this(text,List.of());}
    }
    private static final Map<Study.Selection,Answer> cache=Collections.synchronizedMap(new LinkedHashMap<>(512,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<Study.Selection,Answer> entry){return size()>512;}
    });
    private static final Map<String,List<String>> curated=Map.ofEntries(
        Map.entry("light",List.of("свет","лёгкий","светлый","зажигать")),
        Map.entry("fine",List.of("в порядке","штраф","тонкий","прекрасный")),
        Map.entry("charge",List.of("заряжать","взимать плату","обвинение","плата","поручать")),
        Map.entry("bank",List.of("банк","берег")),
        Map.entry("match",List.of("матч","спичка","подходящая пара","соответствовать")),
        Map.entry("book",List.of("книга","забронировать")),
        Map.entry("run",List.of("бегать","управлять","работать")),
        Map.entry("spring",List.of("весна","родник","пружина")),
        Map.entry("right",List.of("правильный","право","правый","направо","прав")),
        Map.entry("miss",List.of("скучать по","упустить","пропустить","промахнуться")));
    static List<String> alternatives(Study.Selection selection){
        // A hint affects the instant preview only. Keep the candidate inventory
        // available even if a rule had a strong preference.
        var result=new LinkedHashSet<String>();
        var preview=answer(selection);
        if(!preview.text().isBlank())Collections.addAll(result,preview.text().split(",\\s+"));
        result.addAll(preview.options());
        for(String form:forms(Study.key(selection.word()))){
            result.addAll(curated.getOrDefault(form,List.of()));
            for(String row:Data.words.getOrDefault(form,List.of())){
                String[] fields=row.split("\t",-1);
                for(String gloss:fields[1].split("\\|")){
                    if(!gloss.isBlank())result.add(gloss);
                    if(result.size()>=24)return List.copyOf(result);
                }
            }
        }
        return List.copyOf(result);
    }
    static String lookup(Study.Selection selection){return answer(selection).text();}
    static Answer answer(Study.Selection selection){
        if(selection.sentence().length()>600)return find(selection);
        Answer hit=cache.get(selection);
        if(hit!=null)return hit;
        Answer result=find(selection);cache.put(selection,result);return result;
    }
    static void prepare(String line){
        if(line.length()>600)return;
        for(String word:line.split(" "))answer(new Study.Selection(Study.key(word),line));
    }
    private static final Set<String> NOUN_MARKERS=Set.of("a","an","the","my","his","her","your","our","their","this","that");
    private static final Set<String> VERB_MARKERS=Set.of("to","can","will","could","should","would","must","don't","didn't","they","we","you","i");
    private static Answer find(Study.Selection selection){
        String word=Study.key(selection.word());
        if(word.isBlank()||word.length()>80)return new Answer("");
        String sentence=Study.key(selection.sentence());
        var context=new HashSet<>(Arrays.asList(sentence.split("[^a-z']+")));
        String expression=Expressions.translate(word,context);
        if(!expression.isEmpty())return new Answer(expression);
        if(selection.sentence().matches("(?s).*\\bDocker\\b.*")&&word.equals("docker"))return new Answer("Docker");
        String base=forms(word).stream().filter(curated::containsKey).findFirst().orElse(word);
        // Use the clicked occurrence, not a determiner attached to another
        // occurrence of the same word elsewhere in the subtitle.
        String before=selection.sentence().substring(0,Math.max(0,Math.min(selection.offset(),selection.sentence().length()))).strip();
        String previous=Study.key(before.substring(before.lastIndexOf(' ')+1));
        boolean noun=NOUN_MARKERS.contains(previous);
        boolean verb=VERB_MARKERS.contains(previous);
        String exact=Sense.resolve(base,word,sentence,context);
        if(curated.containsKey(base)){
            var options=curated.get(base);
            if(noun!=verb){
                var pos=new LinkedHashSet<String>();
                var opposite=new HashSet<String>();
                for(String row:Data.words.getOrDefault(base,List.of())){
                    var fields=row.split("\t",-1);
                    if(fields[0].equals(noun?"n":"v"))Collections.addAll(pos,fields[1].split("\\|"));
                    if(fields[0].equals(noun?"v":"n"))Collections.addAll(opposite,fields[1].split("\\|"));
                }
                var supported=options.stream().filter(pos::contains).toList();
                // Missing POS metadata is not evidence that a gloss is incompatible.
                if(supported.size()==1&&opposite.contains(exact)&&!supported.contains(exact))
                    return new Answer(supported.get(0),options);
                if(exact.isEmpty()&&!supported.isEmpty()){
                    var ordered=new LinkedHashSet<>(supported);
                    ordered.addAll(options);
                    return new Answer(String.join(", ",ordered.stream().limit(2).toList()),List.copyOf(ordered));
                }
            }
            if(!exact.isEmpty())return new Answer(exact);
            return new Answer(String.join(", ",options.subList(0,2)),options);
        }
        if(!exact.isEmpty())return new Answer(exact);
        if(plural.containsKey(word))return new Answer(plural.get(word));
        List<String> senses=null;
        String lemma=word;
        for(String form:forms(word)){
            senses=Data.words.get(form);if(senses!=null){lemma=form;break;}
        }
        if(senses==null||lemma.isBlank())return new Answer("");
        context.remove(lemma);context.remove(word);
        int best=-1;var choices=new LinkedHashSet<String>();
        var candidates=new LinkedHashSet<String>();
        for(String entry:senses){
            String[] row=entry.split("\t",-1);
            int score=verb&&row[0].equals("v")||noun&&row[0].equals("n")?3:0;
            for(String hint:row[2].split(" "))if(!hint.isBlank()&&context.contains(hint))score+=5;
            if(score>best){candidates.clear();choices.clear();best=score;}
            if(score==best){
                var variants=row[1].split("\\|");
                choices.add(variants[0]);candidates.add(variants[0]);
                if(choices.size()<2&&variants.length>1)choices.add(variants[1]);
            }
        }
        return new Answer(String.join(", ",choices.stream().limit(2).toList()),
            candidates.size()>=2&&candidates.size()<=6?List.copyOf(candidates):List.of());
    }
    static boolean matches(Set<String> context,String... keys){
        for(String k:keys)if(context.contains(k))return true;
        return false;
    }
}
