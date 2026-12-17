import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;

// One native process per pass. A broken accelerator must not kill the capture
// session or consume another frame before the failed frame is replayed.
final class Decoder implements AutoCloseable {
    record Answer(String text,int[] confidence,int[] ticks) {
        Answer(String text,int[] confidence){this(text,confidence,new int[0]);}
        static Answer parse(String response)throws IOException {
            int tab=response.indexOf('\t');
            if(tab<0)throw new IOException("Несовместимая версия SubnoteSpeech");
            String text=Speech.cleanHypothesis(Study.clean(response.substring(tab+1)));
            int[] scores=new int[0],ticks=new int[0];
            if(tab!=0&&!text.isEmpty()){
                String[] fields=response.substring(0,tab).split(",");
                if(fields.length==text.split(" ").length){
                    scores=new int[fields.length];
                    if(fields[0].contains(":"))ticks=new int[2*fields.length];
                    for(int i=0;i<fields.length;i++){
                        try{
                            String[] parts=fields[i].split(":");
                            scores[i]=Integer.parseInt(parts[0]);
                            if(ticks.length>0){
                                if(parts.length!=3)return new Answer(text,new int[0]);
                                ticks[2*i]=Integer.parseInt(parts[1]);ticks[2*i+1]=Integer.parseInt(parts[2]);
                            }
                        }catch(NumberFormatException e){return new Answer(text,new int[0]);}
                        if(scores[i]<0||scores[i]>100)return new Answer(text,new int[0]);
                    }
                }
            }
            return new Answer(text,scores,ticks);
        }
    }
    private final Path model;
    private final String flag;
    private volatile Process worker;
    private volatile boolean closed;
    private String device;
    private final ArrayDeque<String> remaining;
    Decoder(Path model,String flag){
        this.model=model;this.flag=flag;
        remaining=new ArrayDeque<>(devices(model,flag,System.getenv().getOrDefault("SUBNOTE_ACCELERATOR","auto")));
        device=remaining.removeFirst();
    }
    static String choose(Path model,String flag,String requested){return devices(model,flag,requested).get(0);}
    static List<String> devices(Path model,String flag,String requested){
        String mode=requested.toLowerCase(Locale.ROOT);
        return order(Media.MAC,mode,name->{
            if(!Files.isExecutable(Speech.find("SubnoteSpeech"+name.toUpperCase(Locale.ROOT))))return false;
            if(!Media.WINDOWS)return true;
            String root=System.getenv("SystemRoot");
            return root!=null && Files.isRegularFile(Path.of(root,"System32",name.equals("cuda")?"nvcuda.dll":"vulkan-1.dll"));
        });
    }
    static List<String> order(boolean mac,String mode,java.util.function.Predicate<String> installed){
        boolean auto=mode.equals("auto")||mode.equals("gpu");
        List<String> result=new ArrayList<>();
        if(mac){
            if(auto||mode.equals("metal"))result.add(installed.test("metal")?"metal":"gpu");
        }else for(String name:List.of("cuda","vulkan"))
            if((auto||mode.equals(name))&&installed.test(name))result.add(name);
        result.add("cpu");
        return result;
    }
    private void retry(IOException failure)throws IOException{
        if(worker!=null)worker.destroyForcibly();
        worker=null;
        if(closed||remaining.isEmpty())throw failure;
        device=remaining.removeFirst();
        if(System.getenv("SUBNOTE_DEBUG")!=null)System.err.println("Subnote: retry on "+device);
    }
    void open()throws IOException {
        while(!closed){
            try{launch();return;}catch(IOException e){retry(e);}
        }
        throw new IOException("Остановлено");
    }
    private void launch()throws IOException {
        Path exe=Speech.find(switch(device){
            case "cuda","vulkan","metal" -> "SubnoteSpeech"+device.toUpperCase(Locale.ROOT);
            default -> "SubnoteSpeech";
        });
        var cmd=new ArrayList<>(List.of(exe.toString(),model.toString()));
        if(!flag.isEmpty())cmd.add(flag);
        var pb=new ProcessBuilder(cmd);
        pb.environment().put("SUBNOTE_WIRE_V2","1");
        if(!"off".equals(System.getenv("SUBNOTE_WORD_TIMES")))pb.environment().put("SUBNOTE_WORD_TIMES","1");
        else pb.environment().remove("SUBNOTE_WORD_TIMES");
        pb.environment().put("SUBNOTE_DEVICE",device.equals("cpu")?"cpu":"gpu");
        if(device.equals("cuda")||device.equals("vulkan"))pb.environment().put("SUBNOTE_REQUIRE_GPU","1");
        else pb.environment().remove("SUBNOTE_REQUIRE_GPU");
        Path vad=exe.resolveSibling("ggml-silero-v6.2.0.bin");
        if(Files.isRegularFile(vad)&&!"off".equals(System.getenv("SUBNOTE_VAD")))
            pb.environment().put("SUBNOTE_VAD",vad.toString());
        worker=Speech.launch(pb);
        if(closed){worker.destroyForcibly();throw new IOException("Остановлено");}
    }
    Answer decode(float[] samples,String prompt)throws IOException,InterruptedException {
        return decode(samples,prompt,false,false);
    }
    // English context is plain text. A control byte before it carries flags for
    // this frame, including whether the current utterance already emitted words.
    static String frameHint(String prompt,boolean shortFinal,boolean speaking){
        int bits=(shortFinal?1:0)|(speaking?2:0);
        return bits==0?prompt:(char)bits+prompt;
    }
    Answer decode(float[] samples,String prompt,boolean shortFinal,boolean speaking)throws IOException,InterruptedException {
        String hint=frameHint(prompt,shortFinal,speaking);
        for(;;){
            try{
                if(worker==null)open();
                Process current=worker;
                var pending=Media.work.submit(()->exchange(current,samples,hint));
                try{return pending.get(flag.equals("--refine")?30:12,TimeUnit.SECONDS);}
                catch(TimeoutException|ExecutionException failure){throw new IOException(failure);}
            }catch(IOException failure){
                retry(failure);
            }
        }
    }
    static Answer exchange(Process worker,float[] samples,String prompt)throws IOException{
        var hint=prompt.getBytes(UTF_8);
        if(hint.length>1024)hint=new byte[0];
        String response=Speech.exchange(worker,samples,hint);
        Answer answer=Answer.parse(response);
        return Speech.plausible(answer.text,samples.length)?answer:new Answer("",new int[0]);
    }
    public void close(){
        closed=true;
        Process p=worker;
        if(p!=null)p.destroyForcibly();
    }
}
