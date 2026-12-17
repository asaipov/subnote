import java.util.*;

final class StreamingSpeedTest {
    static void run(){
        var d=Map.of("tokens",List.of(" last"," ","ve","ry"," "," ","good"," "),
                     "ys_probs",List.of(-.2,-1.,-.1,-.3,0.,0.,-.4,0.));
        Tests.check(Arrays.equals(LiveCheck.scores(d,3),new double[]{-.2,-.3,-.4}));
        Tests.check(LiveCheck.scores(d,4)==null);
        Tests.check(LiveCheck.scores(Map.of("tokens",List.of(" "), "ys_probs",List.of(0.)),1)==null);
        Tests.check(LiveCheck.scores(Map.of("tokens",List.of(" a"," ","b"), "ys_probs",List.of(0.,-.2,Double.NaN)),2)==null);
        Tests.check(!SpeechLanguage.complete("but")&&!SpeechLanguage.complete("program"));
        Tests.check(SpeechLanguage.complete("very"));
        for(String text:List.of("", " abc ", "6th", "don't","I'M","x'","'hi","the...","가족", "ещё","one\t two","we’re","a2'B")){
            String ref=text.strip().replaceAll("\\s+"," ").toLowerCase(Locale.ROOT).replace('’','\'')
                .replaceAll("^[^\\p{L}\\d]+|[^\\p{L}\\d]+$","");
            Tests.check(ref.equals(Study.key(text)));
        }
        var values=Json.object("{\"whole\":-123,\"fraction\":1.25,\"exp\":1e-2}");
        Tests.check(values.get("whole").equals(-123L)&&values.get("fraction").equals(1.25)&&values.get("exp").equals(.01));
        // Compare narrow and fallback paths with an unrestricted search.
        Random rng=new Random(22);
        var dictionary=List.of("you","should","not","I","yes","no","go","can","a","a","a","now");
        for(int trial=0;trial<200;trial++){
            List<String> past=new ArrayList<>();
            for(int i=0,n=65+rng.nextInt(75);i<n;i++)past.add(dictionary.get(rng.nextInt(dictionary.size())));
            var next=new ArrayList<>(past);
            for(int j=0;j<trial%32;j++){
                int i=rng.nextInt(next.size());
                switch(rng.nextInt(4)){
                    case 0 -> next.remove(i);
                    case 1 -> next.set(i,"can't");
                    case 2 -> next.add(i,"we're");
                    default -> next.set(i,"shouldn't");
                }
            }
            if(trial%4==0)next.add("shouldn't");
            int ref=Speech.Agreement.alignExpanded(past,next,0);
            Tests.check(ref==Speech.Agreement.aligned(past,next));
        }
    }
}
