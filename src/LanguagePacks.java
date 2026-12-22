import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.concurrent.TimeUnit;
import static java.nio.file.StandardCopyOption.*;

final class LanguagePacks {
    static final Path ROOT=Path.of(System.getProperty("user.home"),
        Media.MAC?"Library/Application Support/Subnote":".subnote","languages");
    static final String ARCHIVE="sherpa-onnx-nemotron-3.5-asr-streaming-0.6b-160ms-int8-2026-06-11";
    static final String ARCHIVE_SHA="a81909a1780d84cff16d73c15e13e67d9d81d8839faf14870d507d8499f7a61a";
    static final String[] ASR_SHA={
        "e1b39e5e16bef578a54ed2fba5f031438e000cc36c3ea2ca49d55699d5baebd4",
        "19f9c98fc6d0a2c33a65a43b36fdb2e914c26c0aa9764be3aebc502a1e982fb0",
        "4101c7c679a0bc30483794b27a059e34e79232aa2068d78d51231a22c8b0d7ce",
        "729cc103155bafa785f9cd45746cd41cabe97eab7182fc04d594129587958f8a"};
    static final String[] FILES={"config.json","model.bin","shared_vocabulary.json","source.spm","target.spm"};
    static final String[] EN={"72901fbd8abd89fb5cf4a388f26fc681f5c4c58a1e1a88b30b879f107270e7ee",
        "fbd24e6fdfa27fb69d4bbce7968eccef693b7a6249ec09733269e96cf2d1a319",
        "558fb7414f75540fc3e9f272dac90cb85272083014978e5a8f81c7e35ae2a49b",
        "3612abfe04bf08344ba91115f0e15e228a7a15a621ea856bfd548097dbaeb43c",
        "22940e744b3a9fd166a04880938fb61f7dfa8ba4b5d2d3f6371a6c4ba8f3b019"};
    static final String[] DE={EN[0],"2534ced3ddba7feeb35745f4039a4133ac660ffcfd615e45a442471097803cf0",
        "5b8652a61db35b73b254f0390930e7174ed1bfa047acc5b2df082ff97c03c911",
        "dde526685600b958138d2b3863bf9b8be10774bf8a99573aede7db619c9b5eb0",
        "3341e4c42304e509ef8068c1b0726be116a8ad90b513c62638db210bf47b4fb6"};
    static final String[] KO={"8f6496adfc930cbfecbe8281112197705c488fab47d34b4829b06d7f478909af",
        "5504c0b30002972c876358b5505052b97e52d35a97194e595c360032cc3ee2aa",
        "e9e2f76166ced835bdb15713ee6f59d0a0ad94dde15e20858a08672f8277623d",
        "1aea2d310da74d7159aa5a52a719e9d6b4302a93a1f80d6ace6da698d6815e84",
        "d979287b55ec39523d5f43566864651771f80615dbebc57c3ddd5e77ab3e20a8"};
    static final String GERMAN="NothingSoftware/opus-mt-tc-big-de-zle-ct2-int8/resolve/85f12ad6bb475170231c23a5e1496bde74c870d1/";
    static final String KOREAN="manancode/opus-mt-ko-ru-ctranslate2-android/resolve/0281d3ca361d61b93c4a2b7793af401b443bc4b4/";
    static Path speech(){return ROOT.resolve("nemotron-3.5-160");}
    static Path translation(VideoLanguage lang){
        return lang==VideoLanguage.EN?Speech.folder().resolve("translation/ru"):ROOT.resolve(lang.code+"-ru");
    }
    // File sizes correspond to the pinned hashes above. Keep full digest
    // verification at installation and model load, off the UI thread.
    private static final long[] SPEECH_BYTES={657601518,14978075,9504438,131440};
    private static final Map<VideoLanguage,long[]> BYTES=Map.of(
        VideoLanguage.EN,new long[]{233,242630403,2152164,802747,1017004},
        VideoLanguage.DE,new long[]{233,242171023,2148905,822915,1009491},
        VideoLanguage.KO,new long[]{223,79567635,2528784,851133,1047247});
    static final Set<Path> damaged=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static boolean present(Path dir,String[] names,long[] sizes){
        if(damaged.contains(dir)||!Files.isDirectory(dir))return false;
        try{
            for(int i=0;i<names.length;i++){
                Path f=dir.resolve(names[i]);
                if(!Files.isRegularFile(f)||Files.size(f)!=sizes[i])return false;
            }
            return true;
        }catch(IOException e){return false;}
    }
    static boolean speechReady(){return present(speech(),Nemotron.FILES,SPEECH_BYTES);}
    static boolean ready(VideoLanguage lang){
        return Files.isExecutable(Speech.find("SubnoteOpus"))&&present(translation(lang),FILES,BYTES.get(lang));
    }
    static void verify(VideoLanguage lang,Path path)throws Exception{
        var hashes=switch(lang){case EN->EN;case DE->DE;case KO->KO;};
        for(int i=0;i<FILES.length;i++){
            Path f=path.resolve(FILES[i]);
            if(!Model.matches(f,hashes[i])){
                if(path.equals(translation(lang)))damaged.add(path);
                throw new IOException("Повреждён файл "+FILES[i]);
            }
        }
    }
    private static Path distribution(){
        Path root=Speech.folder();
        if(root.endsWith("Contents/Resources"))root=root.getParent().getParent().getParent();
        return root;
    }
    static Path sidecar(){return distribution().resolve("Nemotron-3.5.tar.bz2");}
    static Path offlinePack(VideoLanguage lang){
        return distribution().resolve("SubnotePacks").resolve(lang.code+"-ru");
    }
    static boolean offline(VideoLanguage lang){
        return lang!=VideoLanguage.EN&&Arrays.stream(FILES).allMatch(f->Files.isRegularFile(offlinePack(lang).resolve(f)));
    }
    static boolean offlineSpeech(){return Files.isRegularFile(sidecar());}
    static synchronized void installSpeech(Consumer<String> progress)throws Exception{
        Path staging=ROOT.resolve("asr.partial");
        Files.createDirectories(staging);
        boolean local=offlineSpeech();
        Path archive=local?sidecar():ROOT.resolve("speech.tar.bz2.part");
        progress.accept("Проверяю Nemotron 3.5…");
        if(local){
            if(!Model.matches(archive,ARCHIVE_SHA))throw new IOException("Повреждён архив Nemotron 3.5");
        }else fetch("https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/"+ARCHIVE+".tar.bz2",
            archive,ARCHIVE_SHA,475273363L,"Nemotron 3.5",progress);
        progress.accept("Распаковываю общую модель речи…");
        var cmd=new ArrayList<>(List.of(Media.WINDOWS?"tar.exe":"/usr/bin/tar","-xjf",archive.toString(),
            "-C",staging.toString(),"--strip-components=1"));
        for(String f:Nemotron.FILES)cmd.add(ARCHIVE+"/"+f);
        var proc=new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try{
            if(!proc.waitFor(240,TimeUnit.SECONDS)||proc.exitValue()!=0)throw new IOException("Не удалось распаковать Nemotron");
        }finally{if(proc.isAlive())proc.destroyForcibly();}
        for(int i=0;i<Nemotron.FILES.length;i++)if(!Model.matches(staging.resolve(Nemotron.FILES[i]),ASR_SHA[i]))
            throw new IOException("Ошибка проверки Nemotron");
        publish(staging,speech());
        if(!local)Files.deleteIfExists(archive);
    }
    static synchronized void install(VideoLanguage lang,Consumer<String> progress)throws Exception{
        install(lang,offline(lang)?offlinePack(lang):null,progress);
    }
    static synchronized void install(VideoLanguage lang,Path local,Consumer<String> progress)throws Exception{
        if(lang==VideoLanguage.EN)throw new IllegalArgumentException();
        if(!speechReady())installSpeech(progress);
        var stage=ROOT.resolve(lang.code+".partial");
        Files.createDirectories(stage);
        var hashes=lang==VideoLanguage.DE?DE:KO;
        long[] limits=BYTES.get(lang);
        String base="https://huggingface.co/"+(lang==VideoLanguage.DE?GERMAN:KOREAN);
        for(int i=0;i<FILES.length;i++){
            Path path=stage.resolve(FILES[i]);
            if(local!=null){
                progress.accept("Устанавливаю OPUS-MT с диска · "+(i+1)+"/5");
                Path source=local.resolve(FILES[i]);
                if(!Files.isRegularFile(source)||Files.size(source)>limits[i])throw new IOException("Некорректный файл "+FILES[i]);
                Files.copy(source,path,REPLACE_EXISTING);
            }else fetch(base+FILES[i],path,hashes[i],limits[i],"OPUS-MT · "+(i+1)+"/5",progress);
        }
        progress.accept("Проверяю перевод на русский…");
        try(var probe=new Opus()){
            String answer=probe.request(lang,stage,lang==VideoLanguage.DE?"Guten Morgen!":"안녕하세요.");
            if(!answer.matches(".*[А-Яа-яЁё].*"))throw new IOException("Модель не вернула перевод на русский");
        }
        publish(stage,translation(lang));
    }
    static void publish(Path stage,Path target)throws IOException{
        Path previous=target.resolveSibling(target.getFileName()+".old");
        if(Files.exists(previous)&&!Files.exists(target))Files.move(previous,target,ATOMIC_MOVE);
        if(Files.exists(previous))removeTree(previous);
        if(Files.exists(target))Files.move(target,previous,ATOMIC_MOVE);
        try{Files.move(stage,target,ATOMIC_MOVE);}
        catch(IOException e){if(Files.exists(previous))Files.move(previous,target,ATOMIC_MOVE);throw e;}
        damaged.remove(target);
        removeTree(previous);
    }
    private static void removeTree(Path path)throws IOException{
        if(!Files.exists(path))return;
        try(var files=Files.walk(path)){for(Path p:files.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}
    }
    static synchronized void remove(VideoLanguage lang)throws IOException{
        if(lang==VideoLanguage.EN)throw new IllegalArgumentException();
        removeTree(translation(lang));removeTree(ROOT.resolve(lang.code+".partial"));
        // Removing a translator must not disable standalone subtitles.
    }
    static synchronized void removeSpeech()throws IOException{
        if(ready(VideoLanguage.DE)||ready(VideoLanguage.KO))throw new IOException("Сначала удалите пакеты перевода");
        removeTree(speech());removeTree(ROOT.resolve("asr.partial"));
        Files.deleteIfExists(ROOT.resolve("speech.tar.bz2.part"));
    }
    // Reissue Range after a disconnect. A server ignoring Range replaces the partial file.
    static void fetch(String url,Path file,String hash,long limit,String label,Consumer<String> progress)throws Exception{
        if(Files.isRegularFile(file)&&Model.matches(file,hash))return;
        long offset=Files.exists(file)?Files.size(file):0;
        if(offset>=limit)offset=0;
        URL next=new URL(url);
        for(int redirects=0;redirects<10;redirects++){
            if(!"https".equals(next.getProtocol()))throw new IOException("Нужен HTTPS");
            var connection=(HttpURLConnection)next.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(12000);connection.setReadTimeout(35000);
            if(offset>0)connection.setRequestProperty("Range","bytes="+offset+"-");
            try{
                int code=connection.getResponseCode();
                if(code>=300&&code<400){next=new URL(next,connection.getHeaderField("Location"));continue;}
                if(code==416&&offset>0){offset=0;next=new URL(url);continue;}
                if(code==200)offset=0;
                else if(code!=206||!Objects.toString(connection.getHeaderField("Content-Range"),"").startsWith("bytes "+offset+"-"))
                    throw new IOException("HTTP "+code);
                var mode=offset>0?StandardOpenOption.APPEND:StandardOpenOption.TRUNCATE_EXISTING;
                long total=connection.getContentLengthLong(),size=offset;
                if(total>0&&total+offset>limit)throw new IOException("Неожиданный размер файла");
                long last=0;
                try(var in=connection.getInputStream();var out=Files.newOutputStream(file,StandardOpenOption.CREATE,mode)){
                    byte[] data=new byte[65536];
                    for(int n;(n=in.read(data))!=-1;){
                        size+=n;if(size>limit)throw new IOException("Превышен размер файла");
                        out.write(data,0,n);
                        if(System.nanoTime()-last>150000000L){
                            progress.accept(label+" · "+(total>0?size*100/(total+offset)+" %":size/1000000+" МБ"));
                            last=System.nanoTime();
                        }
                    }
                }
                if(total>=0&&size!=total+offset)throw new EOFException("Загрузка прервана");
                if(!Model.matches(file,hash)){Files.delete(file);throw new IOException("Не совпала контрольная сумма");}
                return;
            }finally{connection.disconnect();}
        }
        throw new IOException("Слишком много перенаправлений");
    }
}
