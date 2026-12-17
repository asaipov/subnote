import java.awt.*;
import javax.swing.*;

// One vertical reading surface; only very long selections need scrolling.
final class ReadingPane extends JPanel implements Scrollable {
    private final JTextArea original,meaning,context;
    private int divider;
    ReadingPane(JTextArea original,JTextArea meaning,JTextArea context){
        super(null);setOpaque(false);
        this.original=original;this.meaning=meaning;this.context=context;
        add(original);add(meaning);add(context);
    }
    private int row(JTextArea area,int y,int width,boolean apply){
        width=Math.max(100,width-10);
        if(area.getWidth()!=width)area.setSize(width,Math.max(1,area.getHeight()));
        int h=Math.max(area.getFontMetrics(area.getFont()).getHeight(),area.getPreferredSize().height);
        if(apply)area.setBounds(2,y,width,h);
        return y+h;
    }
    private int measure(int width,boolean apply){
        int y=row(original,2,width,apply);
        y=row(meaning,y+10,width,apply);
        if(apply)divider=y+10;
        return row(context,y+21,width,apply)+4;
    }
    int heightFor(int width){return measure(width,false);}
    public void doLayout(){measure(getWidth(),true);}
    public Dimension getPreferredSize(){
        int width=getParent() instanceof JViewport v&&v.getWidth()>0?v.getWidth():Math.max(320,getWidth());
        return new Dimension(width,heightFor(width));
    }
    protected void paintComponent(Graphics g){
        super.paintComponent(g);g.setColor(Glass.white(58));g.drawLine(2,divider,getWidth()-8,divider);
    }
    public boolean getScrollableTracksViewportWidth(){return true;}
    public boolean getScrollableTracksViewportHeight(){return false;}
    public Dimension getPreferredScrollableViewportSize(){return getPreferredSize();}
    public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 20;}
    public int getScrollableBlockIncrement(Rectangle r,int o,int d){return Math.max(20,r.height-32);}
}
