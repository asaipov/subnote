import java.util.*;

// A link is a hint, not a standalone translation. Keep source and target
// offsets tied to the exact strings decoded in the same request.
record WordAlignment(String source,String target,List<Link> links) {
    record Link(int from,int to,int share,int weight){}
    record Match(String meaning,int begin,int end){}
    static final String MARK="\t@a1:";
    static WordAlignment parse(String source,String target,String encoded){
        if(encoded.isEmpty()||encoded.length()>16384)return null;
        int n=source.split(" ").length,m=target.split(" ").length,prior=-1;
        var links=new ArrayList<Link>();
        try{
            for(String value:encoded.split(";")){
                var f=value.split(",",-1);
                if(f.length!=4)return null;
                int a=Integer.parseInt(f[0]),b=Integer.parseInt(f[1]);
                int share=Integer.parseInt(f[2]),mass=Integer.parseInt(f[3]);
                if(a<0||a>=n||b<=prior||b>=m||share<0||share>1000||mass<0||mass>1000)return null;
                links.add(new Link(a,b,share,mass));prior=b;
            }
        }catch(NumberFormatException e){return null;}
        return links.isEmpty()?null:new WordAlignment(source,target,List.copyOf(links));
    }
    private static int[] offsets(String[] parts){
        int[] starts=new int[parts.length];
        for(int i=1;i<parts.length;i++)starts[i]=starts[i-1]+parts[i-1].length()+1;
        return starts;
    }
    // A weak link on the selected word can still have two well-supported
    // neighbours. Do not rank unrelated Russian clauses outside that interval.
    String window(Study.Selection pick){
        if(pick.offset()<0||pick.word().contains(" ")||!source.equalsIgnoreCase(pick.sentence()))return "";
        String[] in=source.split(" ");
        int[] starts=offsets(in);
        int selected=-1;
        for(int i=0;i<in.length;i++)if(starts[i]<=pick.offset()&&pick.offset()<starts[i]+in[i].length())selected=i;
        if(selected<=0||selected>=in.length-1||!Study.key(in[selected]).equals(Study.key(pick.word())))return "";
        int left=-1,right=Integer.MAX_VALUE;
        for(Link l:links){
            if(l.share<=500||l.weight<100)continue;
            if(l.from==selected-1)left=Math.max(left,l.to);
            if(l.from==selected+1)right=Math.min(right,l.to);
        }
        if(left<0||right==Integer.MAX_VALUE||right<=left+1)return "";
        for(Link l:links)if(l.from==selected&&l.weight>=100&&(l.to<=left||l.to>=right))return "";
        return String.join(" ",Arrays.copyOfRange(target.split(" "),left+1,right));
    }
    Match match(Study.Selection pick,Collection<String> choices){
        String[] in=source.split(" "),original=pick.sentence().split(" ");
        if(original.length!=in.length||choices.isEmpty()||pick.offset()<0)return null;
        int first=-1,last=-1,stop=pick.offset()+pick.word().length();
        int[] start=offsets(original);
        for(int i=0;i<in.length;i++){
            // English input cleanup can remove fillers. Never guess shifted offsets.
            if(!Study.key(original[i]).equals(Study.key(in[i])))return null;
            if(start[i]<stop&&start[i]+original[i].length()>pick.offset()){
                if(first<0)first=i;
                last=i;
            }
        }
        if(first<0||!Study.key(String.join(" ",Arrays.copyOfRange(original,first,last+1))).equals(Study.key(pick.word())))return null;
        String[] out=target.split(" ");int[] offset=offsets(out);
        int[] votes=new int[out.length];
        for(Link l:links)if(l.from>=first&&l.from<=last&&l.share>500&&l.weight>=100)
            votes[l.to]=l.weight;
        // Match contiguous Russian tokens only. Don't attach isolated function
        // words or invent a phrase from unrelated maxima in the attention map.
        Match best=null;int top=0,second=0;
        for(String choice:choices){
            var words=Study.key(choice).split(" ");
            if(words.length==1&&words[0].length()<3)continue;
            for(int i=0;i+words.length<=out.length;i++){
                int sum=0;
                for(int j=0;j<words.length;j++){
                    int signal=votes[i+j];
                    int agreement=ContextMeaning.agreement(words[j],out[i+j]);
                    if(signal==0||agreement==0){sum=0;break;}
                    sum+=signal*agreement;
                }
                if(sum==0)continue;
                int score=sum/words.length;
                // Two glosses for one target span can be inflections of
                // the same lemma. A literal match wins on that span only.
                int end=i+words.length-1;
                int stopAt=offset[end]+out[end].length();
                if(best!=null&&best.begin()==offset[i]&&best.end()==stopAt&&score!=top){
                    if(score>top){top=score;best=new Match(choice,offset[i],stopAt);}
                    continue;
                }
                if(score>top){
                    second=top;top=score;
                    best=new Match(choice,offset[i],stopAt);
                }else second=Math.max(second,score);
            }
        }
        if(best==null||second*5>=top*4)return null;
        // A preposition or other dependent can align to a different source
        // token. Keep the full dictionary phrase when it actually contains
        // the anchored translation, while highlighting only the proven span.
        if(choices.size()>1){
            var context=ContextMeaning.decide(pick,"",choices,target).meaning();
            if(!context.isBlank()&&context.length()>best.meaning().length()){
                String[] words=Study.key(context).split(" ");
                for(int i=0;i+words.length<=out.length;i++){
                    int end=i+words.length-1;
                    if(offset[i]>best.begin()||offset[end]+out[end].length()<best.end())continue;
                    boolean fits=true;
                    for(int j=0;j<words.length;j++){
                        if(ContextMeaning.agreement(words[j],out[i+j])==0){fits=false;break;}
                    }
                    if(fits)return new Match(context,best.begin(),best.end());
                }
            }
        }
        return best;
    }
}
