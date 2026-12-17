import java.util.*;
import javax.swing.*;
import java.util.concurrent.TimeUnit;
final class QualityTest {
    static void run()throws Exception{
        Tests.check(Lexicon.size()>55000);
        for(var pair:Map.of("children","дети","child","ребёнок","childhood","детство","birthdays","дни рождения",
            "celebrated","праздновать","enjoyed","наслаждаться","party","вечеринка","bank","берег").entrySet())
            Tests.check(Lexicon.lookup(new Study.Selection(pair.getKey(),"They celebrate a birthday party near the river bank.")).contains(pair.getValue()));
        Tests.check(Lexicon.lookup(new Study.Selection("bank","I deposited money at the bank.")).equals("банк"));
        Tests.check(Lexicon.lookup(new Study.Selection("nonsensicaltokenxyz","")).isEmpty());
        String mm=Json.encode(Map.of("responseStatus",200,"responseData",Map.of("translatedText","ошибка"),
            "matches",List.of(Map.of("segment","test","translation","ошибка"),Map.of("segment","test","translation","проверка"))));
        try{Translations.verified("test",mm);throw new AssertionError();}
        catch(java.io.IOException e){Tests.check(e.getMessage().contains("варианты"));}
        Tests.check(Speech.cleanHypothesis("*sings* our family [music]").equals("our family"));
        Tests.check(Speech.cleanHypothesis("She sings to me").equals("She sings to me"));
        var c=new Speech.Chunks(true);var high=new float[160];var low=new float[160];
        Arrays.fill(high,.02f);Arrays.fill(low,.0003f);
        for(int i=0;i<190;i++)c.add(high);
        Speech.Window end=null;for(int i=0;i<25;i++)end=c.add(low);
        Tests.check(end!=null&&end.end());
        var events=new ArrayList<Captions.Event>();
        var r=new Revision(new float[0],List.of(new Revision.Line(1,"We went went home"),new Revision.Line(2,"to have dinner")));
        r.publish("We went home to have dinner.",events::add);
        Tests.check(events.size()==2&&events.get(0).words().equals("We went home")&&events.get(1).words().equals("to have dinner."));
        r.publish("Some random hallucination.",events::add);
        Tests.check(events.size()==2);
        var frames=new ArrayList<Captions.Page>();
        var captions=new Captions(Captions.Mode.BALANCED,x->true,frames::add);
        captions.accept(Captions.Event.text(1,"We went went home","",true),600);
        captions.accept(Captions.Event.text(2,"to have dinner","",true),1600);
        int original=frames.size();
        for(var e:events)captions.accept(e,2600);
        Tests.check(frames.size()==original&&captions.transcript().equals("We went home\nto have dinner."));
        var tests=new java.util.concurrent.atomic.AtomicReference<Subnote>();
        SwingUtilities.invokeAndWait(()->{
            var app=new Subnote();tests.set(app);
            app.choose(new Study.Selection("children","Do you think children should celebrate their birthdays with a party?"));
            var b=Surface.button("Выбор",false,()->{});Tests.check(!b.isRolloverEnabled());
        });
        var result=new java.util.concurrent.atomic.AtomicReference<String>("");
        for(int i=0;i<80&&result.get().isEmpty();i++){
            TimeUnit.MILLISECONDS.sleep(10);SwingUtilities.invokeAndWait(()->result.set(tests.get().meaning.getText()));
        }
        Tests.check(result.get().equals("дети"));
    }
}
