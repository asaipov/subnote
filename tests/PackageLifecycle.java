import java.io.IOException;
import java.nio.file.*;
import java.awt.Container;
import javax.swing.*;
import java.util.concurrent.atomic.AtomicBoolean;

public class PackageLifecycle {
    static void require(boolean value){if(!value)throw new AssertionError();}
    static JButton find(Container parent,String name){
        for(var child:parent.getComponents()){
            if(child instanceof JButton b&&name.equals(b.getName()))return b;
            if(child instanceof Container c){
                var nested=find(c,name);
                if(nested!=null)return nested;
            }
        }
        return null;
    }
    static void click(Options options,String name)throws Exception{
        var done=new AtomicBoolean();
        for(int i=0;i<200;i++){
            SwingUtilities.invokeAndWait(()->{
                var button=find(options.body,name);
                if(button!=null&&button.isEnabled()){
                    button.doClick(0);
                    done.set(true);
                }
            });
            if(done.get())return;
            Thread.sleep(50);
        }
        throw new AssertionError("Unavailable button "+name);
    }
    static void checkControls()throws Exception{
        var ref=new java.util.concurrent.atomic.AtomicReference<Options>();
        SwingUtilities.invokeAndWait(()->ref.set(new Options(LanguageSession.options(VideoLanguage.EN),5,false)));
        var options=ref.get();
        try{
            click(options,"remove-ko");
            click(options,"install-ko");
            click(options,"language-ko");
            SwingUtilities.invokeAndWait(()->{
                require(LanguagePacks.ready(VideoLanguage.KO)&&options.source.equals(Translations.OPUS));
                require(find(options.body,"remove-ko")==null);
                options.accept();
                require(options.accepted);
            });
            System.out.println("Korean settings controls OK");
        }finally{SwingUtilities.invokeAndWait(options::close);}
    }
    public static void main(String[] args)throws Exception{
        // Never run removal checks on a real or pre-existing profile.
        var home=Files.createTempDirectory("subnote-packs-");
        System.setProperty("user.home",home.toString());
        if(!LanguagePacks.ROOT.startsWith(home))throw new IllegalStateException("Profile already initialized");
        if(args.length!=1||!LanguagePacks.offlineSpeech()||!LanguagePacks.offline(VideoLanguage.KO))
            throw new IllegalArgumentException("Expected German source directory, offline Korean pack and speech archive");
        var de=VideoLanguage.DE;
        var ko=VideoLanguage.KO;
        var german=Path.of(args[0]);
        try{
            LanguagePacks.install(ko,System.out::println);
            LanguagePacks.install(de,german,System.out::println);
            require(LanguagePacks.speechReady()&&LanguagePacks.ready(de)&&LanguagePacks.ready(ko));
            try{LanguagePacks.removeSpeech();throw new AssertionError();}catch(IOException expected){}
            var broken=Files.createDirectory(home.resolve("bad"));
            for(var name:LanguagePacks.FILES)Files.copy(LanguagePacks.offlinePack(ko).resolve(name),broken.resolve(name));
            Files.writeString(broken.resolve("config.json"),"{}");
            try{LanguagePacks.install(ko,broken,s->{});throw new AssertionError();}
            catch(IOException expected){require(expected.getMessage().contains("config.json"));}
            LanguagePacks.verify(ko,LanguagePacks.translation(ko));
            for(var lang:VideoLanguage.values()){
                var q=switch(lang){case EN->"Good morning.";case DE->"Guten Morgen.";case KO->"저는 한국어를 공부하고 있어요.";};
                try(var tx=new Translations()){
                    var result=tx.get(q,Translations.OPUS,lang);
                    System.out.println(lang+" "+result);
                    require(result.toLowerCase().contains(lang==ko?"корейск":"утро"));
                }
            }
            Files.writeString(LanguagePacks.translation(ko).resolve("config.json"),"{}");
            require(!LanguagePacks.ready(ko));
            var original=LanguagePacks.offlinePack(ko).resolve("config.json");
            Files.write(LanguagePacks.translation(ko).resolve("config.json"),new byte[(int)Files.size(original)]);
            try{LanguagePacks.verify(ko,LanguagePacks.translation(ko));throw new AssertionError();}
            catch(IOException expected){require(!LanguagePacks.ready(ko));}
            LanguagePacks.install(ko,s->{});
            require(LanguagePacks.ready(ko));
            checkControls();
            LanguagePacks.remove(ko);
            require(!LanguagePacks.ready(ko)&&LanguagePacks.ready(de)&&LanguagePacks.speechReady());
            LanguagePacks.install(ko,System.out::println);
            LanguagePacks.remove(de);
            require(LanguagePacks.ready(ko)&&!LanguagePacks.ready(de)&&LanguagePacks.speechReady());
            LanguagePacks.install(de,german,System.out::println);
            require(LanguagePacks.ready(de)&&LanguagePacks.ready(ko));
            LanguagePacks.remove(de);LanguagePacks.remove(ko);
            require(LanguagePacks.speechReady());
            LanguagePacks.removeSpeech();
            require(!LanguagePacks.speechReady()&&LanguagePacks.ready(VideoLanguage.EN));
            System.out.println("Install, failed update, removal and reinstall OK");
        }finally{
            try(var files=Files.walk(home)){for(var p:files.sorted(java.util.Comparator.reverseOrder()).toList())Files.delete(p);}
        }
    }
}
