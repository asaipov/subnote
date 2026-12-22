import java.nio.file.*;
import java.util.concurrent.atomic.*;
import javax.swing.*;
import java.awt.*;

final class LatencyPaint {
    static long now(){return System.nanoTime()/1000000;}
    static final class Screen {
        final boolean buffered=GraphicsEnvironment.isHeadless();
        final Cinema.Subtitle view=new Cinema.Subtitle(){
            public boolean isShowing(){return buffered||super.isShowing();}
        };
        final JWindow window=buffered?null:new JWindow();
        final java.awt.image.BufferedImage image=buffered?new java.awt.image.BufferedImage(740,100,2):null;
        void draw(Captions.Page page){
            view.setText(page.body());
            if(buffered){
                Graphics2D g=image.createGraphics();
                try{g.setClip(0,0,740,100);view.paint(g);}
                finally{g.dispose();}
            }
        }
        final Captions captions;
        final Timer timer;
        volatile long origin=Long.MAX_VALUE;
        Screen(AudioStats stats){
            Subnote.area(view);
            Cinema.selectStyle(view,true);
            view.setBorder(BorderFactory.createEmptyBorder(2,12,2,12));
            view.setFont(Subnote.font(27,true));
            if(buffered)view.setSize(740,100);
            else{
            window.setFocusableWindowState(false);
            window.setAutoRequestFocus(false);
            window.getContentPane().setBackground(Color.DARK_GRAY);
            window.add(view);
            window.setSize(740,100);
            window.setLocationByPlatform(true);
            window.setVisible(true);
            }
            captions=new Captions(Captions.Mode.BALANCED,
                text->Captions.fitsTwoLines(text,700,view.getFontMetrics(view.getFont())::stringWidth),
                this::draw);
            captions.stats=stats;
            captions.trackPaint(()->false);
            view.afterPaint=clip->{
                String text=view.getText();long time=now();
                captions.painted(text,time,(a,b)->{
                    if(!view.visibleWord(clip,a,b))return false;
                    System.out.println((time-origin)+"\t"+text.substring(a,b));
                    return true;
                });
            };
            timer=new Timer(30,e->captions.tick(now()));
            timer.start();
        }
        void close(){timer.stop();if(window!=null)window.dispose();}
    }
    public static void main(String[] args)throws Exception{
        var stats=new AudioStats();
        byte[] raw=Files.readAllBytes(Path.of(args[0]));
        int seconds=Integer.parseInt(args[1]);
        if(seconds<1||seconds*64000L>raw.length)throw new IllegalArgumentException();
        try(var n=new Nemotron(new Nemotron.Config(true,"",false,true,false,false,VideoLanguage.EN),AudioProfile.DEFAULT,stats)){
            var screen=new AtomicReference<Screen>();
            SwingUtilities.invokeAndWait(()->screen.set(new Screen(stats)));
            var ui=screen.get();
            try{
                var pub=new Nemotron.Publisher(false,false,e->{
                    long sent=now();
                    SwingUtilities.invokeLater(()->ui.captions.accept(e,now(),sent));
                });
                var feed=new AudioFeed(stats);
                var signal=new Speech.Signal();
                var pcm=new Soak.Paced(new byte[][]{raw},seconds){
                    public int read(byte[] b,int at,int len)throws java.io.IOException{
                        return super.read(b,at,Math.min(1280,len));
                    }
                };
                ui.origin=pcm.start;
                var pump=Media.work.submit(()->feed.pump(pcm,false,signal));
                try{n.run(feed,()->false,signal,pub,true);pump.get();}
                finally{feed.close();pump.cancel(true);}
                Thread.sleep(3000);
            }finally{
                SwingUtilities.invokeAndWait(ui::close);
                System.err.printf("painted=%d skipped=%d queued=%d overloaded=%s%n",
                    stats.painted,stats.skippedWords,stats.queuePeakMs,stats.overloaded);
            }
        }
    }
}
