import java.util.*;

enum VideoLanguage {
    EN("Английский","English","Samantha"),
    DE("Немецкий","Deutsch","Anna"),
    KO("Корейский","한국어","Yuna");

    final String label,deck,voice,code;
    VideoLanguage(String label,String deck,String voice){
        this.label=label;this.deck=deck+"::Subnote";this.voice=voice;
        code=name().toLowerCase(Locale.ROOT);
    }
    String deckKey(){return this==EN?"subnoteDeck":"subnoteDeck."+code;}
    static VideoLanguage restore(String name){
        try{return valueOf(name);}catch(IllegalArgumentException ex){return EN;}
    }
    List<String> alternatives(Study.Selection selection){
        if(this==EN)return Lexicon.alternatives(selection);
        var choices=new LinkedHashSet<String>();
        String hint=hint(selection);
        if(!hint.isBlank())Collections.addAll(choices,hint.split(", "));
        String key=Study.key(selection.word());
        var rules=rules();
        String exact=rules.glossary.get(key);
        if(exact!=null)Collections.addAll(choices,exact.split(", "));
        choices.addAll(rules.separated(selection));
        choices.addAll(rules.lookup(key));
        return List.copyOf(choices);
    }
    private static final Map<VideoLanguage,List<String>> PHRASES=Map.of(
        DE,List.of("wie geht es|как дела", "am zug|ход", "ruf* … an|звонить", "steh* … auf|вставать"),
        KO,List.of("배* 고프*|хотеть есть","배* 고파*|хотеть есть","배* 고팠*|хотеть есть"));
    String lookup(Study.Selection selection){
        if(this==EN)return Lexicon.lookup(selection);
        String preview=hint(selection);
        if(!preview.isEmpty())return preview;
        return String.join(", ",rules().lookup(Study.key(selection.word())).stream().limit(2).toList());
    }
    private String hint(Study.Selection selection){
        String expression=ContextMeaning.expression(selection,PHRASES.getOrDefault(this,List.of()));
        if(!expression.isEmpty())return expression;
        var separated=rules().separated(selection);
        if(!separated.isEmpty())return String.join(", ",separated.stream().limit(2).toList());
        return rules().defaultGloss(Study.key(selection.word()));
    }
    String parts(Study.Selection pick){
        if(this!=DE)return "";
        var parts=rules().compound(Study.key(pick.word()));
        if(parts.isEmpty())return "";
        var detail=new StringJoiner(" · ");
        for(String part:parts){
            var senses=rules().lookup(part);
            if(!senses.isEmpty())detail.add(part+" — "+senses.get(0));
        }
        return detail.toString();
    }
    private WordResources rules(){return Resources.PROFILES.get(this);}
    private static final class Resources {
        static final Map<VideoLanguage,WordResources> PROFILES=Map.of(
            DE,new WordResources("de",GERMAN,List.of(),List.of()),
            KO,new WordResources("ko",KOREAN,List.of(PARTICLES),List.of("습니다","어요","아요","고","는","면","지")));
    }
    private static final String[] PARTICLES={"에서부터","에게서는","에게서","에게도","으로는","에서는","에서도","까지는",
        "들과","들이","들을","에서","에게","으로","에는","에도","까지","부터","한테","처럼","보다","만큼","이나",
        "은","는","이","가","을","를","에","도","와","과","의","로","만","들"};
    // Small offline glossary. Unknown words and sentences go to the matching model.
    private static final Map<String,String> GERMAN=glossary("""
        bank,bänke,bänken|банк, скамейка
        schloss,schlösser|замок
        umsteigen,umzusteigen|пересаживаться
        alles|всё
        ende|конец
        wurst|колбаса
        zwei|два
        hallo|привет
        guten morgen|доброе утро
        guten tag|добрый день
        auf wiedersehen|до свидания
        danke|спасибо
        vielen dank|большое спасибо
        heute|сегодня
        gestern|вчера
        jetzt|сейчас
        warum|почему
        wie viel|сколько
        zug,züge,zügen|поезд, ход
        haus,häuser,häusern,hauses|дом
        schule,schulen|школа
        freund,freunde,freunden|друг
        freundin,freundinnen|подруга
        buch,bücher,büchern|книга
        gehen,gehe,gehst,geht,ging,gingen,gegangen|идти
        kommen,komme,kommst,kommt,kam,gekommen|приходить
        schreiben,schreibe,schreibt,schrieb,geschrieben|писать
        lesen,lese,liest,gelesen|читать
        sehen,sehe,sieht,gesehen|видеть
        verstehen,verstehe,versteht,verstanden|понимать
        sprechen,spreche,spricht,gesprochen|говорить
        helfen,helfe,hilft,geholfen|помогать
        lernen,lerne,lernst,lernt,gelernt|учиться
        """);
    private static final Map<String,String> KOREAN=glossary("""
        배|корабль, живот, груша
        눈|глаз, снег
        못|не могу, гвоздь
        공부하다,공부하고,공부해요|изучать
        조국|родина
        당신|вы
        무엇|что
        위해|для, ради
        안녕하세요|здравствуйте
        안녕|привет
        감사합니다,고마워,고마워요|спасибо
        미안해요,미안해,죄송합니다|извините
        괜찮아요|всё в порядке
        사랑해,사랑해요|люблю
        오늘|сегодня
        어제|вчера
        내일|завтра
        지금|сейчас
        같이|вместе
        왜|почему
        어디|где
        언제|когда
        친구,친구들|друг
        학교|школа
        영화|фильм
        집|дом
        책|книга
        사람,사람들|человек
        시간|время
        한국어|корейский язык
        한국|Корея
        물|вода
        음식|еда
        먹다,먹어,먹어요,먹었어요,먹었습니다,먹었다,먹고|есть, кушать
        가다,가요,갔어요,갔다,갔습니다,가고|идти
        오다,와요,왔어요,왔다,왔습니다|приходить
        보다,봐요,봤어요,봤다,봤습니다,보러|смотреть
        배우다,배워요,배웠어요|учиться
        """);
    private static Map<String,String> glossary(String data){
        var result=new HashMap<String,String>();
        for(String row:data.lines().toList()){
            int bar=row.indexOf('|');
            String keys=row.substring(0,bar),value=row.substring(bar+1);
            for(String key:keys.split(","))result.put(key,value);
        }
        return Map.copyOf(result);
    }
}
