import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.nio.charset.StandardCharsets;

record AudioProfile(String bundle, boolean vad, boolean level, boolean lowMemory) {
    // Preserve the established waveform until the optional front end is enabled.
    static final AudioProfile DEFAULT=new AudioProfile("",false,false,true);
    static AudioProfile restore(java.util.prefs.Preferences p){
        return new AudioProfile(p.get("captureBundle",""),p.getBoolean("nemoVad",false),
                p.getBoolean("nemoLevel",false),p.getBoolean("nemoLowMemory",true));
    }
    void save(java.util.prefs.Preferences p){
        p.put("captureBundle",bundle);p.putBoolean("nemoVad",vad);
        p.putBoolean("nemoLevel",level);p.putBoolean("nemoLowMemory",lowMemory);
    }
    record Source(String id,String title){public String toString(){return title;}}
    static List<Source> pulseSources(String response){
        List<Source> list=new ArrayList<>();
        if(Json.object("{\"streams\":"+response+"}").get("streams") instanceof List<?> streams){
            for(var item:streams){
                if(!(item instanceof Map<?,?> row)||!(row.get("index") instanceof Number index)||
                   !(row.get("properties") instanceof Map<?,?> attrs))continue;
                String name=Objects.toString(attrs.get("application.name"),"Поток");
                String pid=Objects.toString(attrs.get("application.process.id"),"");
                if(index.longValue()<0||!pid.matches("[0-9]+"))continue;
                list.add(new Source(index.longValue()+"-"+pid,name+" · "+index.longValue()));
            }
        }
        return list;
    }
    static List<Source> sources(){
        List<Source> sources=new ArrayList<>();
        Process query=null;
        try{
            boolean pulse=!Media.MAC&&!Media.WINDOWS;
            var cmd=pulse?List.of("pactl","--format=json","list","sink-inputs"):
                    List.of(Speech.find("SubnoteCapture").toString(),"--list-apps");
            query=new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            var pipe=query.getInputStream();
            var read=Media.work.submit(()->pipe.readNBytes(1024*1024));
            if(query.waitFor(3,TimeUnit.SECONDS)&&query.exitValue()==0){
                String response=new String(read.get(1,TimeUnit.SECONDS),StandardCharsets.UTF_8);
                if(pulse)return pulseSources(response);
                for(String line:response.split("\\R")){
                    var parts=line.split("\t",2);
                    if(parts.length==2&&!parts[0].isBlank())sources.add(new Source(parts[0],parts[1]));
                }
            }
        }catch(InterruptedException ex){Thread.currentThread().interrupt();}
        catch(Exception ignored){}
        finally{if(query!=null&&query.isAlive())query.destroyForcibly();}
        return sources;
    }
}
