import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;
import java.awt.image.BufferedImage;
import javax.swing.SwingUtilities;

public final class Soak {
    static long now(){return System.nanoTime()/1000000;}
    static class Paced extends InputStream {
        final byte[][] clips;
        final long start=now(),limit;
        long bytes;
        int file,offset;
        Paced(byte[][] clips,long seconds){this.clips=clips;limit=seconds*64000;}
        public int read(){throw new UnsupportedOperationException();}
        public int read(byte[] b,int at,int len)throws IOException{
            if(len==0)return 0;
            if(bytes>=limit)return -1;
            byte[] pcm=clips[file];
            int n=(int)Math.min(limit-bytes,Math.min(len,pcm.length-offset));
            System.arraycopy(pcm,offset,b,at,n);bytes+=n;offset+=n;
            if(offset==pcm.length){file=(file+1)%clips.length;offset=0;}
            try{Thread.sleep(Math.max(0,start+bytes/64-now()));}
            catch(InterruptedException ex){throw new InterruptedIOException();}
            return n;
        }
    }
    public static void main(String[] args)throws Exception{
        System.load(Path.of(args[0]).toAbsolutePath().toString());
        System.out.println("jvm\t"+ProcessHandle.current().pid());
        var clips=new byte[args.length-2][];
        for(int i=0;i<clips.length;i++){
            clips[i]=Files.readAllBytes(Path.of(args[i+2]));
            if(clips[i].length==0||clips[i].length%4!=0)throw new IOException();
        }
        var stats=new AudioStats();
        try(var n=new Nemotron(new Nemotron.Config(true,"",false,true,false,false,VideoLanguage.EN),AudioProfile.DEFAULT,stats)){
            var ui=new Cinema.Subtitle(){public boolean isShowing(){return true;}};
            Subnote.area(ui);ui.setSize(740,100);ui.setFont(new java.awt.Font("SansSerif",1,27));
            var image=new BufferedImage(740,100,BufferedImage.TYPE_INT_ARGB);
            var g=image.createGraphics();g.setClip(0,0,740,100);
            var flow=new Captions(Captions.Mode.BALANCED,s->Captions.fitsTwoLines(s,730,ui.getFontMetrics(ui.getFont())::stringWidth),
                p->{ui.setText(p.body());ui.paint(g);});
            flow.stats=stats;flow.trackPaint(()->false);
            ui.afterPaint=clip->flow.painted(ui.getText(),now(),(a,b)->ui.visibleWord(clip,a,b));
            var pcm=new Paced(clips,Long.parseLong(args[1]));
            var timer=new javax.swing.Timer(30,e->flow.tick(now()));
            var monitor=new javax.swing.Timer(30000,e->System.out.println((now()-pcm.start)+"\t"+flow.ids().size()+"\t"+stats.painted+"\t"+stats.skippedWords+"\t"+stats.queuePeakMs+"\t"+stats.overloaded));
            SwingUtilities.invokeAndWait(()->{timer.start();monitor.start();});
            try{
                var pub=new Nemotron.Publisher(false,false,e->{
                    long sent=now();
                    SwingUtilities.invokeLater(()->flow.accept(e,now(),sent));
                });
                n.run(pcm,()->false,new Speech.Signal(),pub,!Boolean.getBoolean("waitForDecoder"));
                SwingUtilities.invokeAndWait(()->System.out.println("done\t"+(now()-pcm.start)+"\t"+pcm.bytes+"\t"+stats.painted+"\t"+stats.skippedWords));
            }finally{SwingUtilities.invokeAndWait(()->{timer.stop();monitor.stop();g.dispose();});}
        }
    }
}
