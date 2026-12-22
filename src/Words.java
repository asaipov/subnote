import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import javax.swing.*;
import javax.swing.text.*;
import javax.swing.event.*;

final class Words extends MouseAdapter {
    static final class Highlight extends DefaultHighlighter.DefaultHighlightPainter {
        Highlight(Color color){super(color);}
        public Shape paintLayer(Graphics raw,int start,int end,Shape bounds,JTextComponent c,View view){
            try{
                var box=view.modelToView(start,Position.Bias.Forward,end,Position.Bias.Backward,bounds).getBounds();
                var g=Glass.smooth(raw);
                var shape=new RoundRectangle2D.Float(box.x-3,box.y,box.width+6,box.height,12,12);
                g.setColor(getColor());g.fill(shape);g.setColor(Glass.white(65));g.draw(shape);g.dispose();
                box.grow(4,1);return box;
            }catch(BadLocationException ex){return null;}
        }
    }
    private final JTextArea area;
    private final Highlight hover=new Highlight(new Color(163,143,255,124));
    private Object mark;
    private int start=-1,end=-1;
    private Point pointer;
    private boolean pending,dirty;
    Words(JTextArea area){
        this.area=area;
        area.addMouseListener(this);area.addMouseMotionListener(this);
        area.getDocument().addDocumentListener(new DocumentListener(){
            public void changedUpdate(DocumentEvent e){rescan();}
            public void insertUpdate(DocumentEvent e){
                if(mark==null||e.getOffset()<=end)rescan();
            }
            public void removeUpdate(DocumentEvent e){if(mark!=null&&e.getOffset()<=end)rescan();}
            private void rescan(){
                if(pointer==null||pending)return;
                pending=true;dirty=true;
                SwingUtilities.invokeLater(()->{pending=false;if(pointer!=null)update();});
            }
        });
    }
    // Swing reports the nearest caret, which may be on the next space or even a different line.
    static int hit(JTextArea area,Point p){
        int i=area.viewToModel2D(p);
        var doc=area.getDocument();
        try{
            for(int n=i;n>=i-1 && n>=0;n--){
                if(n>=doc.getLength())continue;
                char ch=doc.getText(n,1).charAt(0);
                if(Character.isWhitespace(ch))continue;
                var left=area.modelToView2D(n);var right=area.modelToView2D(n+1);
                if(left==null||right==null||p.y<left.getY()||p.y>=left.getMaxY())continue;
                double x=left.getX();
                double to=right.getY()==left.getY()?right.getX():x+area.getFontMetrics(area.getFont()).charWidth(ch);
                if(p.x>=Math.min(x,to)&&p.x<Math.max(x,to))return n;
            }
        }catch(BadLocationException ignored){}
        return -1;
    }
    static Expressions.Hit expression(JTextArea area,int at){
        if(area.getClientProperty("subnote.language")!=VideoLanguage.EN)return null;
        int from=Math.max(0,at-Expressions.RADIUS);
        int length=Math.min(area.getDocument().getLength(),at+Expressions.RADIUS)-from;
        if(length<=0)return null;
        try{
            var hit=Expressions.at(area.getText(from,length),at-from);
            return hit==null?null:new Expressions.Hit(from+hit.start(),from+hit.end(),hit.lemma());
        }catch(BadLocationException ex){return null;}
    }
    private void update(){
        if(pointer==null)return;
        int n=hit(area,pointer);
        if(n<0){clear();return;}
        if(n>=start&&n<end&&!dirty)return;
        dirty=false;
        try{
            var doc=area.getDocument();
            int a=n,b=n+1;
            while(a>0&&!Character.isWhitespace(doc.getText(a-1,1).charAt(0)))a--;
            while(b<doc.getLength()&&!Character.isWhitespace(doc.getText(b,1).charAt(0)))b++;
            var expression=expression(area,n);
            if(expression!=null){a=expression.start();b=expression.end();}
            if(Study.key(doc.getText(a,b-a)).isBlank()){clear();return;}
            start=a;end=b;
            if(mark==null){
                mark=area.getHighlighter().addHighlight(a,b,hover);
                area.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            }else area.getHighlighter().changeHighlight(mark,a,b);
        }catch(BadLocationException ignored){clear();}
    }
    private void clear(){
        if(mark!=null){
            area.getHighlighter().removeHighlight(mark);mark=null;
            area.setCursor(Cursor.getDefaultCursor());
        }
        start=end=-1;
    }
    public void mouseMoved(MouseEvent e){pointer=e.getPoint();update();}
    public void mouseEntered(MouseEvent e){mouseMoved(e);}
    public void mouseExited(MouseEvent e){pointer=null;clear();}
    public void mousePressed(MouseEvent e){mouseExited(e);}
    public void mouseDragged(MouseEvent e){mouseExited(e);}
}
