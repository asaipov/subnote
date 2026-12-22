import java.io.*;
import java.util.*;
import java.util.function.*;
import java.util.concurrent.*;
import java.nio.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;

final class Speech implements AutoCloseable {
    private volatile Process input;
    private volatile Decoder engine,refiner;
    private volatile Nemotron streaming;
    record Settings(Nemotron.Config config,AudioProfile audio,Captions.Mode mode,Runnable boundary,Consumer<String> failure){
        Settings(Nemotron.Config config,AudioProfile audio,Captions.Mode mode,Runnable boundary){this(config,audio,mode,boundary,null);}
        Settings(Nemotron.Config config,AudioProfile audio,Captions.Mode mode){this(config,audio,mode,()->{});}
    }
    private volatile AudioFeed feed;
    private volatile boolean preparing;
    boolean preparing(){return preparing;}
    boolean change(Settings settings){
        var f=feed;
        return f!=null&&drained==null&&f.change(settings);
    }
    volatile long emittingEpoch;
    long currentEpoch(){var f=feed;return f==null?0:f.epoch;}
    void seek(){var f=feed;if(f!=null)f.seek();}
    private volatile Nemotron.Config nemoConfig=Nemotron.Config.DEFAULT;
    private AudioProfile audio=AudioProfile.DEFAULT;
    private AudioStats stats=new AudioStats();
    void audio(AudioProfile profile,AudioStats counters){audio=profile;stats=counters;}
    private Nemotron openNemotron(Nemotron.Config config)throws Exception{return new Nemotron(config,audio,stats);}
    void configure(Nemotron.Config config){nemoConfig=config;}
    private volatile Runnable drained;
    // FP16 may still have queued audio and a decoder flush under load.
    // Completion fires immediately when drained. This only bounds a stuck worker.
    int finishTimeoutMillis(){return preparing||feed!=null&&feed.backlogMillis()>=2000?30000:nemoConfig.fp16()?12000:6000;}
    boolean finish(Runnable done){
        Process capture=input;
        if(closed||feed==null||capture==null)return false;
        if(drained==null){
            drained=done;
            // Process.destroy() closes stdout immediately, discarding buffered
            // PCM. Terminate only the producer, leaving the pipe open until EOF.
            try{capture.toHandle().destroy();}
            catch(UnsupportedOperationException ex){capture.destroy();}
        }
        return true;
    }
    private final Pacing pacing=new Pacing();
    private Consumer<String> notice=s->{};
    void notice(Consumer<String> sink){notice=sink;}
    private volatile boolean closed;
    private volatile long lastPassMs=1000;
    private static final boolean TIMING=System.getenv("SUBNOTE_TIMING")!=null;
    private static long now(){return System.nanoTime()/1_000_000L;}
    final Signal signal=new Signal();
    static final class Signal {
        private volatile long lastFrame=-1,lastSound=-1,lastText=-1;
        private volatile long activeSince=-1,received=-1;
        void received(long now){received=now;}
        void frame(long time,boolean sound){
            lastFrame=time;
            if(!sound)return;
            if(lastSound<0||time-lastSound>3000)activeSince=time;
            lastSound=time;
        }
        void text(long time){lastText=time;}
        String label(long time,long start){
            if(received>=0&&time-received<3000&&(lastFrame<0||time-lastFrame>3000))return "Обрабатываю звук";
            if(lastFrame<0||time-lastFrame>3000)return time-start<4000?"Запуск…":"Нет потока";
            if(lastSound<0||time-lastSound>3500)return time-start<3500?"Слушаю":"Нет звука";
            if(time-Math.max(activeSince,lastText)>12000)return "Нет речи";
            return "Слушаю";
        }
    }
    private volatile String captureFailure;
    private Future<?> captureErrors;
    private void readErrors(Process p){
        try(var reader=p.errorReader(StandardCharsets.UTF_8)){
            String line;
            while((line=reader.readLine())!=null){
                stats.receive(line);
                if(line.startsWith("SUBNOTE_AUDIO "))captureFailure=line.substring("SUBNOTE_AUDIO ".length());
                if(System.getenv("SUBNOTE_DEBUG")!=null)System.err.println(line);
            }
        }catch(IOException ignored){}
    }
    private volatile boolean decodingNow;
    private final boolean fast,accelerated,phrases;
    private final Captions.Engine recognizer;
    private Path selectedModel(){return recognizer.asset.path();}
    private final Consumer<String> error;
    private final Consumer<Captions.Event> events;
    record Window(float[] samples,boolean end,boolean speculative,long offset,int valid,float[] prefix,boolean detected){
        Window(float[] samples,boolean end,boolean speculative,long offset){
            this(samples,end,speculative,offset,samples.length,new float[0],false);
        }
        float[] original(){return Arrays.copyOf(samples,valid);}
        float[] overlap(){
            float[] result=Arrays.copyOf(prefix,prefix.length+samples.length);
            System.arraycopy(samples,0,result,prefix.length,samples.length);
            return result;
        }
    }
    private static final Window EOF=new Window(new float[0],true,false,-1);
    private final ArrayBlockingQueue<Window> queue=new ArrayBlockingQueue<>(8);
    // Single capture producer. A partial can replace another partial, never a
    // finished utterance. Keep memory bounded even if the decoder has stalled.
    static void enqueue(ArrayBlockingQueue<Window> queue,Window next){
        if(!next.speculative)queue.removeIf(w->!w.end);
        if(!queue.offer(next) && next.end){
            // Only sustained overload with eight finals may discard an old turn.
            if(queue.remainingCapacity()==0)queue.poll();
            queue.offer(next);
        }
    }
    Speech(Consumer<String> line,Consumer<String> error){this(line,error,s->{});}
    Speech(Consumer<String> line,Consumer<String> error,Consumer<String> preview){
        this(line,error,preview,true);
    }
    Speech(Consumer<String> line,Consumer<String> error,Consumer<String> preview,boolean fast){
        this(Captions.Engine.restore("NEMOTRON"),fast,event->{
            if(event.revision())return;
            if(!event.words().isEmpty())line.accept(event.words());
            preview.accept(event.tail());
        },error);
    }
    Speech(Captions.Engine engine,boolean fast,Consumer<Captions.Event> events,Consumer<String> error){
        this(engine,fast,!fast,events,error);
    }
    Speech(Captions.Engine engine,boolean fast,boolean accelerated,Consumer<Captions.Event> events,Consumer<String> error){
        this(engine,fast,accelerated,false,events,error);
    }
    Speech(Captions.Engine engine,boolean fast,boolean accelerated,boolean phrases,Consumer<Captions.Event> events,Consumer<String> error){
        this.phrases=phrases;
        this.fast=fast;this.events=events;this.error=error;
        recognizer=engine;
        this.accelerated=accelerated&&!fast&&!phrases;
    }
    static Path folder(){
        try{
            Path loc=Path.of(Speech.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return Files.isDirectory(loc)?loc:loc.getParent();
        }catch(Exception e){return Path.of(".").toAbsolutePath();}
    }
    static Path find(String name){
        var exe=name+(Media.WINDOWS?".exe":"");
        Path bin=folder().resolve("bin").resolve(exe);
        if(Files.isRegularFile(bin))return bin;
        if(Media.MAC && "aarch64".equals(System.getProperty("os.arch")))
            return folder().resolve("bin/macos-arm64").resolve(exe);
        return folder().resolve(exe);
    }
    static List<String> capture(){
        if(Media.WINDOWS||Media.MAC)return List.of(find("SubnoteCapture").toString());
        return List.of("parec","--device=@DEFAULT_MONITOR@","--raw","--format=float32le","--rate=16000","--channels=1","--latency-msec=30");
    }
    static Process launch(List<String> cmd)throws IOException{
        return launch(new ProcessBuilder(cmd));
    }
    static Process launch(ProcessBuilder pb)throws IOException{
        var dir=find("SubnoteSpeech").getParent();
        if(Files.exists(dir.resolve("libggml-metal.so")))pb.environment().put("SUBNOTE_BACKENDS",dir.toString());
        return pb.redirectError(System.getenv("SUBNOTE_DEBUG")==null?ProcessBuilder.Redirect.DISCARD:ProcessBuilder.Redirect.INHERIT).start();
    }
    private Process openInput(List<String> source)throws IOException{
        if(!source.equals(capture()))return launch(source);
        var builder=new ProcessBuilder(new ArrayList<>(source));
        builder.environment().remove("SUBNOTE_CAPTURE_BUNDLE");
        if(recognizer==Captions.Engine.NEMOTRON)builder.environment().put("SUBNOTE_PCM_V1","1");
        else builder.environment().remove("SUBNOTE_PCM_V1");
        if(!audio.bundle().isEmpty()){
            if(Media.MAC||Media.WINDOWS)builder.environment().put("SUBNOTE_CAPTURE_BUNDLE",audio.bundle());
            else{
                String id=audio.bundle();
                if(!id.matches("[0-9]+-[0-9]+")||AudioProfile.sources().stream().noneMatch(s->s.id().equals(id)))
                    throw new IOException("Аудиопоток недоступен. Выберите запущенный источник в разделе «Звук».");
                builder.command().add("--monitor-stream="+id.substring(0,id.indexOf('-')));
            }
        }
        var process=builder.start();
        captureErrors=Media.work.submit(()->readErrors(process));
        return process;
    }
    private void loadStream()throws Exception{
        preparing=true;
        try{
            try{streaming=openNemotron(nemoConfig);}
            catch(Exception ex){
                if(closed)return;
                if(System.getenv("SUBNOTE_DEBUG")!=null)ex.printStackTrace();
                try{
                    if(nemoConfig.fp16()){
                        streaming=openNemotron(nemoConfig.standard(false));
                        notice.accept("FP16 не загрузился · на этот сеанс включён Nemotron INT8");
                    }else{
                        if(!nemoConfig.search())throw ex;
                        streaming=openNemotron(new Nemotron.Config(false,"",false,nemoConfig.context(),false).forLanguage(nemoConfig.language()));
                        notice.accept("Nemotron · базовый поиск без терминов на этот сеанс");
                    }
                }catch(Exception fallback){
                    throw new IOException("Не удалось запустить Nemotron · "+fallback.getMessage(),fallback);
                }
            }
            if(closed)return;
            if(nemoConfig.verify()&&!Nemotron.nbestAvailable())
                notice.accept("Этот движок не поддерживает N-best · выбран основной вариант");
        }finally{preparing=false;}
    }
    private void listenStreaming(List<String> source)throws Exception{
        AudioFeed pcm=new AudioFeed(stats);
        stats.resetClock();feed=pcm;
        input=openInput(source);
        if(closed)return;
        Process capture=input;
        Media.work.execute(()->pcm.pump(capture.getInputStream(),source.equals(capture())&&(Media.MAC||Media.WINDOWS),signal));
        boolean instant=fast,whole=phrases;
        long nextSegment=0,epoch=0;
        while(!closed){
            if(streaming==null)loadStream();
            if(closed)return;
            long active=epoch;emittingEpoch=epoch;
            var publisher=new Nemotron.Publisher(instant,whole,e->{
                if(closed||active!=pcm.epoch)return;
                if(!e.words().isEmpty())signal.text(now());
                events.accept(e);
            });
            publisher.segment=nextSegment;
            publisher.origin=pcm.position;
            streaming.run(pcm,()->closed,signal,publisher);
            nextSegment=publisher.segment;
            var cut=pcm.takeCut();
            if(cut==null)return;
            epoch=cut.epoch();
            Settings settings=cut.settings();
            if(settings!=null){
                if(!settings.config().equals(nemoConfig)||!settings.audio().equals(audio)){
                    // Capture continues to buffer. Commit the switch only when
                    // the replacement has acknowledged "ready".
                    preparing=true;
                    try{
                        if(!streaming.reuse(settings.config(),settings.audio())){
                            var next=new Nemotron(settings.config(),settings.audio(),stats);
                            var old=streaming;
                            streaming=next;
                            old.close();
                            if(closed){next.close();return;}
                        }
                    }catch(Exception ex){
                        if(closed)return;
                        var fail=settings.failure()==null?notice:settings.failure();
                        if(!streaming.alive())loadStream();
                        fail.accept("Сохранён прежний режим. "+ex.getMessage());
                        continue;
                    }finally{preparing=false;}
                }
                audio=settings.audio();nemoConfig=settings.config();
                instant=settings.mode()==Captions.Mode.INSTANT;
                whole=settings.mode()==Captions.Mode.CINEMA;
                // The old publisher has flushed. Notify the UI before the first new event.
                settings.boundary().run();
            }
        }
    }
    void start(){start(capture());}
    void start(List<String> source){
        Media.work.execute(()->{
            try{
                if(closed)return;
                if(recognizer==Captions.Engine.NEMOTRON){
                    listenStreaming(source);
                    throw new EOFException();
                }
                Path selected=selectedModel();
                if(!Files.isRegularFile(selected))throw new IOException("Нет модели "+selected.getFileName());
                if(!Files.isRegularFile(find("SubnoteSpeech")))throw new IOException("Нужен модуль SubnoteSpeech для вашей ОС");
                if(closed)return;
                if(!recognizer.asset.valid())throw new IOException("Проверьте модель "+selected.getFileName());
                if(closed)return;
                input=openInput(source);
                if(closed)return;
                engine=new Decoder(selected,phrases?"--phrase":"");
                if(closed)return;
                engine.open();
                if(closed)return;
                var consumer=Media.work.submit(this::decode);
                try(var vad=VoiceGate.open();var in=new DataInputStream(new BufferedInputStream(input.getInputStream()))){
                    var frames=new byte[160*4];
                    var floats=ByteBuffer.wrap(frames).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
                    float[] block=new float[160];
                    var chunks=new Chunks(accelerated);
                    while(!closed){
                        if(in.readNBytes(frames,0,frames.length)!=frames.length){
                            var last=chunks.finish();
                            if(last!=null)enqueue(queue,last);
                            if(!closed && queue.offer(EOF,2,TimeUnit.SECONDS)){
                                try{consumer.get(20,TimeUnit.SECONDS);}catch(TimeoutException timeout){}
                            }
                            throw new EOFException();
                        }
                        floats.rewind();floats.get(block);
                        var window=chunks.add(block,fast && !decodingNow && queue.isEmpty()?lastPassMs:1000,vad==null?-1:vad.add(block));
                        signal.frame(now(),chunks.audible);
                        if(window==null||phrases&&!window.end||pacing.skip(window))continue;
                        enqueue(queue,window);
                    }
                }
            }catch(EOFException e){
                if(!closed&&captureErrors!=null)try{captureErrors.get(300,TimeUnit.MILLISECONDS);}catch(Exception ignored){}
                if(!closed&&drained==null)error.accept(captureFailure==null?"Захват остановлен. Проверьте устройство вывода и доступ к звуку.":captureFailure);
            }
            catch(Exception e){if(!closed&&drained==null)error.accept(e.getMessage());}
            finally{close();if(drained!=null)drained.run();}
        });
    }
    private void decode(){
        try{
            long segment=0;
            var group=new Revision.Group();
            String previous="",lastLine="",visible="";long endedAt=0,previousEnd=-1;
            Agreement stable=new Agreement(!fast,accelerated);
            boolean useOverlap=false;
            int retryAt=48000;
            while(!closed){
                var w=queue.poll(1,TimeUnit.SECONDS);
                if(closed)return;
                if(w==EOF){
                    group.flush(this::refine);
                    synchronized(this){
                        long deadline=now()+5000;
                        while(!closed&&refining&&now()<deadline)wait(Math.max(1,deadline-now()));
                    }
                    return;
                }
                if(w==null){
                    group.flush(this::refine);
                    if(now()-endedAt>=12000){group.reset();previous="";}
                    continue;
                }
                decodingNow=true;
                long started=System.nanoTime();
                // Only use context scoped to this session. A long pause or short
                // speculative prefix must not seed a new topic with old words.
                if(previousEnd>=0 && w.offset-previousEnd>16000){
                    group.flush(this::refine);group.reset();previous="";
                }
                // Do not carry prompts across a pause, a question or a low-confidence ending.
                String hint=!fast && w.valid>=25600 && previousEnd>=0 && w.offset-previousEnd<=4800 &&
                    now()-endedAt<8500 ? previous : "";
                // On sub-second bursts beam search tends to invent a longer
                // answer. Only spend the extra time on short multi-word finals.
                boolean checkEnding=w.end && !fast && !phrases &&
                    w.samples.length>=19200 && w.samples.length<=35200 && queue.isEmpty();
                // Silero retains state across pauses. Verify an isolated short
                // burst independently before treating it as a new reply.
                boolean speaking=!stable.shown.isEmpty() || w.detected && (!w.end || w.valid>=16000);
                boolean decodedOverlap=useOverlap;
                var answer=engine.decode(useOverlap?w.overlap():w.samples,useOverlap?"":hint,checkEnding,speaking);
                String text=useOverlap?trimOverlap(lastLine,answer,w.prefix.length):answer.text();
                // Only revisit a suspicious forced cut. Audio before offset is
                // context for this pass only, never appended to the PCM timeline.
                if(w.prefix.length>0 && w.valid>=32000 && !w.speculative && (w.end || w.valid>=retryAt)
                        && (wordCount(text)<=2 || wordCount(text)*2<stable.shown.size())){
                    retryAt=w.valid+12000;
                    var retry=engine.decode(useOverlap?w.samples:w.overlap(),"",false,speaking);
                    String candidate=useOverlap?retry.text():trimOverlap(lastLine,retry,w.prefix.length);
                    if(wordCount(candidate)>wordCount(text)+1 && wordCount(candidate)<=40){
                        text=candidate;answer=retry;useOverlap=!useOverlap;decodedOverlap=useOverlap;
                    }
                }
                // A long exact loop is only evidence to recheck. Keep spoken
                // repetitions unless another search confirms the shorter text.
                if(w.end && !phrases && possibleLoop(text,w.valid)){
                    var check=engine.decode(w.samples,"",true,speaking);
                    if(confirmsSingle(text,check.text())){text=check.text();answer=check;decodedOverlap=false;}
                }
                // Under load a final may be the only pass on a phrase. Retry a
                // blank result once, with a different search and no text hint.
                if(w.end && !fast && !phrases && w.detected && w.valid>=24000 &&
                        text.isBlank() && visible.isBlank() && queue.isEmpty()){
                    var retry=engine.decode(w.samples,"",!checkEnding,false);
                    if(wordCount(retry.text())>=2){text=retry.text();answer=retry;decodedOverlap=false;}
                }
                lastPassMs=(System.nanoTime()-started)/1_000_000;
                if(!w.end&&!w.speculative)pacing.observe(lastPassMs);
                if(TIMING&&w.end)System.err.println("Subnote final ms="+lastPassMs+" samples="+w.valid+" queue="+queue.size());
                decodingNow=false;
                if(w.speculative){
                    // Preview only. Intermediate inferences never influence committed history.
                    String ahead=stable.preview(text);
                    if(!closed && !ahead.isBlank() && queue.isEmpty() && !Study.key(ahead).equals(Study.key(stable.draft)))
                        events.accept(Captions.Event.text(segment,"",ahead,false));
                    continue;
                }
                int extra=decodedOverlap?w.prefix.length:0;
                var spans=WordTimes.whisper(answer.text(),answer.ticks(),w.offset-extra,w.valid+extra);
                int[] confidence=answer.confidence();
                if(decodedOverlap&&!text.equals(answer.text())){
                    if(!spans.isEmpty())spans=spans.subList(1,spans.size());
                    if(confidence.length>0)confidence=Arrays.copyOfRange(confidence,1,confidence.length);
                }
                spans=WordTimes.matching(text,spans);
                String delta=stable.accept(text,w.end,w.offset,confidence);
                var issued=spans.isEmpty()||stable.issued+wordCount(delta)>spans.size()?List.<WordTimes.Span>of():
                    WordTimes.matching(delta,spans.subList(stable.issued,stable.issued+wordCount(delta)));
                if(!delta.isEmpty()){signal.text(now());visible=Captions.join(visible,delta);}
                if(!closed && (fast || !delta.isEmpty() || w.end))
                    events.accept(new Captions.Event(segment,delta,fast?stable.draft:"",w.end,false,issued.isEmpty()?w.offset:issued.get(0).start(),issued));
                if(w.end){
                    // The last pass sees the entire utterance. Only history may revise
                    // already displayed words, so reading and selection stay stable.
                    if(!Revision.safe(visible,text))text=visible;
                    if(!closed && !text.isBlank() && wordCount(text)<=40)
                        events.accept(new Captions.Event(segment,text,"",true,true,w.offset,WordTimes.matching(text,spans)));
                    if(!closed && !fast){
                        group.add(segment,w.original(),text,this::refine);
                        int[] scores=answer.confidence();
                        previous=w.valid>=16000*4 && scores.length>0 && scores[scores.length-1]>=65 &&
                            text.equals(answer.text())?context(text):"";
                        endedAt=now();
                    }
                    useOverlap=false;retryAt=48000;
                    lastLine=text;visible="";previousEnd=w.offset+w.valid;
                    segment++;
                }
            }
        }catch(InterruptedException stopped){Thread.currentThread().interrupt();return;}
        catch(Exception e){if(!closed){error.accept("Сбой распознавания. Проверьте модель и движок.");close();}}
        finally{decodingNow=false;}
    }
    static boolean possibleLoop(String text,int samples){
        int count=wordCount(text);
        if(count<16 || count%2!=0 || (long)count*16000<4L*samples)return false;
        var keys=Arrays.stream(text.split(" ")).map(Study::key).toList();
        return keys.subList(0,count/2).equals(keys.subList(count/2,count));
    }
    static boolean confirmsSingle(String text,String check){
        String[] parts=text.split(" "),other=check.split(" ");
        if(parts.length!=other.length*2)return false;
        for(int i=0;i<other.length;i++)if(!Study.key(parts[i]).equals(Study.key(other[i])))return false;
        return true;
    }
    static int wordCount(String s){return s.isBlank()?0:s.split(" ").length;}
    static String trimOverlap(String left,Decoder.Answer result,int overlap){
        int[] times=result.ticks();
        // A matching word that starts inside the new audio is a genuine
        // repetition. Never trim it solely because the preceding word matches.
        if(times.length<2 || times[0]<0 || times[1]<times[0] || 160L*times[0]>=overlap)
            return result.text();
        return trimOverlap(left,result.text());
    }
    static String trimOverlap(String left,String right){
        if(left.isBlank()||right.isBlank())return right;
        String[] before=left.split(" "),after=right.split(" ");
        return Study.key(before[before.length-1]).equals(Study.key(after[0])) && after.length>1
            ?right.substring(after[0].length()+1):right;
    }
    static String context(String words){
        String[] parts=words.split(" ");
        // A question followed by an answer is usually a speaker change. Only
        // seed a continuation when the previous window ended mid-clause.
        if(parts.length<3||parts.length>40||Captions.stop(parts[parts.length-1]))return "";
        String value=String.join(" ",Arrays.copyOfRange(parts,Math.max(0,parts.length-24),parts.length));
        return value.length()<=240?value:"";
    }
    // One active job and one replaceable snapshot. Keep the latest overlap even
    // when long sentences arrive faster than the second pass can finish.
    private Revision waiting;
    private boolean refining;
    private final Revision.Review review=new Revision.Review();
    private synchronized void refine(Revision job){
        if(closed)return;
        waiting=job;
        if(refining)return;
        refining=true;
        Media.work.execute(()->{
            for(;;){
                Revision next;
                synchronized(this){
                    if(closed||waiting==null){refining=false;notifyAll();return;}
                    next=waiting;waiting=null;
                }
                try{
                    if(refiner==null)refiner=new Decoder(selectedModel(),"--refine");
                    if(closed){refiner.close();return;}
                    var answer=refiner.decode(next.audio(),"");
                    if(!closed){
                        if(TIMING)System.err.println("Subnote reviewed "+wordCount(answer.text())+" words");
                        review.apply(next,answer.text(),events);
                    }
                }catch(Exception failure){
                    if(refiner!=null)refiner.close();
                    refiner=null;
                }
            }
        });
    }
    public void close(){
        closed=true;
        if(feed!=null)feed.close();
        if(input!=null)input.destroyForcibly();
        if(streaming!=null)streaming.close();
        if(engine!=null)engine.close();
        if(refiner!=null)refiner.close();
        queue.clear();
    }
    static String request(Process worker,float[] samples)throws IOException{
        String text=cleanHypothesis(Study.clean(exchange(worker,samples,null)));
        return plausible(text,samples.length)?text:"";
    }
    static float normalization(float peak){
        return peak>1?1/peak:Math.max(1,Math.min(40,0.65f/Math.max(.001f,peak)));
    }
    static String exchange(Process worker,float[] samples,byte[] prompt)throws IOException{
        int n=Math.max(17600,samples.length);
        float peak=0;
        for(float value:samples)peak=Math.max(peak,Math.abs(value));
        float gain=normalization(peak);
        var buf=ByteBuffer.allocate(4+n*4).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(n);
        for(float value:samples)buf.putFloat(value*gain);
        OutputStream os=worker.getOutputStream();
        os.write(buf.array());
        if(prompt!=null){
            os.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(prompt.length).array());
            os.write(prompt);
        }
        os.flush();
        var in=new DataInputStream(worker.getInputStream());
        int bytes=Integer.reverseBytes(in.readInt());
        if(bytes<0||bytes>65536)throw new IOException("Invalid frame");
        byte[] response=new byte[bytes];in.readFully(response);
        return new String(response,StandardCharsets.UTF_8);
    }
    static boolean plausible(String clean,int length){
        int words=clean.isEmpty()?0:clean.split(" ").length;
        return words<=Math.max(3,2+length/2350)&&!clean.matches(".*\\[[A-Z ]{2,24}\\].*");
    }
    static final java.util.regex.Pattern CUE=java.util.regex.Pattern.compile(
        "(?i)[\\[(*]\\s*(?:blank_audio|music|silence|applause|singing|sings|laughter|laughs|inaudible|background noise)\\s*[\\])\\*]|[♪♫]+");
    static String cleanHypothesis(String value){
        return Study.clean(CUE.matcher(value).replaceAll(" "));
    }
    static final class Chunks {
        private final float[] buf=new float[122000];
        private final boolean accelerated;
        private int size,silence,next,between=-1;
        private double envelope,noise;
        private boolean audible;
        private int voiced;
        private final float[] lead=new float[2560];
        private int kept;
        private long position;
        private boolean detected;
        private int quiet;
        private final float[] ring=new float[1600];
        private int cursor;
        private float[] prefix=new float[0];
        private void reset(boolean cut){
            prefix=new float[cut?ring.length:0];
            for(int i=0;i<prefix.length;i++)prefix[i]=ring[(cursor+i)%ring.length];
            size=silence=voiced=quiet=0;detected=false;between=-1;next=first();
        }
        Window finish(){
            if(voiced<1280||size==0||requireSpeech&&!detected)return null;
            var w=new Window(Arrays.copyOf(buf,size+Math.max(0,3200-silence)),true,false,position-size,size,prefix,detected);
            Arrays.fill(w.samples,size,w.samples.length,0);
            reset(false);return w;
        }
        private boolean requireSpeech;
        Chunks(){this(false);}
        Chunks(boolean accelerated){this.accelerated=accelerated;next=first();}
        private static int first(){return 4320;}
        Window add(float[] block){return add(block,1000);}
        Window add(float[] block,long costMs){return add(block,costMs,-1);}
        Window add(float[] block,long costMs,int score){
            position+=block.length;
            requireSpeech=score>=0;
            double energy=0;
            for(int i=0;i<block.length;i++){
                if(!Float.isFinite(block[i]))block[i]=0;
                energy+=block[i]*block[i];
                ring[cursor]=block[i];cursor=(cursor+1)%ring.length;
            }
            double level=Math.sqrt(energy/block.length);
            // Treat quiet gaps relative to the speaker as pauses even if music,
            // compression noise or room tone prevents digital silence.
            envelope=Math.max(level,envelope*Math.pow(.995,block.length/160.0));
            noise=noise==0?level:Math.min(level,noise*1.012+1e-8);
            double gate=Math.max(0.000035,Math.max(envelope*.053,Math.min(envelope*.25,noise*1.55)));
            audible=level>=0.000035;
            boolean voice=level>=gate;
            if(size==0&&!voice){
                if(kept>=lead.length)prefix=new float[0];
                int n=Math.min(block.length,lead.length);
                if(kept+n>lead.length){System.arraycopy(lead,kept+n-lead.length,lead,0,lead.length-n);kept=lead.length-n;}
                System.arraycopy(block,block.length-n,lead,kept,n);kept+=n;return null;
            }
            if(size==0&&kept>0){System.arraycopy(lead,0,buf,0,kept);size=kept;next+=kept;kept=0;}
            if(score>=61)detected=true;
            quiet=score>=0&&score<36?quiet+block.length:0;
            if(voice)voiced+=block.length;
            System.arraycopy(block,0,buf,size,block.length);size+=block.length;
            silence=voice?0:silence+block.length;
            int gap=size-silence>88000?2400:size-silence>57600?3200:4000;
            boolean cut=size>=116800;
            boolean end=silence>=gap || cut || detected&&quiet>=6400;
            if(requireSpeech && !detected && size>8000){
                // During continuous music keep only 320 ms of pre-roll. A later
                // spoken word must not arrive at the end of a long noise window.
                System.arraycopy(buf,size-5120,buf,0,5120);
                size=5120;voiced=Math.min(voiced,size);silence=Math.min(silence,size);
                next=size;prefix=new float[0];between=-1;
            }
            if(voiced<1280||requireSpeech&&!detected){
                if(end)reset(false);
                else if(size>=next)next=size+160;
                return null;
            }
            if(size<next&&!end){
                // Spend idle time only if the previous pass fits before the next checkpoint.
                if(between<=0 || size<between)return null;
                between=-1;
                if(silence>0 || costMs+9>(next-size)/16)return null;
                return new Window(Arrays.copyOf(buf,size),false,true,position-size,size,prefix,detected);
            }
            int until=end?size:next;
            // Recheck every 100 ms, then 120 ms once the window exceeds 1.5 s.
            // Under load the input queue replaces pending partials with the newest one.
            if(!end && accelerated)next+=next<5000?960:next<24000?1600:1920;
            else if(!end)next+=next<5000?960:next<6000?1440:next<9000?2880:next<38400?3200:4000;
            between=!end && next-until>=2880?until+(next-until)/2:-1;
            // Add tail silence for the final decode without delaying live capture.
            float[] samples=Arrays.copyOf(buf,end?until+Math.max(0,3200-silence):until);
            if(end)Arrays.fill(samples,until,samples.length,0f);
            var window=new Window(samples,end,false,position-size,until,prefix,detected);
            if(end)reset(cut);
            return window;
        }
    }
    static final class Agreement {
        final List<String> shown=new ArrayList<>();
        List<String> pending=List.of();
        final boolean careful,accelerated;
        private List<String> older=List.of(),earliest=List.of();
        private long offset;
        Agreement(){this(false);}
        Agreement(boolean careful){this(careful,false);}
        Agreement(boolean careful,boolean accelerated){this.careful=careful;this.accelerated=accelerated;}
        int issued;
        String draft="";
        String preview(String text){
            var temp=new Agreement();
            temp.shown.addAll(shown);
            temp.accept(text,false);
            return temp.draft;
        }
        private static boolean startsWith(List<String> past,List<String> current,int length){
            return past.size()>=length&&past.subList(0,length).equals(current.subList(0,length));
        }
        // Find the end of the published prefix in the new hypothesis. Match
        // whole contractions, and prefer the closest boundary on an edit tie.
        private static List<String> expand(String word){
            if(word.equals("cannot"))return List.of("can","not");
            if(word.endsWith("n't")){
                String stem=switch(word){case "won't"->"will";case "can't"->"can";default->word.substring(0,word.length()-3);};
                return List.of(stem,"not");
            }
            int q=word.indexOf(39);
            if(q>0){
                String extra=switch(word.substring(q+1)){
                    case "m"->"am";case "re"->"are";case "ll"->"will";case "ve"->"have";case "s"->"is";default->"";
                };
                if(!extra.isEmpty())return List.of(word.substring(0,q),extra);
            }
            return List.of(word);
        }
        static int aligned(List<String> past,List<String> words){
            if(past.isEmpty())return 0;
            if(words.size()>=past.size()&&words.subList(0,past.size()).equals(past))return past.size();
            var a=new ArrayList<String>();
            for(String token:past)a.addAll(expand(token));
            if(a.size()>64){
                int near=alignExpanded(a,words,12);
                if(near>=0)return near;
            }
            return alignExpanded(a,words,0);
        }
        // An alignment that leaves a diagonal band of width k must cost at
        // least k+1 edits. Fall back to the full search if it could win.
        static int alignExpanded(List<String> a,List<String> words,int band){
            int n=a.size(),m=0,best=0,min=Integer.MAX_VALUE;
            int[] row=new int[n+1],next=new int[n+1];
            for(int i=1;i<=n;i++)row[i]=i;
            search: for(int j=0;j<words.size();j++){
                var parts=expand(words.get(j));
                for(String part:parts){
                    next[0]=++m;
                    int lo=1, hi=n;
                    if(band>0){
                        if(m>n+band)break search;
                        lo=Math.max(1,m-band);hi=Math.min(n,m+band);
                        if(lo>1)next[lo-1]=band+1;
                        if(hi<n)next[hi+1]=band+1;
                    }
                    for(int i=lo;i<=hi;i++)next[i]=Math.min(1+Math.min(row[i],next[i-1]),
                        row[i-1]+(part.equals(a.get(i-1))?0:1));
                    int[] tmp=next;next=row;row=tmp;
                }
                if(band>0&&m<n-band)continue;
                boolean negated=words.get(j).endsWith("n't") && m>=2 && parts.get(0).equals(a.get(n-1));
                int cost=row[n]*100+Math.abs(n-m)-(negated?50:0);
                if(cost<min){min=cost;best=j+1;}
            }
            return band>0&&min>=(band+1)*100-50?-1:best;
        }
        private void resetWindow(){
            earliest=older=pending=List.of();
        }
        String accept(String text,boolean end){return accept(text,end,0);}
        String accept(String text,boolean end,long start){return accept(text,end,start,new int[0]);}
        String accept(String text,boolean end,long start,int[] confidence){
            if(offset!=start){offset=start;resetWindow();}
            draft="";
            try{
                var words=new ArrayList<>(Arrays.asList(text.split("\\s+")));
                words.removeIf(w->Study.key(w).isEmpty());
                var keys=new ArrayList<>(words.stream().map(Study::key).toList());
                if(keys.isEmpty()||keys.size()>40)return "";
                int from=aligned(shown,keys);issued=from;
                int count=0;
                var fresh=keys.subList(from,keys.size());
                while(count<fresh.size() && (end || (count<pending.size()&&pending.get(count).equals(fresh.get(count)))))count++;
                // A short word at the end of one pass often grows a suffix on the next.
                // Keep it one more pass when a new unfinished tail has just appeared.
                if(careful && !end && count>1 && count==pending.size() && count<fresh.size()
                    && fresh.get(count-1).length()<=3 && !Captions.clause(words.get(from+count-1)))count--;
                if(careful && !end && (accelerated||confidence.length==keys.size())){
                    if(shown.isEmpty()&&words.size()==1&&words.get(0).length()>12)count=0;
                    // Two consistent passes are enough for a confident word.
                    // Unscored/ambiguous trailing fragments need more context.
                    boolean sure=count>0 && confidence.length==keys.size() && confidence[from+count-1]>=90;
                    if(!sure){
                        if(shown.isEmpty())while(count>0&&!startsWith(older,fresh,count))count--;
                        if(count>0 && count==fresh.size() && !startsWith(older,fresh,count))count--;
                        if(count>0 && count==fresh.size() && fresh.get(count-1).length()<=3
                                && !startsWith(earliest,fresh,count))count--;
                        if(count>0 && count==pending.size() && fresh.size()>=count+2
                                && older.size()==count)count--;
                    }
                    // Delay an uncertain lexical token, never rewrite visible text.
                    // Ordinary words retain the fast path. The final pass flushes
                    // the suffix even when it never reached the threshold.
                    if(confidence.length==keys.size())for(int k=0;k<count;k++){
                        int score=confidence[from+k];
                        if((score<85 && !startsWith(older,fresh,k+1))
                            || (score<60 && (!startsWith(earliest,fresh,k+1)||k+1==fresh.size()))){
                            count=k;break;
                        }
                    }
                    // A guessed full stop on a one- or two-word answer often
                    // precedes a different final noun. Keep just that word pending.
                    if(count>0 && count==fresh.size() && words.size()<=2 && (!sure||words.size()==2) &&
                            Captions.stop(words.get(words.size()-1)))count--;
                    earliest=older.subList(Math.min(count,older.size()),older.size());
                    older=pending.subList(Math.min(count,pending.size()),pending.size());
                }
                pending=List.copyOf(fresh.subList(count,fresh.size()));
                if(!end && pending.size()<=4 && !pending.isEmpty())
                    draft=String.join(" ",words.subList(from+count,words.size()));
                shown.addAll(fresh.subList(0,count));
                if(shown.size()>40)shown.subList(0,shown.size()-40).clear();
                return String.join(" ",words.subList(from,from+count));
            }finally{if(end){shown.clear();resetWindow();offset=0;}}
        }
    }
}
