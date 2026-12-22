import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import static java.nio.charset.StandardCharsets.UTF_8;

final class AlignmentTest {
    static void run()throws Exception{
        var random=new Random(145210);
        for(String alphabet:List.of("abcdeüä","가나다라마바자","αβγδεζηθι","ابتدركلمن","абвгдежзи")){
            for(int i=0;i<32;i++){
                String word=GeneralizationTest.token(random,alphabet);
                String other=word+GeneralizationTest.token(random,alphabet);
                String input=word+" "+other+" "+word;
                String first=GeneralizationTest.token(random,"бвгдзкм");
                String second=GeneralizationTest.token(random,"прстфчш");
                String target=first+" "+second;
                var pick=new Study.Selection(word,input,input.lastIndexOf(word));
                var options=List.of(first,second);
                var strong=WordAlignment.parse(input,target,"0,0,810,550;2,1,861,720;");
                var hit=strong.match(pick,options);
                Tests.check(hit!=null&&hit.meaning().equals(second)&&target.substring(hit.begin(),hit.end()).equals(second));
                Tests.check(strong.match(new Study.Selection(word,input,0),options).meaning().equals(first));
                Tests.check(strong.match(new Study.Selection(word,input,word.length()+1),options)==null);
                Tests.check(WordAlignment.parse(input,target,"2,1,321,320;").match(pick,options)==null);
                Tests.check(WordAlignment.parse(input,target,"2,1,931,20;").match(pick,options)==null);
                Tests.check(WordAlignment.parse(input,target,"2,0,851,430;2,1,851,430;").match(pick,options)==null);
                var longer=strong.match(pick,List.of(second,target));
                Tests.check(longer!=null&&longer.meaning().equals(target));
                var past=List.of(word,other);
                Tests.check(Hypotheses.aligned(past,List.of(word+other,other))==1);
                Tests.check(Hypotheses.aligned(List.of(word+other),List.of(word,other,other))==2);
                Tests.check(Hypotheses.aligned(past,List.of(word,other,other))==2);
                var primary=List.of(word,other,word);
                for(double gap:new double[]{0,.25,1.5,-1,Double.NaN}){
                    var candidate=Map.of("gap",gap,"path",Map.of("text",word+" "+word+" "+word));
                    var response=Map.of("nbest",List.of(candidate));
                    Tests.check(Hypotheses.disputed(response,primary,1,3)==(gap>=0&&gap<.5?1:-1));
                    Tests.check(Hypotheses.disputed(response,primary,2,3)==-1);
                }
            }
        }
        for(String bad:List.of("","1,0,1,1","0,1,1,1","0,0,-1,1","0,0,1,1001","0,0,999,1;0,0,1,1","0,0,1","x"))
            Tests.check(WordAlignment.parse("a","b",bad)==null);
        for(String lang:List.of("de","ko")){
            Inflections forms=new Inflections(lang);
            int count=0,verbs=0;
            try(var in=new BufferedReader(new InputStreamReader(new GZIPInputStream(
                    AlignmentTest.class.getResourceAsStream("/lexicons/"+lang+".forms.gz")),UTF_8))){
                for(String row;(row=in.readLine())!=null;){
                    var fields=row.split("\t");
                    if(count++%47!=0)continue;
                    Tests.check(forms.lemmas(fields[0]).equals(Arrays.asList(fields).subList(1,fields.length)));
                    if(!fields[0].contains(" "))continue;
                    String[] pair=fields[0].split(" ");
                    String middle=GeneralizationTest.token(random,"abcde");
                    String text=pair[0]+" "+middle+" "+pair[1]+".";
                    for(int i:new int[]{0,1}){
                        var pick=new Study.Selection(pair[i],text,i==0?0:text.lastIndexOf(pair[i]));
                        Tests.check(forms.separated(pick).contains(fields[1]));
                    }
                    Tests.check(forms.separated(new Study.Selection(middle,text,pair[0].length()+1)).isEmpty());
                    verbs++;
                }
            }
            Tests.check(count>0&&(lang.equals("ko")||verbs>0));
        }
    }
}
