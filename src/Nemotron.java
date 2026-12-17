import java.io.*;
import java.util.*;
import java.nio.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.function.*;

// Incremental transducer. Keep an unfinished SentencePiece word private until
// the next boundary or a sustained pause. No Python or network at runtime.
final class Nemotron implements AutoCloseable {
    private static final String[] FILES={"encoder.int8.onnx","decoder.int8.onnx","joiner.int8.onnx","tokens.txt"};
    private static final String[] SHA={
        "71111f61b18e1e65e01e369434a5c0434868d2f44892742ae54240600c681209",
        "0be9702c2f427a2b6bb241d298e0d3836a558de1f5b9fd3018f1cce6e2b3fa98",
        "a35eac38a22ebceb04d230ed7afe0d68f446ba6914a036b97f14fece95967e23",
        "dc0b4584ab2e4ddbf888425c076c61b736e7356a015250db7d307e6f1a8188ff"};
    // Mixed FP16 ONNX, external tensor data pinned separately from its graph.
    private static final String[] HALF={"fp16/encoder.onnx","fp16/decoder.onnx","fp16/joiner.onnx","tokens.txt","fp16/encoder.data"};
    private static final String[] HALF_SHA={
        "2a029386500607bc9a514f4d6d9877379c74501f8d3e4541a2c1ec2c2708f47e",
        "aafbc876d3eaec12369f25c3afb198fa2a7dfefcd97387bc3fb5f408a8a7a0d8",
        "9acb232c6893e913b88e1c987c809dda75c499d3fbe8c784554287e292e84ecb",
        SHA[3],"7a58ce482df0b1c9d51e7332b005606b2ca348a611498e86c9efa98438e9731c"};
    static boolean halfAvailable(){
        return Arrays.stream(HALF).allMatch(f->Files.isRegularFile(folder().resolve(f)));
    }
    static Path folder(){return Speech.folder().resolve("nemotron");}
    static boolean available(){
        return Files.isExecutable(Speech.find("SubnoteNemotron")) &&
            Arrays.stream(FILES).allMatch(f->Files.isRegularFile(folder().resolve(f)));
    }
    private final Process worker;
    private final DataInputStream input;
    private final OutputStream output;
    private final boolean verify;
    private final Config config;
    private boolean used;
    private final AudioProfile audio;
    private final AudioStats stats;
    static boolean nbestAvailable(){return Files.isRegularFile(folder().resolve("nbest-v1"));}
    record Config(boolean beam,String terms,boolean verify,boolean context,boolean topics,boolean fp16){
        Config(boolean beam,String terms,boolean verify,boolean context,boolean topics){
            this(beam,terms,verify,context,topics,false);
        }
        Config(boolean beam,String terms,boolean verify){this(beam,terms,verify,false,false);}
        Config(boolean beam,String terms){this(beam,terms,false);}
        static Config restore(java.util.prefs.Preferences prefs){
            boolean half=prefs.getBoolean("nemoHalf",false)&&halfAvailable();
            return new Config(prefs.getBoolean("nemoBeam",true),prefs.get("nemoTerms",""),
                prefs.getBoolean("nemoVerify",false),prefs.getBoolean("nemoContext",true),
                prefs.getBoolean("nemoTopics",false),half);
        }
        Config standard(boolean half){return new Config(beam,terms,verify,context,topics,half);}
        static final Config DEFAULT=new Config(true,"");
        Config {
            var unique=new LinkedHashSet<String>();
            for(String term:terms.split("[,;\\n]")){
                var clean=term.strip().replaceAll("\\s+"," ");
                if(clean.isEmpty())continue;
                if(clean.length()>48||!clean.matches("[a-zA-Z0-9][a-zA-Z0-9 .+'-]*"))
                    throw new IllegalArgumentException("Термины на английском, до 48 знаков каждый");
                unique.add(clean);
            }
            terms=String.join(", ",unique);
            if(unique.size()>40||terms.length()>800)
                throw new IllegalArgumentException("До 40 терминов и 800 знаков");
        }
        byte[] hints(){return terms.replace(", ","\n").getBytes(StandardCharsets.UTF_8);}
        boolean search(){return beam||verify||topics||!terms.isEmpty();}
    }
    Nemotron()throws Exception{this(Config.DEFAULT);}
    Nemotron(Config config)throws Exception{
        this(config,AudioProfile.DEFAULT,new AudioStats());
    }
    Nemotron(Config config,AudioProfile audio,AudioStats stats)throws Exception{
        this.config=config;this.audio=audio;this.stats=stats;
        verify=config.verify()&&nbestAvailable();
        SpeechLanguage.complete("the"); // Warm the word boundary index while capture buffers audio.
        var cmd=new ArrayList<String>();
        cmd.add(Speech.find("SubnoteNemotron").toString());
        var files=config.fp16()?HALF:FILES;
        var digests=config.fp16()?HALF_SHA:SHA;
        for(int i=0;i<files.length;i++){
            String file=files[i];
            if(!Model.matches(folder().resolve(file),digests[i]))
                throw new IOException("SHA-256: "+file);
            if(i<4)cmd.add(file);
        }
        byte[] hints=config.hints();
        if((hints.length>0||config.topics())&&!Model.matches(folder().resolve("subnote.vocab"),
                "2251033222e18d79abba8af089ae55a150dd5ce94635686cdfca055767218f75"))
            throw new IOException("Повреждён словарь Nemotron");
        if(config.search())cmd.add(config.topics()?"--adaptive":"--beam4");
        var builder=new ProcessBuilder(cmd).directory(folder().toFile());
        var env=builder.environment();
        env.remove("SUBNOTE_NEMO_LANGUAGE");env.remove("SUBNOTE_LOW_MEMORY");env.remove("SUBNOTE_NBEST");
        if(verify)env.put("SUBNOTE_NBEST","1");
        Path memory=folder().resolve("subnote-memory.conf");
        if(audio.lowMemory()&&Files.isRegularFile(memory)&&Model.matches(memory,
            "e248aab217f854ee1d725a3d9d99fff37cff08b828df5db1f439a61390f4bde6"))
            env.put("SUBNOTE_LOW_MEMORY","1");
        worker=Speech.launch(builder);
        input=new DataInputStream(worker.getInputStream());output=worker.getOutputStream();
        try{
            if(config.search()){
                output.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(hints.length).array());
                output.write(hints);output.flush();
            }
            if(!"ready".equals(Media.work.submit(this::read).get(25,TimeUnit.SECONDS)))throw new IOException("Nemotron");
        }catch(Exception e){close();throw e;}
    }
    private String read()throws IOException{
        int size=Integer.reverseBytes(input.readInt());
        if(size<0||size>1048576)throw new IOException("Invalid streaming response");
        byte[] response=new byte[size];input.readFully(response);
        return new String(response,StandardCharsets.UTF_8);
    }
    private String send(byte[] data,int size)throws Exception{
        return exchange(data,size,size/4);
    }
    private void updateTopics(List<String> terms)throws Exception{
        byte[] bytes=String.join("/",terms).getBytes(StandardCharsets.US_ASCII);
        byte[] packet=ByteBuffer.allocate(4+bytes.length).order(ByteOrder.LITTLE_ENDIAN).putInt(bytes.length).put(bytes).array();
        if(!"ok".equals(exchange(packet,packet.length,0x40000000)))throw new IOException("Словарь Nemotron");
    }
    private String exchange(byte[] data,int size,int header)throws Exception{
        var pending=Media.work.submit(()->{
            output.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(header).array());
            output.write(data,0,size);output.flush();
            return read();
        });
        try{return pending.get(8,TimeUnit.SECONDS);}
        catch(Exception failure){close();throw failure;}
    }
    static final class Publisher {
        final Consumer<Captions.Event> events;
        final boolean instant,phrases;
        long segment,origin;
        private final ArrayList<String> committed=new ArrayList<>();
        private int lineStart;
        final LiveCheck check=new LiveCheck();
        final SpeechLanguage.Topic topic=new SpeechLanguage.Topic();
        int resets,replayed,updates;
        boolean adaptive;
        List<String> active=List.of();
        private boolean rankedLine;
        private String visible="";
        private int previousStart;
        private long lineFirst=-1;
        // A revision is local to this line. Do not copy words across a page
        // boundary when cumulative ASR re-alignment moves the original cursor.
        static boolean localPatch(String visible,String revised,long start,List<WordTimes.Span> candidate){
            if(visible.equals(revised)||!Revision.safe(visible,revised))return false;
            if(start>=0&&!candidate.isEmpty()&&candidate.get(0).start()<start-1280)return false;
            return Speech.wordCount(visible)==Speech.wordCount(revised);
        }
        private String previousLine="";
        private List<String> carry=List.of();
        private int overlap,confirmedOverlap=-1;
        // A short allowlist excludes contractions, negations and ambiguous stems.
        static final Set<String> EARLY=Set.of("and","the","for","of","that","she","they","you",
            "we","it","to","he","in","was","is","are","very","please","my","this","have","their",
            "from","some","what","how","would","which","where","who","why","when","behind","those","people","around");

        // Longer context is input only. Never publish its words twice.
        void resume(int samples){
            origin-=samples;
            overlap=samples;confirmedOverlap=-1;
        }
        private int repeated(List<String> keys,List<WordTimes.Span> spans,int samples,boolean end){
            if(overlap==0)return 0;
            if(overlap>3840){
                if(spans.isEmpty()){
                    if(confirmedOverlap>=0)return Math.min(keys.size(),confirmedOverlap);
                    // Missing timings are possible when cues or punctuation were
                    // cleaned. Do not lose a whole speech turn waiting for them.
                    if(!end&&samples<overlap+16000)return keys.size();
                    int limit=Math.min(12,keys.size());
                    int anchor=0,best=0;
                    for(int n=1;n<=limit;n++){
                        int k=Math.min(n,carry.size());
                        while(k>best&&!keys.subList(n-k,n).equals(carry.subList(carry.size()-k,carry.size())))k--;
                        if(k>best){best=k;anchor=n;}
                    }
                    confirmedOverlap=anchor;
                    return anchor;
                }
                int n=0;
                long cut=origin+overlap;
                while(n<spans.size()&&spans.get(n).start()<cut)n++;
                // A word crossing the cut can finish on the new side.
                // Keep it if the flushed old stream did not already emit it.
                if(n>0&&spans.get(n-1).end()>cut&&!carry.isEmpty()&&
                        !carry.get(carry.size()-1).equals(keys.get(n-1)))n--;
                confirmedOverlap=n;
                return n;
            }
            if(carry.isEmpty())return 0;
            if(confirmedOverlap>=0)return Math.min(confirmedOverlap,keys.size());
            if(spans.isEmpty())return 0;
            int n=0;
            while(n<spans.size()&&spans.get(n).start()<origin+overlap)n++;
            int copied=Math.min(n,carry.size());
            while(copied>0&&!keys.subList(0,copied).equals(carry.subList(carry.size()-copied,carry.size())))copied--;
            if(n<spans.size())confirmedOverlap=copied;
            return copied;
        }

        private static boolean samePrefix(String old,String patch){
            var before=old.split(" ");
            var after=patch.split(" ");
            if(before.length!=after.length)return false;
            for(int i=0;i<before.length-1;i++)
                if(!Study.key(before[i]).equals(Study.key(after[i])))return false;
            String last=Study.key(before[before.length-1]);
            return !last.isEmpty()&&Study.key(after[after.length-1]).startsWith(last);
        }

        Publisher(boolean instant,boolean phrases,Consumer<Captions.Event> events){
            this.instant=instant;this.phrases=phrases;this.events=events;
        }
        boolean update(String json,int samples,boolean end){
            var raw=Json.object(json);
            var data=raw;
            if(check.rank&&raw.get("nbest") instanceof List<?> paths && !paths.isEmpty()
                    && (overlap==0||confirmedOverlap>=0)){
                var base=Speech.cleanHypothesis(Objects.toString(raw.get("text"),""));
                var baseKeys=Arrays.stream(base.split(" ")).map(Study::key).toList();
                int copied=Math.min(baseKeys.size(),Math.max(0,confirmedOverlap));
                int locked=copied+Speech.Agreement.aligned(committed,baseKeys.subList(copied,baseKeys.size()));
                data=BeamRank.choose(raw,locked,check);
            }
            String text=Speech.cleanHypothesis(Objects.toString(data.get("text"),""));
            List<String> words=text.isEmpty()?List.of():Arrays.asList(text.split(" "));
            var keys=words.stream().map(Study::key).toList();
            var timed=WordTimes.cleaned(text,data,origin,samples,!instant&&!phrases||adaptive);
            var spans=timed.spans();
            double[] score=timed.scores();
            int copied=repeated(keys,spans,samples,end);
            if(copied>0){
                if(score!=null)score=Arrays.copyOfRange(score,copied,score.length);
                words=words.subList(copied,words.size());keys=keys.subList(copied,keys.size());
                if(!spans.isEmpty())spans=spans.subList(copied,spans.size());
            }
            int blanks=data.get("num_trailing_blanks") instanceof Number n?n.intValue():0;
            int first=Speech.Agreement.aligned(committed,keys);
            // A word can acquire its last syllable just after a page closes.
            // Repair only the history and only if the previous prefix still aligns.
            if(!previousLine.isBlank()&&first>=lineStart&&previousStart<lineStart){
                var patch=String.join(" ",words.subList(previousStart,lineStart));
                if(!patch.equals(previousLine)&&samePrefix(previousLine,patch)&&Revision.safe(previousLine,patch)){
                    events.accept(new Captions.Event(segment-1,patch,"",true,true,origin,
                        spans.isEmpty()?List.of():spans.subList(previousStart,lineStart)));
                    previousLine=patch;
                }
            }
            boolean ready=!keys.isEmpty()&&(Captions.clause(words.get(words.size()-1))||
                    blanks>=3&&EARLY.contains(keys.get(keys.size()-1)));
            int limit=end||blanks>=6||ready?words.size():Math.max(0,words.size()-1);
            // Never reopen a confirmed word in a shortened partial.
            limit=Math.max(first,limit);
            if(!end&&!instant&&!phrases)limit=check.limit(keys,first,limit,blanks,samples,score,
                    !words.isEmpty()&&Captions.clause(words.get(words.size()-1)));
            if(!end&&limit>first&&limit==words.size()&&LiveCheck.openTail(words.get(limit-1),blanks))limit--;
            if(!end&&blanks<8&&LiveCheck.splitContraction(keys))
                limit=Math.max(first,Math.min(limit,words.size()-2));
            boolean pause=end||blanks>=8;
            if(phrases&&!pause&&limit-first<18)limit=first;
            String delta=String.join(" ",words.subList(first,limit));
            String draft=instant&&!end?String.join(" ",words.subList(limit,words.size())):"";
            if(!delta.isEmpty()){
                if(adaptive && score!=null)for(int i=first;i<limit;i++)
                    if(data==raw)topic.add(words.get(i),score[i]);
                if(data!=raw){
                    var original=Arrays.stream(Speech.cleanHypothesis(Objects.toString(raw.get("text"),"")).split(" ")).map(Study::key).toList();
                    if(original.size()<copied+limit||!original.subList(copied+first,copied+limit).equals(keys.subList(first,limit))){
                        check.published++;rankedLine=true;
                    }
                }
                committed.addAll(keys.subList(first,limit));
                check.remember(words.subList(first,limit).stream().map(Study::key).toList());
                if(visible.isEmpty())lineFirst=spans.isEmpty()?-1:spans.get(first).start();
                visible=Captions.join(visible,delta);
            }
            boolean split=!visible.isEmpty()&&(pause||Speech.wordCount(visible)>=18||Captions.stop(visible));
            var emitted=spans.isEmpty()?List.<WordTimes.Span>of():spans.subList(first,limit);
            if(!delta.isEmpty()||instant||split)
                events.accept(new Captions.Event(segment,delta,draft,split,false,
                    emitted.isEmpty()?origin+samples:emitted.get(0).start(),emitted));
            if(split){
                if(!rankedLine&&lineStart<limit&&first>=lineStart){
                    String updated=String.join(" ",words.subList(lineStart,limit));
                    var candidate=spans.isEmpty()?List.<WordTimes.Span>of():spans.subList(lineStart,limit);
                    if(localPatch(visible,updated,lineFirst,candidate)){
                        events.accept(new Captions.Event(segment,updated,"",true,true,origin,candidate));
                        visible=updated;
                    }
                }
                previousStart=lineStart;
                previousLine=rankedLine?"":visible;rankedLine=false;lineFirst=-1;
                lineStart=limit;segment++;visible="";
            }
            if(end){
                check.reset();rankedLine=false;
                carry=List.copyOf(committed.subList(Math.max(0,committed.size()-8),committed.size()));
                origin+=samples;overlap=0;confirmedOverlap=-1;committed.clear();lineStart=previousStart=0;previousLine="";
            }
            return blanks>=8;
        }
    }
    // Estimate a peak over successive 80 ms blocks. Never boost a
    // normal-level recording or change the device volume.
    static final class Level {
        private float envelope;
        float adjust(FloatBuffer floats){return adjust(floats,true);}
        float adjust(FloatBuffer floats,boolean boost){
            float peak=0;
            for(int i=0;i<floats.limit();i++){
                float v=floats.get(i);
                if(!Float.isFinite(v)){floats.put(i,0);continue;}
                peak=Math.max(peak,Math.abs(v));
            }
            if(peak<.00015f)envelope*=.36f;
            envelope=Math.max(.94f*envelope,peak);
            if(peak<.00015f)return peak;
            float gain=peak>1?1/peak:Math.max(1,Math.min(48,.30f/Math.max(.001f,envelope)));
            if(!boost && gain>1)gain=1;
            if(gain!=1)for(int i=0;i<floats.limit();i++)floats.put(i,floats.get(i)*gain);
            return peak;
        }
    }
    static boolean boundary(int samples,int quiet,boolean pause){
        // Require 720 ms of real quiet as well as a decoder pause. On a
        // continuously noisy track wait for a decoder pause between 60 and 75 s.
        return (pause && ((samples>=16000*8 && quiet>=11520)||samples>=16000*60))
                ||samples>=16000*75;
    }
    // Bound the native acoustic cache, the cumulative JSON and the alignment
    // work. Prefer a pause. Topic hints never shorten the acoustic window.
    static boolean finishWindow(Config config,int samples,int quiet,boolean pause,int words){
        if(!config.context())return boundary(samples,quiet,pause);
        int target=300;
        if(samples>=(target+15)*16000||words>=1200)return true;
        return pause&&(samples>=target*16000 || (samples>=8*16000&&quiet>=32000));
    }
    static final class Tail {
        private final int capacity;
        Tail(){this(3);}
        Tail(int capacity){this.capacity=capacity;}
        private final ArrayDeque<byte[]> blocks=new ArrayDeque<>();
        void add(byte[] block){
            blocks.addLast(block);
            if(blocks.size()>capacity)blocks.removeFirst();
        }
        byte[] audio(){
            var bytes=new ByteArrayOutputStream(capacity*1280*4);
            for(byte[] b:blocks)bytes.writeBytes(b);
            return bytes.toByteArray();
        }
    }
    void run(InputStream pcm,BooleanSupplier closed,Speech.Signal signal,Publisher publisher)throws Exception{
        run(pcm,closed,signal,publisher,true);
    }
    // The offline test harness can feed audio faster than real time.
    void run(InputStream pcm,BooleanSupplier closed,Speech.Signal signal,Publisher publisher,boolean realtime)throws Exception{
        boolean context=config.context();
        publisher.adaptive=config.topics();
        publisher.check.rank=verify;
        stats.startRank();
        // Ready at 270, 430, ... ms for 160 ms.
        // Split each FP16 block at 30 ms to avoid waiting for the last 50.
        // Keep INT8 level estimation and input on the original 80 ms blocks.
        int parts=config.fp16()?2:1;
        var tail=new Tail((context?25:3)*parts);
        if(config.topics()){
            // A benchmark may reuse this worker across independent files.
            // Never carry topic hints over from the previous source.
            if(used){updateTopics(List.of());used=false;}
        }
        int samples=0,quiet=0;
        AdaptiveSpeech adaptive=new AdaptiveSpeech();
        Level level=new Level();
        // Capture runs separately. A slow CPU can buffer at most 5 s here.
        var frames=new ArrayBlockingQueue<byte[]>(63*parts);
        byte[] eof=new byte[0];
        AudioFeed live=pcm instanceof AudioFeed f?f:null;
        Future<?> producer=live!=null?null:Media.work.submit(()->{
            try{
                int next=parts==2?480:1280;
                while(!closed.getAsBoolean()){
                    byte[] data=pcm.readNBytes(next*4);
                    if(parts==2)next=1280-next;
                    if(data.length==0)break;
                    while(!closed.getAsBoolean()&&!frames.offer(data,2,TimeUnit.SECONDS))
                        if(realtime){stats.overloaded=true;throw new IOException("Перегрузка распознавания");}
                    stats.queuePeakMs=Math.max(stats.queuePeakMs,(frames.size()*80L+parts-1)/parts);
                }
            }finally{
                while(!closed.getAsBoolean()&&!frames.offer(eof,100,TimeUnit.MILLISECONDS)){}
            }
            return null;
        });
        int part=0;
        boolean pause=false;
        float framePeak=0;
        try(VoiceGate gate=audio.vad()?VoiceGate.open():null){
            stats.gateFailed=audio.vad()&&gate==null;
            while(!closed.getAsBoolean()){
                byte[] block;
                if(live!=null){
                    block=live.readNBytes((parts==1?1280:part==0?480:800)*4);
                    if(block.length==0)block=eof;
                    else live.position+=block.length/4;
                }else block=frames.poll(250,TimeUnit.MILLISECONDS);
                if(block==null)continue;
                boolean finish=block==eof;
                if(!finish){
                    var floats=ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
                    int probability=-1;
                    if(gate!=null&&!stats.gateFailed){
                        float[] original=new float[floats.limit()];
                        floats.duplicate().get(original);
                        probability=gate.add(original);
                        stats.gateFailed=gate.failed();
                    }
                    boolean hasVad=probability>=0&&!stats.gateFailed;
                    if(hasVad||audio.level())adaptive.process(floats,probability,audio.level(),config.fp16());
                    float peak=level.adjust(floats,!config.fp16()&&!audio.level());
                    tail.add(block);
                    signal.frame(System.nanoTime()/1000000,peak>.000035f);
                    samples+=floats.limit();

                    used=true;
                    String json=send(block,block.length);
                    if(!json.isEmpty())pause=publisher.update(json,samples,false);
                    stats.rank(publisher.check);
                    // Only choose boundaries on the original 80 ms clock. The
                    // overlap remains exactly 2 s even after a reset.
                    framePeak=Math.max(peak,framePeak);
                    if(++part<parts)continue;
                    part=0;
                    quiet=framePeak<.00015f?quiet+1280:0;
                    framePeak=0;
                    // Decoder blanks can lag the actual waveform by a word.
                    // Never reset on blanks alone at a speaker change.
                    // A sustained Silero pause can move the boundary, but never
                    // discard non-silent input or cut a still-active hypothesis.
                    int boundaryQuiet=hasVad&&!adaptive.quiet()?0:quiet;
                    if(hasVad&&adaptive.quiet()&&pause&&samples>=16000*8)boundaryQuiet=Math.max(boundaryQuiet,32000);
                    finish=finishWindow(config,samples,boundaryQuiet,pause,publisher.committed.size());
                    pause=false;
                }
                if(finish&&samples>0){
                    publisher.update(send(eof,0),samples,true);
                    stats.rank(publisher.check);
                    if(block!=eof){
                        publisher.resets++;
                        if(publisher.adaptive){
                            List<String> hints=publisher.topic.hints(config.terms());
                            if(!hints.equals(publisher.active)){
                                updateTopics(hints);publisher.active=hints;publisher.updates++;
                            }
                        }
                    }
                    if(block!=eof&&(context?quiet<32000:samples>=16000*75&&quiet<3840)){
                        publisher.replayed++;
                        byte[] retained=tail.audio();
                        samples=retained.length/4;
                        publisher.resume(samples);
                        // Ignore the immediate snapshot. The transducer returns
                        // cumulative text on the next step or at end of input.
                        send(retained,retained.length);
                    }else samples=0;
                    quiet=0;
                }
                if(block==eof){if(producer!=null)producer.get();return;}
            }
        }finally{if(producer!=null)producer.cancel(true);}
    }
    public void close(){worker.destroyForcibly();}
}
