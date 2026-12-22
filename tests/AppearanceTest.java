import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.time.*;
import java.util.prefs.Preferences;

final class AppearanceTest {
    static void layout(Container c){
        c.doLayout();for(var child:c.getComponents())if(child instanceof Container cc)layout(cc);
    }
    static BufferedImage render(JPanel panel,int width,int height){
        panel.setSize(width,height);
        for(int i=0;i<3;i++)layout(panel);
        var image=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
        var g=image.createGraphics();panel.printAll(g);g.dispose();return image;
    }
    static JButton findButton(Container parent,String label){
        for(Component child:parent.getComponents()){
            if(child instanceof JButton b&&label.equals(b.getText()))return b;
            if(child instanceof Container c){
                JButton result=findButton(c,label);
                if(result!=null)return result;
            }
        }
        return null;
    }
    // Pump Swing callbacks while the background storage queue completes.
    static void await(java.util.function.BooleanSupplier ready){
        if(ready.getAsBoolean())return;
        var loop=Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        long deadline=System.nanoTime()+5_000_000_000L;
        var poll=new Timer(5,e->{if(ready.getAsBoolean()||System.nanoTime()>=deadline)loop.exit();});
        poll.start();
        try{loop.enter();}finally{poll.stop();}
        Tests.check(ready.getAsBoolean());
    }
    static void run()throws Exception{
        var dir=Files.createTempDirectory("subnote-ui");
        var db=new Deck(dir.resolve("mock.sqlite"));
        var prefs=Preferences.userRoot().node("subnote-ui-test-"+System.nanoTime());
        try{
            SwingUtilities.invokeAndWait(()->{
                try{
                    for(boolean dark:new boolean[]{false,true}){
                        var app=new Subnote();
                        prefs.putBoolean("night",dark);prefs.putInt("subtitleSize",36);prefs.putInt("textShade",37);
                        app.restoreAppearance(prefs);
                        Tests.check(Surface.dark==dark&&app.text.getFont().getSize()==36&&app.text.shade==37);
                        app.text.setText("");app.updateDock(Long.MAX_VALUE);
                        var image=render(app.root,470,180);
                        Tests.check(app.dock.isVisible()&&app.notice.isVisible()&&app.notice.getText().equals("Subnote"));
                        Tests.check((image.getRGB(100,65)>>>24)==3&&app.dock.clear);
                        Tests.check(app.more.getWidth()>0&&app.more.getY()+app.more.getHeight()<=app.dock.getHeight());
                        app.status("Test failure",true);app.updateDock(Long.MAX_VALUE);
                        Tests.check(!app.header.getComponent(0).isVisible()&&app.notice.getText().equals("Подробнее")&&app.notice.getToolTipText().equals("Test failure"));
                        Tests.check(app.more.getClientProperty("unread")==null);
                        var options=new Options(new Options.Values(Captions.Mode.BALANCED,Captions.Engine.restore("WHISPER"),true,"Словарь",
                            Deck.Target.LOCAL,"test",dark,26,70),0,false);
                        Tests.check(java.util.Arrays.stream(options.nav).map(javax.swing.JButton::getText).toList()
                            .equals(java.util.List.of("Основные","Субтитры","Перевод","Карточки","Звук")));
                        for(int i=0;i<options.nav.length;i++){
                            options.select(i);render(options.root,752,608);
                            Tests.check(options.nav[i].isSelected()&&options.body.getHeight()>380);
                            for(var child:options.body.getComponents())Tests.check(child.getY()+child.getHeight()<=options.body.getHeight());
                        }
                        options.engine=Captions.Engine.NEMOTRON;options.select(1);
                        options.terms.setText("Docker, New York");render(options.root,752,608);
                        for(var child:options.body.getComponents())Tests.check(child.getY()+child.getHeight()<=options.body.getHeight());
                        Tests.check(findButton(options.body,"FP16 · 560 мс")==null);
                        prefs.putBoolean("nemoHalf",true);prefs.putBoolean("nemoQuality",true);
                        Tests.check(Nemotron.Config.restore(prefs).fp16()==Nemotron.halfAvailable());
                        prefs.putBoolean("nemoHalf",false);
                        Tests.check(!Nemotron.Config.restore(prefs).fp16());
                        if(Nemotron.available()){
                            var int8=findButton(options.body,"INT8 · 160 мс");
                            var half=findButton(options.body,"FP16 · 160 мс");
                            Tests.check(int8!=null&&(half!=null)==Nemotron.halfAvailable());
                            if(half!=null){
                                half.doClick(0);
                                Tests.check(half.isSelected()&&options.half);
                                int8.doClick(0);
                                Tests.check(!half.isSelected()&&!options.half);
                            }
                        }
                        options.terms.setText("аудио");options.accept();Tests.check(!options.accepted&&options.tab==1);
                        options.terms.setText("New York");
                        options.name.setText("   ");options.accept();Tests.check(!options.accepted&&options.tab==3);
                        options.name.setText("Study");options.accept();Tests.check(options.accepted);
                        var name=dark?"dark":"light";
                        var entry=new Study.Card("miss","скучать","I miss you.","Я скучаю.",name);
                        db.save(entry,Deck.Target.LOCAL,Study::anki);
                        var r=new Review(db,name);
                        await(()->r.body.getComponentCount()>0);
                        render(r.root,764,508);r.overview();await(()->r.counts!=null);
                        Tests.check(r.counts[0]==1);r.advance();await(()->"question".equals(r.screen));
                        Tests.check(r.screen.equals("question")&&r.plans==null);
                        r.grade(1);Tests.check(db.grades(name,0)[1]==0);
                        r.advance();render(r.root,764,508);
                        Tests.check(r.screen.equals("answer")&&r.plans.length==4);
                        long offset=r.plans[2].interval().toMillis();long before=System.currentTimeMillis();
                        r.advance();await(()->"done".equals(r.screen));long after=System.currentTimeMillis();
                        var saved=db.list(name).get(0);
                        Tests.check(saved.due()>=before+offset&&saved.due()<=after+offset);
                        Tests.check(r.screen.equals("done")&&db.grades(name,0)[2]==1);
                        db.edit(saved,new Study.Card("miss","скучать по","I miss you.","Я скучаю.",name));
                        Tests.check(db.list(name).get(0).state().equals(saved.state()));
                        Tests.check(Review.counts(db.list(name),Long.MAX_VALUE)[1]==1);
                        r.stats();await(()->r.body.getComponentCount()>0);render(r.root,764,508);r.editor(saved);render(r.root,764,508);r.browse();render(r.root,764,508);
                        r.close();
                    }
                }catch(Exception e){throw new AssertionError(e);}
            });
        }finally{
            prefs.removeNode();try(var files=Files.list(dir)){for(var p:files.toList())Files.delete(p);}Files.delete(dir);
        }
    }
}
