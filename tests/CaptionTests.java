import java.util.*;
import static java.util.List.of;

final class CaptionTests {
    static void run(){
        for(var mode:Captions.Mode.values()){
            var draw=new ArrayList<Captions.Page>();
            var flow=new Captions(mode,s->s.length()<=50,draw::add);
            int i=0;
            for(String partial:of("and","as","asked","ask not")){
                flow.accept(Captions.Event.text(1,"",partial,false),i++*190);
            }
            Tests.check(draw.size()==(mode==Captions.Mode.INSTANT?4:0));
            Tests.check(flow.transcript().isEmpty());
            flow.accept(Captions.Event.text(1,"ask not","",false),900);
            Tests.check(mode==Captions.Mode.CINEMA ? draw.isEmpty() : draw.get(draw.size()-1).body().equals("ask not"));
            flow.accept(Captions.Event.text(1,"what your country can do for you.","",true),1100);
            Tests.check(draw.get(draw.size()-1).body().equals("ask not what your country can do for you."));
            int frames=draw.size();
            flow.accept(new Captions.Event(1,"Ask not what your country can do for you.","",true,true),1150);
            Tests.check(flow.transcript().startsWith("Ask not") && draw.size()==frames);
            flow.accept(Captions.Event.text(2,"Next line.","",true),2500);
            Tests.check(draw.get(draw.size()-1).body().equals("Next line."));
            Tests.check(flow.transcript().split("\n").length==2);
            Tests.check(!flow.transcript().contains("asked"));
        }
        var frames=new ArrayList<Captions.Page>();
        var cinema=new Captions(Captions.Mode.CINEMA,s->s.length()<80,frames::add);
        cinema.accept(Captions.Event.text(1,"this is","",false),10);
        cinema.tick(1000);Tests.check(frames.isEmpty());
        cinema.tick(1410);Tests.check(frames.size()==1);
        cinema.accept(Captions.Event.text(1,"first. Second.","",true),1510);
        Tests.check(frames.size()==1);
        cinema.tick(2300);cinema.tick(3300);
        Tests.check(frames.size()==3 && frames.get(2).body().equals("Second."));
        Tests.check(Captions.fitsTwoLines("one two three",7,String::length));
        Tests.check(!Captions.fitsTwoLines("one two three four",7,String::length));
        frames.clear();
        var stable=new Captions(Captions.Mode.BALANCED,s->s.length()<=8,frames::add);
        stable.accept(Captions.Event.text(0,"one","draft",false),100);
        stable.accept(Captions.Event.text(0,"two","oops",false),130);
        Tests.check(frames.size()==1 && frames.get(0).tail().isBlank());
        stable.tick(230);Tests.check(frames.get(1).body().equals("one two"));
        stable.accept(Captions.Event.text(0,"three","",true),400);
        stable.tick(729);
        Tests.check(frames.size()==2);
        stable.tick(730);
        Tests.check(frames.get(2).body().equals("three"));
        frames.clear();
        stable.accept(Captions.Event.text(1,"a b c","",true),1500);
        stable.accept(Captions.Event.text(1,"d e f","",true),1850);
        Tests.check(frames.get(frames.size()-1).body().equals("a b c"));
        stable.tick(2000);
        Tests.check(frames.get(frames.size()-1).body().equals("d e f"));
        var model=new Speech.Agreement(true);
        model.accept("look at",false);
        Tests.check(model.accept("look at the",false).equals("look"));
        Tests.check(model.accept("look at the book",true).equals("at the book"));
    }
}
