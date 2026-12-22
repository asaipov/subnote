import java.awt.*;
import java.awt.geom.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicScrollBarUI;

// Paint only the material translucently. Content remains at full contrast.
final class Glass {
    static final Color WHITE=new Color(250,249,255),INK=new Color(38,33,65),
        MUTED=new Color(209,207,229),TINT=new Color(203,193,255);
    static Color white(int a){return new Color(255,255,255,a);}
    static Graphics2D smooth(Graphics raw){
        var g=(Graphics2D)raw.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL,RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g;
    }
    static void glow(Graphics2D g,int x,int y,int radius,Color color){
        g.setPaint(new RadialGradientPaint(x,y,radius,new float[]{0,1},
            new Color[]{color,new Color(color.getRed(),color.getGreen(),color.getBlue(),0)}));
        g.fillRect(x-radius,y-radius,radius*2,radius*2);
    }
    static class Glyph implements Icon {
        final String key;
        final int size;
        Glyph(String key,int size){this.key=key;this.size=size;}
        public int getIconWidth(){return size;}
        public int getIconHeight(){return size;}
        public void paintIcon(Component c,Graphics raw,int ox,int oy){
            var g=smooth(raw);g.translate(ox,oy);g.scale(size/24.,size/24.);
            g.setColor(c.getForeground());g.setStroke(new BasicStroke(1.8f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            switch(key){
                case "brand","wave" -> {
                    if(key.equals("brand")){
                        g.setPaint(new GradientPaint(1,2,new Color(243,206,255),21,23,new Color(141,178,255)));
                    }
                    int[] heights={6,14,22,12,6};
                    for(int i=0;i<5;i++){
                        int h=heights[i];
                        g.fill(new RoundRectangle2D.Float(i*4.65f+1,12-h/2f,3.1f,h,3.1f,3.1f));
                    }
                }
                case "settings" -> {
                    for(int i=0;i<3;i++){int y=5+i*7,x=i==1?16:8;
                        g.drawLine(3,y,x-3,y);g.drawLine(x+3,y,21,y);g.drawOval(x-3,y-3,6,6);}
                }
                case "subs" -> {
                    g.drawRoundRect(2,4,20,16,5,5);g.drawLine(6,11,10,11);g.drawLine(14,11,18,11);g.drawLine(6,15,16,15);
                }
                case "cards" -> {g.drawRoundRect(2,7,20,14,4,4);g.drawLine(6,3,18,3);}
                case "languages" -> {
                    g.drawOval(2,2,20,20);g.drawOval(8,2,8,20);
                    g.drawLine(3,8,21,8);g.drawLine(3,16,21,16);
                }
                case "translate" -> {
                    g.drawLine(2,6,14,6);g.drawLine(8,3,8,6);g.drawArc(-6,-1,18,18,263,78);
                    g.drawLine(5,9,11,16);g.drawPolyline(new int[]{12,17,22},new int[]{21,9,21},3);g.drawLine(14,17,20,17);
                }
                case "player" -> {g.drawOval(2,2,20,20);g.fillPolygon(new int[]{10,10,17},new int[]{7,17,12},3);}
                case "sound" -> {
                    g.drawPolygon(new int[]{2,6,11,11,6,2},new int[]{9,9,4,20,15,15},6);
                    g.drawArc(6,6,11,12,-50,100);g.drawArc(3,2,18,20,-48,96);
                }
                case "back","forward" -> {
                    if(key.equals("forward")){g.translate(24,0);g.scale(-1,1);}
                    g.drawArc(3,4,18,18,159,291);g.drawPolyline(new int[]{11,8,11},new int[]{1,4,7},3);
                    if(key.equals("forward")){g.translate(24,0);g.scale(-1,1);}
                    g.setFont(Subnote.font(11,true));g.drawString("5",9,17);
                }
                case "more" -> {
                    for(int n:new int[]{5,12,19})g.fill(new Ellipse2D.Double(n-1.7,10.3,3.4,3.4));
                }
                case "history" -> {
                    g.drawArc(3,3,18,18,185,322);
                    g.drawPolyline(new int[]{2,3,8},new int[]{4,9,9},3);
                    g.drawPolyline(new int[]{12,12,16},new int[]{7,12,14},3);
                }
                case "close" -> {g.drawLine(6,6,18,18);g.drawLine(18,6,6,18);}
                case "play" -> {
                    var path=new Path2D.Float();path.moveTo(6,5);path.quadTo(6,2,9,4);
                    path.lineTo(20,10.5);path.quadTo(22,12,20,13.5);
                    path.lineTo(9,20);path.quadTo(6,22,6,19);path.closePath();g.fill(path);
                }
                case "pause" -> {g.fillRoundRect(5,4,5,16,3,3);g.fillRoundRect(14,4,5,16,3,3);}
                case "media" -> {
                    g.fillPolygon(new int[]{2,2,12},new int[]{5,19,12},3);
                    g.fillRoundRect(14,5,3,14,2,2);g.fillRoundRect(20,5,3,14,2,2);
                }
                case "stop" -> g.fillRoundRect(5,5,14,14,5,5);
                case "add" -> {g.drawLine(4,12,20,12);g.drawLine(12,4,12,20);}
                case "grip" -> {g.drawLine(5,18,18,5);g.drawLine(13,18,18,13);}
                case "dot" -> g.fillOval(4,4,16,16);
            }
            g.dispose();
        }
    }
    static final class OverlayGlyph extends Glyph {
        static final JLabel mask=new JLabel();
        static {mask.setForeground(new Color(0,0,12,65));}
        OverlayGlyph(String name,int size){super(name,size);}
        public void paintIcon(Component c,Graphics raw,int x,int y){

            for(int i=-1;i<=1;i++)for(int j=-1;j<=2;j++)super.paintIcon(mask,raw,x+i,y+j);
            super.paintIcon(c,raw,x,y);
        }
    }
    static void icon(JButton b,String name,int size){
        if(!(b.getIcon() instanceof Glyph old) || !old.key.equals(name))b.setIcon(new OverlayGlyph(name,size));
    }
    static JScrollPane scroll(JComponent area){
        var s=new JScrollPane(area);s.setBorder(null);s.setOpaque(false);s.getViewport().setOpaque(false);
        s.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
        s.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        var bar=s.getVerticalScrollBar();bar.setOpaque(false);bar.setPreferredSize(new Dimension(8,0));
        bar.setUI(new BasicScrollBarUI(){
            protected JButton createIncreaseButton(int dir){var b=new JButton();b.setPreferredSize(new Dimension());return b;}
            protected JButton createDecreaseButton(int dir){return createIncreaseButton(dir);}
            protected void paintTrack(Graphics g,JComponent c,Rectangle r){}
            protected void paintThumb(Graphics g,JComponent c,Rectangle r){
                var gg=smooth(g);gg.setColor(new Color(135,129,181,125));gg.fillRoundRect(r.x+1,r.y,5,r.height,5,5);gg.dispose();
            }
        });
        return s;
    }
    static native void installBlur();
    static void material(JFrame frame){
        if(!Media.MAC || frame.getBackground().getAlpha()!=0)return;
        try{
            System.load(Speech.find("libSubnoteGlass.dylib").toAbsolutePath().toString());
            installBlur();
        }catch(UnsatisfiedLinkError|SecurityException ignored){} // Painted material remains usable.
    }
}
