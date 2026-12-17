import java.awt.*;
import java.awt.event.MouseEvent;
import javax.swing.*;
import javax.swing.text.BadLocationException;

final class Interaction {
    static void run() throws Exception {
        var stable=new Speech.Agreement();
        stable.accept("I was",false);
        Tests.check(stable.preview("I was wondering").equals("I was wondering"));
        Tests.check(stable.accept("I was wondering",false).equals("I was"));
        Tests.check(stable.preview("I was wondering if").equals("wondering if"));
        Tests.check(stable.accept("I was wondering if",false).equals("wondering"));
        var fast=new Speech.Chunks();
        var slow=new Speech.Chunks();
        float[] sample=new float[160];
        java.util.Arrays.fill(sample,.01f);
        int interim=0;
        for(int i=0;i<1200;i++){
            var a=fast.add(sample,60);var b=slow.add(sample,220);
            if(a!=null && a.speculative()){interim++;if(b!=null)throw new AssertionError();}
            else if(!java.util.Objects.equals(a==null?null:a.samples().length,b==null?null:b.samples().length))
                throw new AssertionError("Changed stable checkpoints");
        }
        Tests.check(interim>0);
        SwingUtilities.invokeAndWait(()->{
            try{hover();}catch(BadLocationException ex){throw new AssertionError(ex);}
        });
    }
    static void hover()throws BadLocationException{
        var area=new JTextArea("I didn't realize\nhow much");
        area.setFont(Subnote.font(24,true));area.setSize(520,115);
        var listener=new Words(area);
        var r=area.modelToView2D(14);
        var far=area.modelToView2D(15);
        var point=new Point((int)far.getX()-1,(int)r.getCenterY());
        Tests.check(Words.hit(area,point)==14);
        Tests.check(Words.hit(area,new Point(450,point.y))==-1);
        Tests.check(Words.hit(area,new Point(5,110))==-1);
        var event=new MouseEvent(area,MouseEvent.MOUSE_MOVED,0,0,point.x,point.y,0,false);
        listener.mouseMoved(event);
        var marks=area.getHighlighter().getHighlights();
        Tests.check(marks.length==1 && marks[0].getStartOffset()==9 && marks[0].getEndOffset()==16);
        Tests.check(area.getSelectedText()==null && area.getCursor().getType()==Cursor.HAND_CURSOR);
        listener.mouseExited(event);
        Tests.check(area.getHighlighter().getHighlights().length==0);
        var second=area.modelToView2D(18);
        listener.mouseMoved(new MouseEvent(area,MouseEvent.MOUSE_MOVED,0,0,(int)second.getX()+1,(int)second.getCenterY(),0,false));
        marks=area.getHighlighter().getHighlights();
        Tests.check(marks.length==1 && marks[0].getStartOffset()==17 && marks[0].getEndOffset()==20);
        listener.mouseDragged(event);
        Tests.check(area.getHighlighter().getHighlights().length==0);
        Tests.check(Study.select(area.getText(),12,19).word().equals("realize how"));
    }
}
