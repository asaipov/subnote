import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.text.*;
import java.util.List;

final class Cinema {
    static final Color INK=new Color(26,26,44),MUTE=new Color(83,83,106),VIOLET=new Color(105,85,200),ICE=new Color(197,196,255);
    static class Sheet extends JPanel{
        boolean light,clear,warm;
        int tip=-1;
        private boolean tipAbove;
        void pointTo(int x,boolean above){
            if(tip==x&&tipAbove==above)return;
            if(tip<0||tipAbove!=above)setBorder(new EmptyBorder(above?25:15,19,above?14:24,16));
            tip=x;tipAbove=above;
            repaint();
        }
        Sheet(boolean light,LayoutManager layout){super(layout);this.light=light;setOpaque(false);}
        protected void paintComponent(Graphics raw){
            if(clear)return;
            var g=Glass.smooth(raw);
            int w=getWidth(),h=getHeight()-(tip<0?0:10);
            if(w<8||h<8){g.dispose();return;}
            int d=Math.min(h-2,46);
            if(tipAbove)g.translate(0,10);
            var shape=new Area(new RoundRectangle2D.Double(1,1,w-2,h-2,d,d));
            if(tip>=0)shape.add(new Area(new Polygon(new int[]{tip-11,tip+11,tip},tipAbove?new int[]{3,3,-8}:new int[]{h-3,h-3,h+8},3)));
            g.setPaint(new GradientPaint(0,0,light?new Color(255,253,254,249):warm?new Color(48,44,47,251):new Color(36,37,57,251),
                w*.37f,h,light?new Color(232,232,248,244):warm?new Color(28,27,34,251):new Color(15,17,33,251)));
            g.fill(shape);
            g.setPaint(new GradientPaint(0,0,Glass.white(light?246:117),0,h,Glass.white(light?165:48)));
            g.setStroke(new BasicStroke(1.05f));g.draw(shape);g.dispose();
        }
    }
    static final class ResizeGrip extends JComponent {
        private final Icon icon=new Glass.Glyph("grip",18);
        private boolean revealed;
        ResizeGrip(){setPreferredSize(new Dimension(22,22));setForeground(Glass.WHITE);}
        void reveal(boolean next){if(next!=revealed){revealed=next;repaint();}}
        protected void paintComponent(Graphics g){
            if(revealed)icon.paintIcon(this,g,(getWidth()-18)/2,(getHeight()-18)/2);
        }
    }
    static JButton listeningButton(Runnable click){
        var b=new JButton(){
            protected void paintComponent(Graphics raw){
                var g=Glass.smooth(raw);
                int w=getWidth(),h=getHeight();
                boolean hot=getModel().isRollover(), down=getModel().isPressed();
                Color top=Surface.dark?new Color(222,213,255):new Color(255,255,255);
                Color bottom=Surface.dark?new Color(193,178,252):new Color(231,227,255);
                if(hot)bottom=Surface.dark?new Color(213,203,255):new Color(246,244,255);
                g.setPaint(new GradientPaint(0,1,down?bottom:top,0,h-2,down?bottom.darker():bottom));
                if(!isEnabled())g.setColor(new Color(200,197,221));
                g.fillRoundRect(1,1,w-2,h-2,h-2,h-2);
                g.setColor(Glass.white(125));g.drawRoundRect(1,1,w-3,h-3,h-3,h-3);
                if(isFocusOwner()){g.setColor(VIOLET);g.drawRoundRect(3,3,w-7,h-7,h-7,h-7);}
                super.paintComponent(g);g.dispose();
            }
        };
        b.setUI(new BasicButtonUI());b.setContentAreaFilled(false);b.setOpaque(false);
        b.setFont(Subnote.font(15,true));b.setIconTextGap(8);b.setPreferredSize(new Dimension(198,40));
        b.setBorder(new EmptyBorder(0,0,0,0));b.setFocusPainted(false);b.setRolloverEnabled(true);
        b.setForeground(INK);b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(e->click.run());
        return b;
    }
    static void listeningState(JButton b,boolean active,boolean draining,boolean installing,boolean saving){
        String title=draining?"Завершаю…":installing?"Подготовка…":active?"Остановить":"Включить субтитры";
        b.setText(title);b.getAccessibleContext().setAccessibleName(title);
        b.setToolTipText(active?"Остановить распознавание системного звука":"Слушать системный звук и показывать субтитры");
        b.setIcon(new Glass.Glyph(active?"stop":"wave",18));
        b.setEnabled(!draining&&!installing&&!saving);
    }
    static JButton action(String glyph,String hint,Runnable click){
        boolean filled=glyph.equals("add"),title=glyph.equals("source");
        boolean overlay=glyph.equals("history")||glyph.equals("more");
        var b=new JButton(filled?"В Anki":title?"Перевод":""){
            protected void paintComponent(Graphics raw){
                var g=Glass.smooth(raw);int w=getWidth(),h=getHeight();
                boolean hot=getModel().isRollover()||getModel().isPressed()||isFocusOwner();
                if(filled||hot||isSelected()){
                    g.setColor(filled?(!isEnabled()?MUTE:hot?Cinema.ICE:Surface.dark?new Color(200,183,255):Color.WHITE):
                        new Color(135,123,206,hot?65:46));
                    g.fillRoundRect(0,0,w,h,h,h);
                }
                if(getModel().isPressed())g.translate(0,1);
                super.paintComponent(g);
            }
        };
        b.setUI(new BasicButtonUI());b.setFocusPainted(false);b.setRolloverEnabled(true);
        b.setOpaque(false);b.setBorderPainted(false);b.setContentAreaFilled(false);b.setBorder(new EmptyBorder(0,0,0,0));
        b.setForeground(title?VIOLET:Color.WHITE);b.setFont(Subnote.font(title?12:14,true));
        b.setPreferredSize(new Dimension(filled?102:title?98:36,34));
        if(!title)b.setIcon(overlay?new Glass.OverlayGlyph(glyph,22):new Glass.Glyph(glyph,filled?17:20));
        if(overlay)b.setPreferredSize(new Dimension(38,38));
        if(filled)b.setForeground(INK);
        b.setToolTipText(hint);b.getAccessibleContext().setAccessibleName(hint);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));b.addActionListener(e->click.run());
        return b;
    }
    static JLabel statusLabel(){
        var label=new JLabel(){
            protected void paintComponent(Graphics raw){
                var g=Glass.smooth(raw);g.setFont(getFont());
                int y=(getHeight()-g.getFontMetrics().getHeight())/2+g.getFontMetrics().getAscent();
                g.setColor(new Color(0,0,15,50));
                for(int dx=-2;dx<=2;dx++)for(int dy=-1;dy<=2;dy++)g.drawString(getText(),dx+2,y+dy);
                g.setColor(getForeground());g.drawString(getText(),2,y);g.dispose();
            }
        };
        label.setFont(Subnote.font(15,true));label.setForeground(Color.WHITE);return label;
    }
    static class Subtitle extends OverlayDrag.Area{
        int shade=70;
        java.util.function.Consumer<Rectangle> afterPaint;
        boolean visibleWord(Rectangle clip,int from,int end){
            try{
                var a=modelToView2D(from);var b=modelToView2D(end-1);
                if(a==null||b==null)return false;
                var area=getVisibleRect().intersection(clip);
                return area.contains(a.getX(),a.getCenterY())&&area.contains(b.getX(),b.getCenterY());
            }catch(BadLocationException ex){return false;}
        }
        // Draw the shadow below Swing's text and highlighter so selection keeps native hit testing.
        protected void paintComponent(Graphics raw){
            if(!getText().isEmpty()){
                var g=Glass.smooth(raw);g.setFont(getFont());
                try{
                    int pos=0,n=getDocument().getLength();
                    for(int i=0;i<20&&pos<n;i++){
                        var box=modelToView2D(pos);
                        int end=Utilities.getRowEnd(this,pos);
                        if(box==null||end<pos)break;
                        String row=getText(pos,end-pos+1).stripTrailing();
                        int x=(int)box.getX(), y=(int)box.getY()+getFontMetrics(getFont()).getAscent();
                        for(int dy=-2;dy<=3;dy++)for(int dx=-2;dx<=2;dx++){
                            if(dx*dx+dy*dy>10)continue;
                            g.setColor(new Color(4,6,22,(dy<0?20:30)+shade/2));g.drawString(row,x+dx,y+dy);
                        }
                        pos=end+1;
                    }
                }catch(BadLocationException ignored){}
                g.dispose();
            }
            super.paintComponent(raw);
            if(afterPaint!=null&&isShowing()&&!isPaintingForPrint()){
                var clip=raw.getClipBounds();
                afterPaint.accept(clip==null?getVisibleRect():clip);
            }
        }
    }
    static void selectStyle(JTextArea a,boolean dark){
        Color tint=dark?new Color(112,91,224,237):new Color(189,180,254,220);
        a.setCaret(new DefaultCaret(){
            final Highlighter.HighlightPainter painter=new Words.Highlight(tint);
            protected Highlighter.HighlightPainter getSelectionPainter(){return painter;}
            public void focusLost(FocusEvent e){super.focusLost(e);setSelectionVisible(true);}
        });
        a.setSelectedTextColor(dark?Color.WHITE:INK);a.setEditable(false);new Words(a);
    }
    static class Timeline extends JComponent{
        final JTextArea archive;
        List<String> times=List.of();
        Timeline(JTextArea archive){this.archive=archive;setOpaque(false);}
        public Dimension getPreferredSize(){return new Dimension(times.isEmpty()?0:56,archive.getPreferredSize().height);}
        protected void paintComponent(Graphics raw){
            var g=Glass.smooth(raw);g.setFont(Subnote.font(11,true));g.setColor(Surface.muted);
            var clip=g.getClipBounds();
            try{
                int first=archive.getLineOfOffset(Math.max(0,archive.viewToModel2D(new Point(0,clip.y))));
                for(int i=first;i<Math.min(times.size(),archive.getLineCount());i++){
                    var box=archive.modelToView2D(archive.getLineStartOffset(i));
                    if(box==null||box.getY()>clip.getMaxY())break;
                    g.drawString(times.get(i),0,(int)box.getY()+archive.getFontMetrics(archive.getFont()).getAscent()-1);
                }
            }catch(BadLocationException ignored){}
            g.dispose();
        }
    }
    static String stamp(double value){
        int n=(int)Math.max(0,value);
        return String.format("%02d:%02d",n/60,n%60);
    }
}
