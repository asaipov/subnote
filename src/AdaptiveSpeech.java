import java.nio.FloatBuffer;

// Observe the original signal, never gate or discard samples. RMS gain ramps
// across each frame and decays towards unity on sustained background noise.
final class AdaptiveSpeech {
    private float gain=1f,noise=.0001f;
    private int hangover,silence,softSpeech;
    float process(FloatBuffer data,int probability,boolean normalize){
        return process(data,probability,normalize,false);
    }
    float process(FloatBuffer data,int probability,boolean normalize,boolean fp16){
        float peak=0;double sum=0;
        int n=data.limit();
        for(int i=0;i<n;i++){
            float v=data.get(i);
            if(!Float.isFinite(v)){data.put(i,0);continue;}
            peak=Math.max(peak,Math.abs(v));sum+=v*v;
        }
        float rms=(float)Math.sqrt(sum/Math.max(1,n));
        boolean speech=probability>=130 || (probability<0 && rms>Math.max(.0005f,4*noise));
        if(speech)hangover=4800;
        else hangover=Math.max(0,hangover-n);
        if(hangover==0){
            noise+=(1f-(float)Math.exp(-n/15360.))*(Math.min(.03f,rms)-noise);
            silence=Math.min(160000,silence+n);
        }else silence=0;
        if(!normalize)return peak;
        float desired=1;
        // FP16 was harmed by the INT8 boost on normal speech. Preserve it
        // above -40 dBFS and keep the boost conservative on quieter speech.
        float target=fp16?.010f:.045f, maxGain=fp16?3f:12f;
        // A quiet tail of a loud syllable is not a quiet speaker. Accumulate
        // samples rather than frames so both 30/50 ms and 80 ms blocks work.
        if(fp16){
            if(rms>=target||hangover==0)softSpeech=0;
            else if(speech&&rms>.00015f)softSpeech=Math.min(5120,softSpeech+n);
        }
        if(hangover>0&&rms>.00015f&&(!fp16||softSpeech>=5120))
            desired=speech?Math.max(1,Math.min(maxGain,target/Math.max(rms,noise*2))):gain;
        float alpha=(float)(1-Math.exp(-n/(desired<gain?1600.:4000.)));
        float ceiling=peak>0?Math.max(1,.95f/peak):12;
        float previous=Math.min(gain,ceiling);
        gain=Math.min(ceiling,gain+alpha*(desired-gain));
        for(int i=0;i<n;i++){
            float value=data.get(i)*(previous+(gain-previous)*(i+1)/n);
            data.put(i,Math.max(-1,Math.min(1,value)));
        }
        return peak;
    }
    boolean quiet(){return silence>=16000;}
}
