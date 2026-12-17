import java.nio.file.*;
import java.util.*;
import java.awt.image.BufferedImage;
import javax.swing.SwingUtilities;

// Offline integration checks. Input is mono float32 LE at 16 kHz, not a WAV.
public class LiveReplay {
    static void paint(){
        var view=new Cinema.Subtitle(){
            public boolean isShowing(){return true;}
        };
        view.setSize(480,90);
        view.setFont(new java.awt.Font("Monospaced",java.awt.Font.PLAIN,20));
        var captions=new Captions(Captions.Mode.BALANCED,s->true,p->view.setText(p.body()));
        captions.trackPaint(()->false);
        var image=new BufferedImage(480,90,BufferedImage.TYPE_INT_ARGB);
        var graphics=image.createGraphics();
        try{
            view.afterPaint=clip->captions.painted(view.getText(),200,(a,b)->view.visibleWord(clip,a,b));
            captions.accept(Captions.Event.text(1,"yes indeed","",true),100);
            if(captions.stats.painted!=0)throw new AssertionError("Premature count");
            graphics.setClip(0,0,view.getFontMetrics(view.getFont()).stringWidth("yes "),90);
            view.paint(graphics);
            if(captions.stats.painted!=1)throw new AssertionError("Clip: "+captions.stats.painted);
            graphics.setClip(0,0,480,90);
            view.paint(graphics);view.paint(graphics);
            if(captions.stats.painted!=2)throw new AssertionError("Repaint");
        }finally{graphics.dispose();}
    }
    public static void main(String[] args)throws Exception{
        SwingUtilities.invokeAndWait(LiveReplay::paint);
        System.out.println("Paint: clipped and full repaint OK");
        if(args.length==0)return;
        byte[] sample=Files.readAllBytes(Path.of(args[0]));
        if(sample.length==0||sample.length>AudioFeed.LIMIT/2||sample.length%4!=0)
            throw new IllegalArgumentException("Expected 0–7.5 s of PCM");
        var stats=new AudioStats();
        var feed=new AudioFeed(stats);
        feed.seek();feed.gap(0);
        feed.offer(sample);feed.gap(1600);feed.offer(sample);
        feed.pump(java.io.InputStream.nullInputStream(),false,new Speech.Signal());
        var result=new ArrayList<String>();
        try(var stream=new Nemotron(new Nemotron.Config(true,"",true,true,true,false),
                                    new AudioProfile("",true,true,true),stats)){
            do{
                var text=new StringBuilder();
                long start=feed.position;
                var pub=new Nemotron.Publisher(false,false,e->{
                    if(e.revision())return;
                    if(!e.words().isEmpty())text.append(e.words()).append(" ");
                    for(var word:e.spans())if(word.start()<start)throw new AssertionError("Old audio");
                });
                pub.origin=start;
                stream.run(feed,()->false,new Speech.Signal(),pub);
                result.add(Study.clean(text.toString()));
            }while(feed.takeCut()!=null);
        }
        if(result.size()!=4||!result.get(0).isEmpty()||!result.get(1).isEmpty()||
           result.get(2).isBlank()||!result.get(2).equals(result.get(3))||
           feed.position!=sample.length/2+1600||stats.lostMillis()!=100||stats.gateFailed)
            throw new AssertionError(result+" "+stats.audio());
        System.out.println("Seek before first PCM and gap OK, "+stats.audio());
    }
}
