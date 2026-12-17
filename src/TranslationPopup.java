import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
import javax.swing.text.BadLocationException;
import javax.swing.text.Utilities;

// Keep the video overlay stationary even when a longer translation arrives.
final class TranslationPopup extends JDialog {
    private static final int GAP=6;
    private final Cinema.Sheet card;
    TranslationPopup(JFrame owner,Cinema.Sheet card,Runnable dismiss){
        super(owner,"Перевод",false);
        this.card=card;
        setUndecorated(true);
        setAutoRequestFocus(false);
        getRootPane().putClientProperty("apple.awt.draggableWindowBackground",Boolean.FALSE);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter(){
            @Override public void windowClosing(WindowEvent e){dismiss.run();}
        });
        getRootPane().registerKeyboardAction(e->dismiss.run(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        setContentPane(card);
        if(getGraphicsConfiguration().getDevice().isWindowTranslucencySupported(
                GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT)){
            setBackground(new Color(0,0,0,0));
            getRootPane().setOpaque(false);getLayeredPane().setOpaque(false);
        }else setBackground(Cinema.INK);
    }

    // Only the two edge lines matter, even for a selection spanning many pages.
    record Anchor(Rectangle first,Rectangle last){
        Anchor offset(int dx,int dy){
            var a=new Rectangle(first);var b=new Rectangle(last);
            a.translate(dx,dy);b.translate(dx,dy);
            return new Anchor(a,b);
        }
    }
    static Anchor selection(JTextArea field,JComponent root){
        int from=field.getSelectionStart(),to=field.getSelectionEnd();
        if(from>=to)return null;
        try{
            Rectangle view=field.getVisibleRect();
            if(view.isEmpty())return null;
            int first=Math.max(from,field.viewToModel2D(new Point(view.x,view.y)));
            int last=Math.min(to-1,field.viewToModel2D(new Point(view.x+view.width-1,view.y+view.height-1)));
            if(last<first)return null;
            int end=Math.min(last,Utilities.getRowEnd(field,first));
            int start=Math.max(first,Utilities.getRowStart(field,last));
            if(end<first||start>last)return null;
            var a=edge(field,first,end,view);
            var b=edge(field,start,last,view);
            if(a.isEmpty()||b.isEmpty())return null;
            if(field instanceof Cinema.Subtitle){
                // Protect the other visible subtitle line while pointing at the selected words.
                var top=field.modelToView2D(0);
                var bottom=field.modelToView2D(field.getDocument().getLength()-1);
                if(top!=null&&bottom!=null){
                    a.y=Math.max(view.y,(int)top.getY());
                    b.height=Math.min(view.y+view.height,(int)bottom.getMaxY())-b.y;
                }
            }
            return new Anchor(SwingUtilities.convertRectangle(field,a,root),SwingUtilities.convertRectangle(field,b,root));
        }catch(BadLocationException ex){return null;}
    }
    private static Rectangle edge(JTextArea field,int from,int to,Rectangle view)throws BadLocationException{
        var left=field.modelToView2D(from);var right=field.modelToView2D(to);
        if(left==null||right==null)return new Rectangle();
        var bounds=left.getBounds().union(right.getBounds());
        bounds.width+=field.getFontMetrics(field.getFont()).charWidth(field.getText(to,1).charAt(0));
        return bounds.intersection(view);
    }

    record Placement(Rectangle bounds,int tip,boolean below){}
    static Placement place(Rectangle screen,Anchor anchor,Dimension size,Rectangle... controls){
        int w=Math.min(size.width,screen.width),h=Math.min(size.height,screen.height);
        int under=anchor.last.y+anchor.last.height+GAP;
        int over=anchor.first.y-GAP;
        int bottom=screen.y+screen.height;
        boolean below=under+h<=bottom||over-h<screen.y&&bottom-under>=over-screen.y;
        Placement preferred=onSide(screen,anchor,w,h,below,under,over);
        for(var control:controls){
            if(!preferred.bounds.intersects(control))continue;
            if(below&&over-h>=screen.y){
                var alternate=onSide(screen,anchor,w,h,false,under,over);
                if(java.util.Arrays.stream(controls).noneMatch(alternate.bounds::intersects))return alternate;
            }
            // Keep the history close button accessible near the bottom of the screen.
            int left=control.x-GAP-w;
            if(left>=screen.x&&left<preferred.bounds.x){
                int tip=Math.min(w-24,preferred.tip+preferred.bounds.x-left);
                preferred=new Placement(new Rectangle(left,preferred.bounds.y,w,h),tip,below);
            }
        }
        return preferred;
    }
    private static Placement onSide(Rectangle screen,Anchor anchor,int w,int h,boolean below,int under,int over){
        int bottom=screen.y+screen.height;
        Rectangle line=below?anchor.last:anchor.first;
        int x=line.x+line.width/2;
        int left=Math.max(screen.x,Math.min(x-w/2,screen.x+screen.width-w));
        int top=Math.max(screen.y,Math.min(below?under:over-h,bottom-h));
        return new Placement(new Rectangle(left,top,w,h),Math.max(24,Math.min(w-24,x-left)),below);
    }
    void showAt(Placement where){
        card.pointTo(where.tip,where.below);
        if(!where.bounds.equals(getBounds()))setBounds(where.bounds);
        validate();
        if(!isVisible())setVisible(true);
    }
}
