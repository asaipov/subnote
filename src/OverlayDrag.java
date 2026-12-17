import javax.swing.*;
import java.awt.*;
import java.awt.event.*;

// Attach only inside the overlay. A gesture belongs to the component where it began.
final class OverlayDrag extends MouseAdapter {
    private Point offset;
    private Window owner;
    static boolean background(Component c,Component grip){
        return c!=grip && !(c instanceof AbstractButton || c instanceof JScrollBar ||
            c instanceof javax.swing.text.JTextComponent || c instanceof JSlider);
    }
    void install(Component c,Component grip){
        if(!background(c,grip))return;
        c.addMouseListener(this);c.addMouseMotionListener(this);
        if(c instanceof Container box)for(Component child:box.getComponents())install(child,grip);
    }
    public void mousePressed(MouseEvent e){
        if(!SwingUtilities.isLeftMouseButton(e))return;
        owner=SwingUtilities.getWindowAncestor(e.getComponent());
        if(owner instanceof TranslationPopup)owner=owner.getOwner();
        if(owner!=null)offset=new Point(e.getXOnScreen()-owner.getX(),e.getYOnScreen()-owner.getY());
    }
    public void mouseDragged(MouseEvent e){
        if(owner!=null&&offset!=null)owner.setLocation(e.getXOnScreen()-offset.x,e.getYOnScreen()-offset.y);
    }
    public void mouseReleased(MouseEvent e){owner=null;offset=null;}

    static class Area extends JTextArea {
        private final OverlayDrag moving=new OverlayDrag();
        private boolean blank;
        @Override protected void processMouseEvent(MouseEvent e){
            if(SwingUtilities.isLeftMouseButton(e)){
                if(e.getID()==MouseEvent.MOUSE_PRESSED){
                    blank=Words.hit(this,e.getPoint())<0;
                    if(blank)moving.mousePressed(e);
                }
                if(blank){
                    if(e.getID()==MouseEvent.MOUSE_RELEASED)moving.mouseReleased(e);
                    if(!isEditable())return;
                }
            }
            super.processMouseEvent(e);
        }
        @Override protected void processMouseMotionEvent(MouseEvent e){
            if(blank&&e.getID()==MouseEvent.MOUSE_DRAGGED){moving.mouseDragged(e);return;}
            super.processMouseMotionEvent(e);
        }
    }
}
