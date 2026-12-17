// No transcript or audio retained. Device losses and queue pressure are distinct.
final class AudioStats {
    private volatile long samples,discontinuities;
    volatile long queuePeakMs;
    volatile int latePages,skippedWords,paths,changes;
    volatile boolean gateFailed,overloaded;
    volatile int candidates,published;
    private int priorPaths,priorChanges,priorCandidates,priorPublished;
    void startRank(){
        priorPaths=paths; priorChanges=changes; priorCandidates=candidates; priorPublished=published;
    }
    void rank(LiveCheck check){
        paths=priorPaths+check.comparisons; changes=priorChanges+check.changes;
        candidates=priorCandidates+check.candidates;published=priorPublished+check.published;
    }
    synchronized void gap(){discontinuities++;}
    synchronized void drop(long count){samples+=count;}
    // Bounded timestamps, no PCM/text. Sample position is in the capture clock.
    private final long[] ends=new long[4096],arrival=new long[4096];
    private int cursor;
    private long position;
    synchronized void resetClock(){position=0;cursor=0;}
    synchronized void received(long count,long now){
        position+=count;
        int idx=cursor++ & 4095;
        ends[idx]=position;arrival[idx]=now;
    }
    synchronized long estimate(long sample){
        if(sample<=0||sample>position)return -1;
        int j=cursor-1;
        while(j>0&&cursor-j<4096&&ends[(j-1)&4095]>=sample)j--;
        if(cursor-j>=4096)return -1;
        return arrival[j&4095]-(ends[j&4095]-sample)/16;
    }
    int confirmed,painted,heldWords,seekDiscarded;
    private final long[] ui=new long[256],latency=new long[256];
    private int uiN,latencyN;
    void paint(long sent,long sound,long now,boolean held){
        painted++;
        if(held){heldWords++;return;}
        ui[uiN++&255]=Math.max(0,now-sent);
        if(sound>=0&&sound<=now)latency[latencyN++&255]=now-sound;
    }
    private String percentiles(long[] times,int n){
        if(n==0)return "—";
        var sorted=java.util.Arrays.copyOf(times,Math.min(n,times.length));
        java.util.Arrays.sort(sorted);
        return sorted[(sorted.length-1)/2]+"/"+sorted[(sorted.length*9-1)/10];
    }
    String timing(){
        return "P50/P90 мс · звук ≈ "+percentiles(latency,latencyN)+" · после ASR "+percentiles(ui,uiN)+" · после паузы "+heldWords;
    }
    synchronized void receive(String line){
        try{
            var fields=line.split(" ",2);
            if(fields.length!=2)return;
            long value=Long.parseLong(fields[1]);
            if(value<=0||value>Integer.MAX_VALUE)return;
            if(fields[0].equals("SUBNOTE_DROP"))samples+=value;
            if(fields[0].equals("SUBNOTE_GAP"))discontinuities+=value;
        }catch(NumberFormatException ignored){}
    }
    long lostMillis(){return (samples+15)/16;}
    String audio(){
        return "Потери по счётчику "+lostMillis()+" мс · разрывы "+discontinuities+
            " · пик очереди "+queuePeakMs+" мс";
    }
    String display(){
        return "Нарисовано "+painted+"/"+confirmed+" · потери "+skippedWords+
            " · N-best "+published+"/"+paths+"/"+candidates+
            (gateFailed?" · без VAD":"")+(overloaded?" · перегрузка":"");
    }
}
