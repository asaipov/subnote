import javax.swing.*;
import java.awt.event.*;
import java.awt.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

final class OverlayTest {
    static void scroll()throws Exception{
        var overlay=new AtomicReference<Subnote>();
        var display=new AtomicReference<Captions>();
        SwingUtilities.invokeAndWait(()->{
            var app=new Subnote();overlay.set(app);display.set(app.newDisplay());
            for(int i=1;i<=26;i++)app.publish(display.get(),Captions.Event.text(i,"Another line in the transcript "+i,"",true),0);
            app.history.doClick(0);AppearanceTest.render(app.root,820,350);
        });
        var app=overlay.get();
        SwingUtilities.invokeAndWait(()->{
            Tests.check(app.log.nearBottom());
            app.publish(display.get(),Captions.Event.text(27,"More words","",true),0);
            AppearanceTest.render(app.root,820,350);
        });
        SwingUtilities.invokeAndWait(()->{
            Tests.check(app.log.nearBottom());
            app.log.scroll.getVerticalScrollBar().setValue(97);
            app.publish(display.get(),Captions.Event.text(28,"New words","",true),0);
            AppearanceTest.render(app.root,820,350);
        });
        SwingUtilities.invokeAndWait(()->{
            Tests.check(app.log.scroll.getVerticalScrollBar().getValue()==97);
            app.log.scroll.getVerticalScrollBar().setValue(99999);
            app.publish(display.get(),Captions.Event.text(29,"Last line","",true),0);
            AppearanceTest.render(app.root,820,350);
        });
        SwingUtilities.invokeAndWait(()->Tests.check(app.log.nearBottom()&&app.archive.getText().endsWith("Last line")));
    }
    static void run()throws Exception{
        scroll();
        SwingUtilities.invokeAndWait(()->{
            var app=new Subnote();
            app.status("example",true);
            var menu=java.util.Arrays.stream(app.actions().getComponents()).filter(c->c instanceof JMenuItem)
                    .map(c->((JMenuItem)c).getText()).toList();
            Tests.check(menu.size()==4&&menu.get(0).equals("Мои карточки")&&menu.get(1).equals("Настройки…")
                    &&menu.get(2).endsWith("тема")&&menu.get(3).equals("Завершить Subnote"));
            var display=app.newDisplay();
            app.history.doClick(0);
            AppearanceTest.render(app.root,820,354);
            app.publish(display,Captions.Event.text(1,"one","",true),0);
            Tests.check(app.archive.getText().equals("one")&&app.text.getText().equals("one"));
            app.publish(display,Captions.Event.text(2,"two","",true),0);
            Tests.check(app.archive.getText().equals("one\ntwo")&&app.text.getText().contains("two"));
            app.archive.select(0,3);
            app.publish(display,Captions.Event.text(3,"three","",true),0);
            Tests.check(app.archive.getSelectedText().equals("one")&&app.archive.getText().endsWith("three"));
            app.log.change(1,"first","",false);
            Tests.check(app.archive.getSelectedText().equals("one"));
            app.archive.select(0,0);app.log.release();
            Tests.check(app.archive.getText().equals("first\ntwo\nthree"));
            app.history.doClick(0);app.history.doClick(0);
            Tests.check(app.archive.getText().equals(display.transcript())&&app.stamps.times.size()==3);
            Tests.check(OverlayDrag.background(app.header,null)&&!OverlayDrag.background(app.listen,null)
                    &&!OverlayDrag.background(app.log.scroll.getVerticalScrollBar(),null));
            app.text.setSize(300,90);
            var clicks=new AtomicInteger();
            app.text.addMouseListener(new MouseAdapter(){public void mousePressed(MouseEvent e){clicks.incrementAndGet();}});
            app.text.dispatchEvent(new MouseEvent(app.text,MouseEvent.MOUSE_PRESSED,1,0,290,85,1,false,MouseEvent.BUTTON1));
            app.text.dispatchEvent(new MouseEvent(app.text,MouseEvent.MOUSE_RELEASED,2,0,290,85,1,false,MouseEvent.BUTTON1));
            Tests.check(clicks.get()==0);
            app.choose(new Study.Selection("children","Do children like music?"));
            app.publish(display,Captions.Event.text(4,"four","",true),0);
            Tests.check(app.archive.getText().endsWith("four")&&app.text.getText().contains("four"));
            app.fitReading(820,410);int shortH=app.detail.getPreferredSize().height;
            app.term.setText("We discussed this in the interview yesterday. ".repeat(3));
            app.meaning.setText("Мы обсуждали этот вопрос во время вчерашнего интервью. ".repeat(3));
            app.info.setText("Вариант перевода");app.fitReading(820,410);
            AppearanceTest.render(app.detail,app.detail.getPreferredSize().width,app.detail.getPreferredSize().height);
            Tests.check(app.detail.getPreferredSize().height>shortH&&app.detail.getWidth()>500);
            Tests.check(!app.readingScroll.getVerticalScrollBar().isVisible());
            Tests.check(app.meaning.getHeight()>=app.meaning.getFontMetrics(app.meaning.getFont()).getHeight()*2);
            app.meaning.setText("длинная фраза ".repeat(170));app.fitReading(820,410);
            AppearanceTest.render(app.detail,app.detail.getPreferredSize().width,app.detail.getPreferredSize().height);
            Tests.check(app.detail.getHeight()<=410&&app.readingScroll.getVerticalScrollBar().isVisible());
            Tests.check(app.add.getWidth()>0&&app.add.getHeight()>0&&app.add.isVisible());
        });
        controls();
        SwingUtilities.invokeAndWait(OverlayTest::historySelection);
        placement();
    }
    static void controls()throws Exception{
        SwingUtilities.invokeAndWait(()->{
            var app=new Subnote();
            Tests.check(app.listen.getText().equals("Включить субтитры"));
            Tests.check(app.listen.getAccessibleContext().getAccessibleName().equals(app.listen.getText()));
            var buttons=java.util.Arrays.stream(app.dock.getComponents()).filter(c->c instanceof JButton).toList();
            Tests.check(buttons.equals(java.util.List.of(app.listen,app.history,app.more)));
            app.text.setText("A few more words");
            for(int width:new int[]{470,820,1240}){
                app.hoverControls(false);
                AppearanceTest.render(app.root,width,184);
                var original=app.dock.getBounds();
                var bounds=app.corner.getBounds();
                Tests.check(bounds.width>=18&&original.width<=width-2*bounds.width);
                var positions=java.util.Arrays.stream(app.dock.getComponents()).map(c->c.getBounds()).toList();
                for(boolean inside:new boolean[]{true,false,true,false}){
                    app.hoverControls(inside);
                    AppearanceTest.render(app.root,width,184);
                    Tests.check(original.equals(app.dock.getBounds())&&bounds.equals(app.corner.getBounds()));
                    Tests.check(positions.equals(java.util.Arrays.stream(app.dock.getComponents()).map(c->c.getBounds()).toList()));
                }
                Cinema.listeningState(app.listen,true,false,false,false);
                AppearanceTest.render(app.root,width,184);
                Tests.check(app.listen.getText().equals("Остановить")&&original.equals(app.dock.getBounds()));
                Cinema.listeningState(app.listen,true,true,false,false);
                Tests.check(!app.listen.isEnabled());
                Cinema.listeningState(app.listen,false,false,false,false);
                Tests.check(app.listen.isEnabled());
            }
            app.history.doClick(0);
            app.archive.setText("one two three four");
            for(boolean dark:new boolean[]{true,false}){
                app.applyTheme(dark);
                AppearanceTest.render(app.root,820,344);
                Tests.check(app.archive.isOpaque()&&app.drawer.isOpaque()&&app.archive.getBackground().getAlpha()==255);
                var bounds=app.drawer.getBounds();
                Object mark=null;
                for(int pos:new int[]{1,5,9,15,1}){
                    try{
                        var glyph=app.archive.modelToView2D(pos);
                        app.archive.dispatchEvent(new MouseEvent(app.archive,MouseEvent.MOUSE_MOVED,0,0,(int)glyph.getX()+1,(int)glyph.getCenterY(),0,false));
                        var entries=app.archive.getHighlighter().getHighlights();
                        Tests.check(entries.length==1&&entries[0].getStartOffset()<=pos&&entries[0].getEndOffset()>pos);
                        Tests.check(mark==null||entries[0]==mark);mark=entries[0];
                        var image=AppearanceTest.render(app.root,820,344);
                        Tests.check(app.drawer.getBounds().equals(bounds)&&(image.getRGB(app.drawer.getX()+35,95)>>>24)==255);
                    }catch(javax.swing.text.BadLocationException e){throw new AssertionError(e);}
                }
                app.archive.dispatchEvent(new MouseEvent(app.archive,MouseEvent.MOUSE_EXITED,0,0,-1,-1,0,false));
            }
        });
    }
    private static void mouse(Subnote app,Component target,int event,Point local){
        Point root=SwingUtilities.convertPoint(target,local,app.root);
        var actual=SwingUtilities.getDeepestComponentAt(app.root,root.x,root.y);
        Tests.check(actual==target);
        int mods=event==MouseEvent.MOUSE_RELEASED?0:MouseEvent.BUTTON1_DOWN_MASK;
        int button=event==MouseEvent.MOUSE_DRAGGED?MouseEvent.NOBUTTON:MouseEvent.BUTTON1;
        actual.dispatchEvent(new MouseEvent(actual,event,System.currentTimeMillis(),mods,local.x,local.y,
                root.x,root.y,1,false,button));
    }
    private static void historySelection(){
        var app=new Subnote();
        var cap=app.newDisplay();
        app.publish(cap,Captions.Event.text(1,"First thank you very much","",true),0);
        app.publish(cap,Captions.Event.text(2,"That is the end of the speaking test","",true),0);
        app.history.doClick(0);
        AppearanceTest.render(app.root,1180,338);
        var before=app.drawer.getBounds();
        var field=app.archive;
        Tests.check(SwingUtilities.isDescendingFrom(field,app.root)&&!(field instanceof OverlayDrag.Area));
        try{
            // Start in the space just before "thank", then cross the line break.
            var start=field.modelToView2D(5);
            var end=field.modelToView2D(field.getText().indexOf(" is"));
            var a=new Point((int)start.getX()+1,(int)start.getCenterY());
            var b=new Point((int)end.getX(),(int)end.getCenterY());
            Tests.check(Words.hit(field,a)<0);
            mouse(app,field,MouseEvent.MOUSE_PRESSED,a);
            mouse(app,field,MouseEvent.MOUSE_DRAGGED,b);
            mouse(app,field,MouseEvent.MOUSE_RELEASED,b);
            Tests.check("thank you very much\nThat".equals(field.getSelectedText()));
            Tests.check("thank you very much that".equals(app.term.getText()));
            var lines=TranslationPopup.selection(field,app.root);
            Tests.check(lines!=null&&lines.first().y<lines.last().y&&lines.first().x>before.x);
            AppearanceTest.render(app.root,1180,338);
            Tests.check(before.equals(app.drawer.getBounds()));
            var cross=app.closeHistory;
            var center=new Point(cross.getWidth()/2,cross.getHeight()/2);
            mouse(app,cross,MouseEvent.MOUSE_PRESSED,center);
            mouse(app,cross,MouseEvent.MOUSE_RELEASED,center);
            Tests.check(!app.drawer.isVisible()&&!app.history.isSelected()&&field.getSelectedText()==null);
            app.history.doClick(0);
            Tests.check(app.drawer.isVisible()&&app.archive.getText().contains("thank you"));
            app.history.doClick(0);
            Tests.check(!app.drawer.isVisible());
            app.text.setText("thank you very much\nThat is the end of the speaking test");
            app.text.select(0,9);
            AppearanceTest.render(app.root,820,338);
            var main=TranslationPopup.selection(app.text,app.root);
            var second=app.text.modelToView2D(20).getBounds();
            Tests.check(main!=null&&main.last().getMaxY()>=SwingUtilities.convertRectangle(app.text,second,app.root).getMaxY());
        }catch(javax.swing.text.BadLocationException e){throw new AssertionError(e);}
    }
    private static void placement(){
        var size=new Dimension(490,188);
        var screen=new Rectangle(0,30,1322,650);
        var phrase=new Rectangle(158,370,367,32);
        var line=new TranslationPopup.Anchor(phrase,phrase);
        var card=TranslationPopup.place(screen,line,size);
        Tests.check(card.below()&&card.bounds().y==408&&card.bounds().x+card.tip()==341);
        var lower=TranslationPopup.place(screen,line.offset(0,200),size);
        Tests.check(!lower.below()&&lower.bounds().getMaxY()==564&&screen.contains(lower.bounds()));
        var wrapped=new TranslationPopup.Anchor(new Rectangle(970,198,217,22),new Rectangle(960,220,75,22));
        var last=TranslationPopup.place(screen,wrapped,size);
        Tests.check(last.below()&&last.bounds().y==248&&last.bounds().x+last.tip()==997);
        var dock=new Rectangle(274,539,394,40);
        var clear=TranslationPopup.place(screen,line,size,dock);
        Tests.check(!clear.below()&&!clear.bounds().intersects(dock)&&clear.bounds().getMaxY()==364);
        var cross=new Rectangle(1190,265,36,34);
        var shift=TranslationPopup.place(screen,wrapped.offset(0,245),size,cross);
        Tests.check(!shift.below()&&!shift.bounds().intersects(cross)&&screen.contains(shift.bounds()));
        var secondScreen=new Rectangle(-1440,-200,1440,840);
        var atEdge=TranslationPopup.place(secondScreen,line.offset(-1690,-500),size);
        Tests.check(secondScreen.contains(atEdge.bounds())&&atEdge.tip()>=24);
    }
}
