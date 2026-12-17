import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.*;

final class Surface {
    static boolean dark;
    static Color ink,muted,accent,line,paper,wash,tile,rail,focus;
    static { theme(true); }
    static void theme(boolean night){
        dark=night;
        ink=night?new Color(246,246,254):Cinema.INK;
        muted=night?new Color(192,193,211):new Color(95,99,124);
        accent=night?new Color(203,187,255):new Color(90,73,203);
        line=night?new Color(66,67,81):new Color(224,225,236);
        paper=night?new Color(28,29,39):new Color(253,253,255);
        wash=night?new Color(73,64,108):new Color(232,228,255);
        tile=night?new Color(41,42,55):new Color(242,243,249);
        rail=night?new Color(34,35,47):new Color(247,247,252);
        focus=night?new Color(54,55,72):new Color(237,238,246);
    }
    static JComponent rule(){
        var l=new JPanel();l.setBackground(line);l.setPreferredSize(new Dimension(1,1));return l;
    }
    static JSlider slider(int min,int max,int value){
        var s=new JSlider(min,max,value);s.setOpaque(false);
        s.setUI(new BasicSliderUI(s){
            public void paintTrack(Graphics raw){
                var g=Glass.smooth(raw);int x=trackRect.x,y=trackRect.y+trackRect.height/2;
                g.setColor(line);g.fillRoundRect(x,y-3,trackRect.width,6,6,6);
                g.setColor(accent);g.fillRoundRect(x,y-3,xPositionForValue(s.getValue())-x,6,6,6);g.dispose();
            }
            protected Dimension getThumbSize(){return new Dimension(20,20);}
            public void paintThumb(Graphics raw){
                var g=Glass.smooth(raw);int x=thumbRect.x,y=thumbRect.y;
                g.setColor(new Color(0,0,0,30));g.fillOval(x,y+1,20,20);
                g.setColor(tile);g.fillOval(x+1,y+1,18,18);
                g.setColor(s.hasFocus()?accent:line);g.drawOval(x+1,y+1,18,18);g.dispose();
            }
            public void paintFocus(Graphics g){}
        });return s;
    }
    static JPanel panel(LayoutManager lm){return Subnote.panel(lm);}
    static JPanel row(int gap){return panel(new FlowLayout(FlowLayout.CENTER,gap,0));}
    static JPanel strip(int top,int side,int bottom){
        var p=panel(new BorderLayout(8,0));p.setBorder(new EmptyBorder(top,side,bottom,side));return p;
    }
    static JLabel label(String s,int size,Color color,boolean bold){
        var l=Subnote.label(s,size,color);l.setFont(Subnote.font(size,bold));return l;
    }
    static JLabel center(String s,int size,Color color,boolean bold){
        var l=label(s,size,color,bold);l.setHorizontalAlignment(SwingConstants.CENTER);return l;
    }
    static JPanel card(Color color,int radius,LayoutManager layout){
        var p=new JPanel(layout){
            protected void paintComponent(Graphics raw){
                if(isOpaque()){super.paintComponent(raw);return;}
                var g=Glass.smooth(raw);g.setColor(color);g.fillRoundRect(0,0,getWidth(),getHeight(),radius*2,radius*2);g.dispose();
            }
        };p.setOpaque(false);return p;
    }
    static JPanel stack(){
        var p=panel(null);p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));return p;
    }
    static void put(JPanel parent,JComponent item,int height,int gap){
        item.setAlignmentX(0f);item.setMaximumSize(new Dimension(10000,height));
        item.setPreferredSize(new Dimension(100,height));item.setMinimumSize(new Dimension(0,height));
        parent.add(item);if(gap>0)parent.add(Box.createVerticalStrut(gap));
    }
    static JButton button(String name,boolean primary,Runnable onClick){
        var b=new JButton(name){
            protected void paintComponent(Graphics raw){
                var g=Glass.smooth(raw);
                boolean hot=getModel().isRollover()||getModel().isPressed();
                Color bg=primary?(hot?accent:ink):isSelected()?wash:hot&&getClientProperty("grade")==null?focus:getBackground();
                if(bg!=null){g.setColor(bg);g.fillRoundRect(0,0,getWidth(),getHeight(),20,20);}
                if(isFocusOwner()){g.setColor(Cinema.ICE);g.setStroke(new BasicStroke(2));g.drawRoundRect(1,1,getWidth()-2,getHeight()-2,19,19);}
                if(getModel().isPressed())g.translate(0,1);
                super.paintComponent(g);g.dispose();
            }
        };
        b.setUI(new BasicButtonUI());b.putClientProperty("html.disable",true);
        b.setRolloverEnabled(false);b.setFocusPainted(false);b.setOpaque(false);b.setContentAreaFilled(false);
        b.setBorder(new EmptyBorder(9,14,9,14));b.setFont(Subnote.font(14,true));
        b.setBackground(new Color(0,0,0,0));b.setForeground(primary?paper:ink);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));b.addActionListener(e->onClick.run());
        return b;
    }
    static JTextField field(String text){
        var f=new JTextField(text){
            protected void paintComponent(Graphics raw){
                var g=Glass.smooth(raw);g.setColor(tile);
                g.fillRoundRect(0,0,getWidth(),getHeight(),20,20);
                g.setColor(hasFocus()?accent:line);g.drawRoundRect(1,1,getWidth()-2,getHeight()-2,19,19);g.dispose();
                super.paintComponent(raw);
            }
        };
        f.setUI(new BasicTextFieldUI());f.setOpaque(false);f.setBorder(new EmptyBorder(8,13,8,13));
        f.setFont(Subnote.font(15,false));f.setForeground(ink);f.setSelectionColor(Cinema.ICE);f.setSelectedTextColor(Cinema.INK);f.setCaretColor(ink);
        f.addFocusListener(new FocusAdapter(){
            public void focusGained(FocusEvent e){f.repaint();}
            public void focusLost(FocusEvent e){f.repaint();}
        });return f;
    }
    static void key(JComponent p,String key,Runnable action){
        p.registerKeyboardAction(e->action.run(),KeyStroke.getKeyStroke(key),JComponent.WHEN_IN_FOCUSED_WINDOW);
    }
    static void drag(JComponent p){
        var handler=new MouseAdapter(){
            Point delta;
            public void mousePressed(MouseEvent e){delta=SwingUtilities.convertPoint(p,e.getPoint(),SwingUtilities.getWindowAncestor(p));}
            public void mouseDragged(MouseEvent e){if(delta!=null)SwingUtilities.getWindowAncestor(p).setLocation(e.getXOnScreen()-delta.x,e.getYOnScreen()-delta.y);}
        };
        p.addMouseListener(handler);p.addMouseMotionListener(handler);
    }
    static JDialog dialog(Window owner,String title,JPanel content,int width,int height){
        var dialog=new JDialog(owner,title,Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setUndecorated(true);dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        var config=dialog.getGraphicsConfiguration();
        // A translucent Swing top-level repaints its entire backing surface on hover.
        // Keep only the video overlay transparent. Dialogs get one opaque backing.
        dialog.setBackground(paper);content.setBackground(paper);content.setOpaque(true);
        var backing=new JPanel(new BorderLayout());backing.setOpaque(true);backing.setBackground(paper);
        backing.add(content);dialog.setContentPane(backing);
        var screen=config.getBounds();var in=Toolkit.getDefaultToolkit().getScreenInsets(config);
        int w=screen.width-in.left-in.right,h=screen.height-in.top-in.bottom;
        dialog.setSize(Math.min(w,width),Math.min(h,height));
        if(!Media.MAC&&config.getDevice().isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT))
            dialog.setShape(new java.awt.geom.RoundRectangle2D.Double(0,0,dialog.getWidth(),dialog.getHeight(),36,36));
        dialog.setLocation(screen.x+in.left+(w-dialog.getWidth())/2,screen.y+in.top+(h-dialog.getHeight())/2);
        return dialog;
    }
    static JButton close(Runnable fn){
        var b=Cinema.action("close","Закрыть",fn);b.setForeground(muted);return b;
    }
}
