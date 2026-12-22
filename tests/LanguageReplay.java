import java.nio.file.*;
import java.util.*;

// Run against a packaged build with a disposable -Duser.home and the two
// test_wavs converted to mono, float32 little-endian 16 kHz PCM.
public class LanguageReplay {
    public static void main(String[] args)throws Exception{
        if(args.length!=2||!LanguagePacks.offlineSpeech())throw new IllegalArgumentException("Expected de.raw, ko.raw and local Nemotron archive");
        if(!LanguagePacks.speechReady())LanguagePacks.installSpeech(System.out::println);
        for(VideoLanguage l:List.of(VideoLanguage.DE,VideoLanguage.KO)){
            var line=new StringJoiner(" ");
            var pub=new Nemotron.Publisher(false,false,e->{
                if(!e.words().isEmpty())line.add(e.words());
                if(e.sample()<0)throw new AssertionError("Invalid timestamp");
            });
            try(var n=new Nemotron(Nemotron.Config.DEFAULT.forLanguage(l));
                var stream=Files.newInputStream(Path.of(args[l==VideoLanguage.DE?0:1]))){
                n.run(stream,()->false,new Speech.Signal(),pub,false);
            }
            System.out.println(l+" · "+line);
            if(l==VideoLanguage.DE&&!line.toString().startsWith("Alles hat ein Ende"))throw new AssertionError("DE");
            if(l==VideoLanguage.KO&&!line.toString().contains("조국"))throw new AssertionError("KO");
        }
    }
}
