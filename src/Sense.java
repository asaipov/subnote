import java.util.*;

final class Sense {
    private static boolean any(Set<String> context,String hints){
        return Lexicon.matches(context,hints.split(" "));
    }
    static String resolve(String base,String word,String sentence,Set<String> c){
        String line=" "+sentence+" ";
        switch(base){
            case "bank":
                if(any(c,"river lake water shore stream canal steep sandy"))return word.equals("banks")?"берега":"берег";
                if(any(c,"loan money deposit deposited account cash credit savings card"))return word.equals("banks")?"банки":"банк";
                break;
            case "party":
                if(any(c,"birthday birthdays celebrate invited dance"))return "вечеринка";
                if(any(c,"election elected political labour government"))return "партия";
                break;
            case "miss":
                if(any(c,"bus train flight deadline meeting plane concert sunrise show class event opportunity chance"))return "пропустить";
                if(any(c,"point meaning idea joke jokes"))return "упустить суть";
                if(any(c,"target shot goal"))return "промахнуться";
                if(any(c,"him her you family them home place friends parents childhood mom dad dog school sister brother"))return "скучать по";
                break;
            case "light":
                if(any(c,"blue green brown yellow grey gray pink colour color"))return "светлый";
                if(any(c,"suitcase backpack bag heavy jacket weight carry feather luggage"))return "лёгкий";
                if(any(c,"lamp switch bulb sunlight off turn window shines"))return "свет";
                if(line.contains("to light "))return "зажечь";
                break;
            case "fine":
                if(any(c,"paid pay parking ticket speeding court"))return "штраф";
                if(any(c,"dust layer line thread hair sand silk powder"))return "тонкий";
                if(any(c,"thanks feel feeling i'm we're doing it's"))return "в порядке";
                break;
            case "book":
                if(any(c,"flight room table hotel tickets appointment seats")&&!line.contains("a book "))return "забронировать";
                if(any(c,"reading read author pages library wrote"))return "книга";
                break;
            case "match":
                if(any(c,"lit flame fire struck candle"))return "спичка";
                if(any(c,"won football tennis soccer game team lost"))return "матч";
                if(line.contains("perfect match "))return "подходящая пара";
                break;
            case "right":
                if(line.contains("turn right ")||line.contains("turned right "))return "направо";
                if(line.contains("right to "))return "право";
                if(any(c,"hand eye arm leg side ear foot shoulder"))return "правый";
                if(any(c,"answer solution decision choice thing"))return "правильный";
                if(any(c,"absolutely you're were he's she's"))return "прав";
                break;
            case "run":
                if(any(c,"miles marathon kilometers jogging park race"))return "бегать";
                if(any(c,"shop company business restaurant store team hotel"))return "управлять";
                if(any(c,"computer linux windows mac program application software"))return "работать";
                break;
            case "spring":
                if(any(c,"water drank mountain stream fresh"))return "родник";
                if(any(c,"clock mattress coil broke metal"))return "пружина";
                if(any(c,"summer autumn winter every next last march"))return "весна";
                break;
            case "charge":
                if(any(c,"battery phone laptop device car tablet"))return "заряжать";
                if(any(c,"judge court dropped criminal police"))return "обвинение";
                if(any(c,"much delivery hour fee per"))return "взимать плату";
                break;
            case "can":
                if(line.matches(".* (i|we|they|he|she|you) can .*"))return "мочь";
                if(line.contains("can of "))return "банка";
                break;
        }
        return "";
    }
}
