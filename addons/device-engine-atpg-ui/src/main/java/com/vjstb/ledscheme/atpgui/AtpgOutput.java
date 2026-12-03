package com.vjstb.ledscheme.atpgui;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.List;
import javax.swing.*;

/** Explicit borderless output; never changes display mode, grabs exclusive access or captures a screen. */
final class AtpgOutput {
    record Display(String id, String label) { public String toString(){return label;} }
    interface Session extends AutoCloseable {
        void frame(BufferedImage image);
        void close();
    }
    interface Backend {
        List<Display> displays();
        Session open(Display display, boolean fit, Runnable stopped);
    }
    static final class Desktop implements Backend {
        public List<Display> displays() {
            if(GraphicsEnvironment.isHeadless())return List.of();
            return java.util.Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
                    .map(d->{var m=d.getDisplayMode();return new Display(d.getIDstring(),
                            d.getIDstring()+" · "+m.getWidth()+" × "+m.getHeight());}).toList();
        }
        public Session open(Display selected, boolean fit, Runnable stopped) {
            if(!SwingUtilities.isEventDispatchThread())throw new IllegalStateException("Swing EDT required");
            var device=java.util.Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
                    .filter(d->d.getIDstring().equals(selected.id())).findFirst()
                    .orElseThrow(()->new IllegalStateException("Selected display is unavailable"));
            var config=device.getDefaultConfiguration();
            var bounds=new Rectangle(config.getBounds());var transform=new AffineTransform(config.getDefaultTransform());
            var window=new JFrame(config);var canvas=new Surface(false,fit);window.setUndecorated(true);
            window.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            window.setContentPane(canvas);window.setBounds(bounds);
            var session=new Session() {
                boolean closed;
                long lastCheck=System.nanoTime();
                public void frame(BufferedImage image) {
                    if(closed)return;
                    // Display disconnect/reconfiguration stops instead of silently moving output elsewhere.
                    long now=System.nanoTime();
                    boolean current=now-lastCheck<1_000_000_000L||java.util.Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
                            .anyMatch(d->d.getIDstring().equals(selected.id())
                                    &&d.getDefaultConfiguration().getBounds().equals(bounds)
                                    &&d.getDefaultConfiguration().getDefaultTransform().equals(transform));
                    if(now-lastCheck>=1_000_000_000L)lastCheck=now;
                    if(!current){stopped.run();return;}
                    canvas.setFrame(image);
                }
                public void close(){if(closed)return;closed=true;canvas.setFrame(null);window.dispose();}
            };
            window.addWindowListener(new WindowAdapter(){public void windowClosing(WindowEvent e){stopped.run();}});
            window.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ESCAPE"),"stop");
            window.getRootPane().getActionMap().put("stop",new AbstractAction(){public void actionPerformed(ActionEvent e){stopped.run();}});
            try {window.setVisible(true);window.requestFocus();return session;}
            catch(RuntimeException failure){session.close();throw failure;}
        }
    }
    /** Preview fits logical bounds; physical output paints in device pixels, including HiDPI transforms. */
    static final class Surface extends JComponent {
        private final boolean preview,fit;
        private BufferedImage image;
        Surface(boolean preview,boolean fit){this.preview=preview;this.fit=fit;setOpaque(true);setBackground(Color.BLACK);setPreferredSize(new Dimension(480,270));}
        void setFrame(BufferedImage image){this.image=image;repaint();}
        BufferedImage frame(){return image;}
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g=(Graphics2D)graphics.create();
            try {
                g.setColor(Color.BLACK);g.fillRect(0,0,getWidth(),getHeight());
                if(image==null)return;
                int width=getWidth(),height=getHeight();
                if(!preview) {
                    AffineTransform tx=g.getTransform();
                    // Swing display transforms are axis-aligned. Keep the translated component origin.
                    double sx=tx.getScaleX(),sy=tx.getScaleY();
                    if(sx<=0||sy<=0||tx.getShearX()!=0||tx.getShearY()!=0)return;
                    width=(int)Math.round(width*sx);height=(int)Math.round(height*sy);
                    g.scale(1/sx,1/sy);
                }
                Rectangle target=placement(width,height,image.getWidth(),image.getHeight(),preview||fit);
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                g.drawImage(image,target.x,target.y,target.width,target.height,null);
            } finally {g.dispose();}
        }
    }
    static Rectangle placement(int width,int height,int imageWidth,int imageHeight,boolean fit) {
        if(width<=0||height<=0)return new Rectangle();
        int w=imageWidth,h=imageHeight;
        if(fit) {
            if((long)width*imageHeight<=(long)height*imageWidth){w=width;h=Math.max(1,(int)((long)imageHeight*width/imageWidth));}
            else{h=height;w=Math.max(1,(int)((long)imageWidth*height/imageHeight));}
        }
        return new Rectangle(Math.floorDiv(width-w,2),Math.floorDiv(height-h,2),w,h);
    }
}
