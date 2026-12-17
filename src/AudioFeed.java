import java.io.*;
import java.util.*;
import java.util.concurrent.*;

// Single producer and single consumer. A boundary is ordered with PCM, unlike
// stderr diagnostics. Only a bounded, in-memory prefix is kept during startup.
final class AudioFeed extends InputStream {
    static final int MAGIC=0x534e5031;
    static final int LIMIT=16000*4*15;
    record Cut(long missing, Speech.Settings settings, long epoch){}
    private final Deque<Object> queue=new ArrayDeque<>();
    private final AudioStats stats;
    private int bytes,offset;
    private long pendingDrop;
    private boolean ended,closed;
    private IOException error;
    private Cut boundary;
    long position;
    volatile long epoch;
    AudioFeed(AudioStats counters){stats=counters;}
    synchronized int backlogMillis(){return bytes/64;}
    synchronized void offer(byte[] data){
        if(closed||data.length==0)return;
        stats.received(data.length/4,System.nanoTime()/1000000);
        if(bytes+data.length>LIMIT){
            pendingDrop+=data.length/4;
            stats.overloaded=true;
            stats.drop(data.length/4);
            return;
        }
        drainDrops();
        queue.add(data);bytes+=data.length;
        stats.queuePeakMs=Math.max(stats.queuePeakMs,bytes/64);
        notifyAll();
    }
    private void drainDrops(){
        if(pendingDrop>0){
            queue.add(new Cut(pendingDrop,null,epoch));pendingDrop=0;
            stats.gap();
        }
    }
    synchronized void gap(long missing){
        if(closed)return;
        drainDrops();stats.gap();stats.drop(missing);stats.received(missing,System.nanoTime()/1000000);
        queue.add(new Cut(missing,null,epoch));notifyAll();
    }
    synchronized boolean change(Speech.Settings settings){
        if(closed||ended)return false;
        drainDrops();queue.add(new Cut(0,settings,epoch));notifyAll();return true;
    }
    synchronized void seek(){
        if(closed||ended)return;
        Speech.Settings latest=null;
        long skipped=bytes/4+pendingDrop;
        for(var item:queue)if(item instanceof Cut c){
            skipped+=c.missing();
            if(c.settings()!=null)latest=c.settings();
        }
        queue.clear();offset=bytes=0;pendingDrop=0;
        queue.add(new Cut(skipped,latest,++epoch));notifyAll();
    }
    void pump(InputStream raw,boolean nativeProtocol,Speech.Signal signal){
        try(var in=new DataInputStream(new BufferedInputStream(raw))){
            boolean framed=false;
            if(nativeProtocol){
                in.mark(4);
                framed=Integer.reverseBytes(in.readInt())==MAGIC;
                if(!framed)in.reset(); // legacy raw PCM helper
            }
            while(true){
                int n=320;
                if(framed){
                    try{n=Integer.reverseBytes(in.readInt());}catch(EOFException end){break;}
                    if(n<=0){gap(-(long)n);continue;}
                    if(n>16000*20)throw new IOException("Некорректный аудиоблок");
                }
                byte[] block=in.readNBytes(4*n);
                if(block.length==0)break;
                if(block.length%4!=0)throw new IOException("Неполный аудиокадр");
                signal.received(System.nanoTime()/1000000);
                offer(block);
                if(block.length<4*n)break;
                synchronized(this){if(closed)return;}
            }
        }catch(IOException failure){synchronized(this){error=failure;}}
        finally{synchronized(this){drainDrops();ended=true;notifyAll();}}
    }
    // Zero bytes end one decoder stream. takeCut distinguishes gaps from final EOF.
    synchronized Cut takeCut(){Cut c=boundary;boundary=null;return c;}
    @Override public synchronized int read(byte[] dst,int start,int len)throws IOException{
        if(len==0)return 0;
        while(queue.isEmpty()&&!ended&&!closed&&boundary==null){
            try{wait();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException();}
        }
        if(closed||boundary!=null)return -1;
        if(queue.isEmpty()){if(error!=null)throw error;return -1;}
        if(queue.peek() instanceof Cut cut){
            boundary=cut;queue.remove();position+=cut.missing();return -1;
        }
        byte[] head=(byte[])queue.peek();
        int n=Math.min(len,head.length-offset);
        System.arraycopy(head,offset,dst,start,n);
        bytes-=n;offset+=n;
        if(offset==head.length){queue.remove();offset=0;}
        return n;
    }
    @Override public int read()throws IOException{byte[] b=new byte[1];return read(b,0,1)<0?-1:b[0]&255;}
    @Override public synchronized void close(){closed=true;queue.clear();bytes=offset=0;notifyAll();}
}
