import java.awt.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import javax.swing.text.*;

// One document row per segment. Only the affected row changes on a partial or correction.
final class LiveArchive {
    final JTextArea text;
    final Cinema.Timeline stamps;
    final JScrollPane scroll;
    private final Map<Long,Integer> rows=new HashMap<>();
    private final ArrayList<String> marks=new ArrayList<>();
    private final LinkedHashMap<Long,String> deferred=new LinkedHashMap<>();
    private boolean following=true,scheduled;
    private int revision;

    LiveArchive(JTextArea text,Cinema.Timeline stamps){
        this.text=text;this.stamps=stamps;
        ((DefaultCaret)text.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        scroll=Glass.scroll(text);scroll.setRowHeaderView(stamps);scroll.getRowHeader().setOpaque(false);
        var bar=scroll.getVerticalScrollBar();
        bar.addAdjustmentListener(e->{
            if(e.getValueIsAdjusting()||!scheduled)following=nearBottom();
        });
        scroll.addMouseWheelListener(e->{if(e.getWheelRotation()<0)following=false;});
    }
    boolean nearBottom(){
        var b=scroll.getVerticalScrollBar();
        return b.getMaximum()-b.getVisibleAmount()-b.getValue()<=6;
    }
    void open(List<String> past,List<String> pastTimes,Captions current,Map<Long,String> times){
        revision++;scheduled=false;following=true;rows.clear();deferred.clear();
        marks.clear();marks.addAll(pastTimes);
        var lines=new ArrayList<>(past);
        if(current!=null)for(long id:current.ids()){
            rows.put(id,lines.size());lines.add(current.line(id));marks.add(times.getOrDefault(id,""));
        }
        stamps.times=marks;
        follow();text.setText(String.join("\n",lines));text.setCaretPosition(0);
        stamps.revalidate();stamps.repaint();
    }
    private void follow(){
        if(scheduled||!following)return;
        scheduled=true;
        int ticket=revision;
        SwingUtilities.invokeLater(()->{
            if(ticket!=revision)return;
            var bar=scroll.getVerticalScrollBar();
            if(following&&!bar.getValueIsAdjusting()&&text.getSelectionStart()==text.getSelectionEnd()){
                scroll.validate();
                bar.setValue(bar.getMaximum());
            }
            scheduled=false;
        });
    }
    void change(long id,String line,String time,boolean selecting){
        if(line.isEmpty())return;
        Integer row=rows.get(id);
        boolean selected=text.getSelectionStart()!=text.getSelectionEnd();
        if(!selecting&&!selected)follow();
        try{
            if(row==null){
                rows.put(id,marks.size());marks.add(time);
                text.append((marks.size()==1?"":"\n")+line);
            }else{
                int start=text.getLineStartOffset(row);
                int end=text.getLineEndOffset(row)-(row+1<text.getLineCount()?1:0);
                String old=text.getText(start,end-start);
                boolean append=line.startsWith(old);
                if(!append&&(selecting||selected&&start<text.getSelectionEnd())){deferred.put(id,line);return;}
                if(append)text.insert(line.substring(old.length()),end);
                else text.replaceRange(line,start,end);
                deferred.remove(id);
            }
            stamps.revalidate();stamps.repaint();
        }catch(BadLocationException ex){throw new IllegalStateException(ex);}
    }
    void release(){
        var held=new LinkedHashMap<>(deferred);deferred.clear();
        held.forEach((id,line)->change(id,line,"",false));
    }
}
