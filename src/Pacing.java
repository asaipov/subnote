// Estimate service cost instead of growing a queue of obsolete prefixes.
// Finals and the first pass of each utterance always bypass the throttle.
final class Pacing {
    private volatile long cost;
    private long offset=-1;
    private int last;
    void observe(long ms){
        ms=Math.min(1500,Math.max(1,ms));
        cost=cost==0?ms:(3*cost+ms)/4;
    }
    boolean skip(Speech.Window w){
        if(w.end()){offset=-1;return false;}
        if(w.speculative())return cost>125;
        long minSamples=Math.min(8000,Math.max(0,cost-40)*16);
        if(w.offset()==offset&&w.valid()-last<minSamples)return true;
        last=w.valid();offset=w.offset();return false;
    }
    boolean spare(){return cost<430;}
}
