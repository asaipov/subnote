import java.nio.file.*;
import java.util.*;
import java.io.*;
import java.util.zip.*;
import java.security.*;

// Called only by the instrumented copy compiled for the audit.
final class Capture {
    static BufferedWriter out;
    static void emit(int samples,String state,String json){
        try{out.write(samples+"\t"+state+"\t"+json+"\n");}
        catch(IOException e){throw new UncheckedIOException(e);}
    }
    public static void main(String[] args)throws Exception{
        var dir=Path.of(args[0]);var lang=VideoLanguage.valueOf(args[1]);
        var profile=new AudioProfile("",args[2].contains("vad"),args[2].contains("level"),true);
        var dest=dir.resolve(args[2]);Files.createDirectories(dest);
        var stats=new AudioStats();
        try(var n=new Nemotron(new Nemotron.Config(true,"",false,true,false,false,lang),profile,stats)){
            for(String line:Files.readAllLines(dir.resolve(lang.code+".ref"))){
                var cols=line.split("\t");
                var bin=dir.resolve(cols[0]);
                var log=dest.resolve(cols[0]+".gz");
                if(Files.exists(log))continue;
                var tmp=dest.resolve(cols[0]+".tmp");
                var pub=new Nemotron.Publisher(false,false,e->{});
                var digest=MessageDigest.getInstance("SHA-256");
                try(var f=new DigestInputStream(Files.newInputStream(bin),digest);
                    var sink=new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(tmp))))){
                    out=sink;
                    n.run(f,()->false,new Speech.Signal(),pub,false);
                    if(!HexFormat.of().formatHex(digest.digest()).equals(cols[5])||stats.gateFailed)throw new IOException(cols[0]);
                }
                Files.move(tmp,log);
                System.out.println(cols[0]+"\t"+cols[4]+"\t"+Files.size(log));
            }
        }
    }
}
