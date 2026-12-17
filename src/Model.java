import java.nio.file.*;
import java.security.*;
import java.util.HexFormat;
import java.io.*;
import java.net.*;
import java.util.function.IntConsumer;
import java.util.List;

final class Model {
    record Asset(String name,String url,String sha,long limit,String label){
        Path path(){
            var direct=Path.of(System.getenv().getOrDefault("SUBNOTE_MODELS", Speech.folder().toString())).resolve(name);
            if(Files.isRegularFile(direct))return direct;
            return Path.of(System.getProperty("user.home"),Media.MAC?"Library/Application Support/Subnote/Whisper":".subnote",name);
        }
        boolean available(){return Files.isRegularFile(path());}
        boolean valid()throws Exception{return matches(path(),sha);}
        void download(IntConsumer progress)throws Exception{fetch(path(),this,progress);}
    }
    static final Asset SMALL=new Asset("ggml-small.en.bin","https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-small.en.bin",
        "c6138d6d58ecc8322097e0f987c32f1be8bb0a18532a3f88f734d1bbf9c41e5d",489000000L,"Whisper small.en · 488 МБ");
    static boolean matches(Path path,String expected)throws Exception{
        var hash=MessageDigest.getInstance("SHA-256");
        try(var in=new DigestInputStream(Files.newInputStream(path),hash)){in.transferTo(OutputStream.nullOutputStream());}
        return HexFormat.of().formatHex(hash.digest()).equals(expected);
    }
    private static void fetch(Path path,Asset asset,IntConsumer progress)throws Exception{
        Files.createDirectories(path.getParent());
        var temp=Files.createTempFile(path.getParent(),"subnote-",".part");
        try{
            var url=new URL(asset.url);
            for(int i=0;i<8;i++){
                var connection=(HttpURLConnection)url.openConnection();
                connection.setInstanceFollowRedirects(false);
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(20000);
                try{
                    int response=connection.getResponseCode();
                    if(response>=300 && response<400){
                        url=new URL(url,connection.getHeaderField("Location"));
                        if(!"https".equals(url.getProtocol()))throw new IOException("Ожидался HTTPS");
                        continue;
                    }
                    if(response!=200)throw new IOException("HTTP "+response);
                    try(var input=connection.getInputStream();var output=Files.newOutputStream(temp)){
                        byte[] bytes=new byte[65536];
                        long size=0;int last=-1;long total=connection.getContentLengthLong();if(total<=0)total=asset.limit;
                        for(int n;(n=input.read(bytes))!=-1;){
                            size+=n;
                            if(size>asset.limit)throw new IOException("Неожиданный размер модели");
                            output.write(bytes,0,n);
                            int percent=(int)Math.min(99,size*100/total);
                            if(last!=percent)progress.accept(last=percent);
                        }
                    }
                    if(!matches(temp,asset.sha))throw new IOException("Ошибка SHA-256");
                    Files.move(temp,path,StandardCopyOption.REPLACE_EXISTING);progress.accept(100);
                    return;
                }finally{connection.disconnect();}
            }
            throw new IOException("Слишком много перенаправлений");
        }finally{Files.deleteIfExists(temp);}
    }
    static void check()throws Exception{
        System.out.println("Java "+Runtime.version()+" / "+System.getProperty("os.name"));
        if(Nemotron.available()){
            try(var stream=new Nemotron(new Nemotron.Config(true,"English"))){
                System.out.println("Nemotron INT8 streaming OK");
            }
        }else if(Files.isDirectory(Nemotron.folder())||!SMALL.valid()){
            throw new IOException("Проверьте установку Nemotron INT8");
        }else{
            System.out.println("Whisper small.en SHA-256 OK");
        }
        if(Nemotron.halfAvailable())try(var stream=new Nemotron(new Nemotron.Config(true,"",false,true,false,true))){
            System.out.println("Nemotron FP16 streaming OK");
        }
        try(var gate=VoiceGate.open()){
            if(gate!=null && gate.add(new float[512])<0)throw new IOException("Silero streaming failed");
            System.out.println(gate==null?"VAD energy fallback":"Silero streaming OK");
        }
    }
}
