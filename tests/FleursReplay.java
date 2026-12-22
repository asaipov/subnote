import java.nio.file.*;
import java.util.*;
import java.security.MessageDigest;
import java.text.Normalizer;

// Offline replay. .ref columns are PCM file, FLEURS id, original WAV,
// transcription and sample count. Only the PCM bytes reach the recognizer.
public final class FleursReplay {
    static List<String> units(String s,boolean chars){
        String value=Normalizer.normalize(s.toLowerCase(Locale.ROOT),Normalizer.Form.NFC)
            .replaceAll("[^\\p{L}\\p{N}]+"," ").strip();
        if(value.isBlank())return List.of();
        if(!chars)return List.of(value.split(" "));
        return value.replace(" ","").codePoints().mapToObj(Character::toString).toList();
    }
    static int distance(List<String> ref,List<String> hyp){
        int[] row=new int[hyp.size()+1];
        Arrays.setAll(row,i->i);
        for(String word:ref){
            int previous=row[0]++;
            for(int j=1;j<row.length;j++){
                int old=row[j];
                row[j]=word.equals(hyp.get(j-1))?previous:1+Math.min(previous,Math.min(old,row[j-1]));
                previous=old;
            }
        }
        return row[hyp.size()];
    }
    public static void main(String[] args)throws Exception{
        var root=Path.of(args[0]);
        System.out.println("language\tid\twav\tseconds\tunits\tfirst_errors\thistory_errors\tpcm_sha256");
        var languages=args.length==1?List.of(VideoLanguage.DE,VideoLanguage.KO):
            Arrays.stream(args,1,args.length).map(VideoLanguage::valueOf).toList();
        for(var lang:languages){
            var config=new Nemotron.Config(true,"",false,true,false,false,lang);
            int total=0,firstErrors=0,historyErrors=0;
            var ids=new HashSet<String>();
            try(var n=new Nemotron(config)){
                for(String row:Files.readAllLines(root.resolve(lang.code+".ref"))){
                    if(row.isBlank())continue;
                    var columns=row.split("\t");
                    var file=root.resolve(columns[0]);
                    int samples=Integer.parseInt(columns[4]);
                    if(!ids.add(columns[1])||Files.size(file)!=4L*samples)throw new AssertionError(file);
                    var flow=new Captions(Captions.Mode.BALANCED,s->true,p->{});
                    var first=new StringJoiner(" ");
                    var pub=new Nemotron.Publisher(false,false,e->{
                        if(!e.revision()&&!e.words().isEmpty())first.add(e.words());
                        flow.accept(e,0);
                    });
                    var hash=MessageDigest.getInstance("SHA-256");
                    try(var input=new java.security.DigestInputStream(Files.newInputStream(file),hash)){
                        n.run(input,()->false,new Speech.Signal(),pub,false);
                    }
                    String digest=HexFormat.of().formatHex(hash.digest());
                    if(columns.length>=6&&!columns[5].equals(digest))
                        throw new AssertionError("Mismatched audio "+file);
                    boolean chars=lang==VideoLanguage.KO;
                    var ref=units(columns[3],chars);
                    int a=distance(ref,units(first.toString(),chars));
                    int b=distance(ref,units(flow.transcript(),chars));
                    total+=ref.size();firstErrors+=a;historyErrors+=b;
                    System.out.printf(Locale.ROOT,"%s\t%s\t%s\t%.2f\t%d\t%d\t%d\t%s%n",lang,columns[1],columns[2],
                        samples/16000.,ref.size(),a,b,digest);
                }
            }
            System.err.printf("%s clips=%d units=%d first=%d history=%d%n",lang,ids.size(),total,firstErrors,historyErrors);
        }
    }
}
