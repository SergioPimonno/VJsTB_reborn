package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.ScreenPath;
import com.vjstb.ledscheme.model.ScreenPath.Point;
import com.vjstb.ledscheme.service.ScreenGeometry;
import com.vjstb.ledscheme.service.ScreenPathEdits;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/** Top-plan navigation is independent of geometry edits: only explicit Fit changes framing. */
final class ScreenPathPlan extends JPanel {
    interface Host {
        ScreenPath path(); ScreenGeometry.Result fit(); List<ScreenGeometry.Column> columns();
        List<Point> points(int section); int selectedSegment(); int selectedPoint();
        void select(int section,int point); void beginDrag(); void move(int section,int point,Point value);
        default boolean showJointAngles(){return false;}
    }
    private final Host host;
    private double scale=1,ox,oz;
    private boolean framed,panning;
    private int dragSegment=-1,dragPoint=-1,lastX,lastY;
    ScreenPathPlan(Host host) {
        this.host=host;setName("screenPathPlan");setBackground(Palette.BG);setFocusable(true);
        setPreferredSize(new Dimension(720,330));setMinimumSize(new Dimension(200,120));
        MouseAdapter mouse=new MouseAdapter(){
            @Override public void mousePressed(MouseEvent e){
                requestFocusInWindow();lastX=e.getX();lastY=e.getY();dragSegment=-1;dragPoint=-1;
                panning=SwingUtilities.isMiddleMouseButton(e)||SwingUtilities.isRightMouseButton(e)||e.isShiftDown();
                if(panning){setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));return;}
                if(!SwingUtilities.isLeftMouseButton(e))return;
                double best=14;int section=-1,point=-1;
                for(int s=0;s<host.path().segments().size();s++){
                    var pts=host.points(s);
                    for(int p=0;p<pts.size();p++){
                        if(s!=host.selectedSegment()&&p>0&&p<pts.size()-1)continue;
                        double distance=Point2D.distance(e.getX(),e.getY(),sx(pts.get(p).x()),sz(pts.get(p).z()));
                        if(distance<best){best=distance;section=s;point=p;}
                    }
                }
                if(section>=0){
                    host.select(section,point);
                    if(!ScreenPathEdits.anchored(host.path(),section,point)){host.beginDrag();dragSegment=section;dragPoint=point;}
                }
                repaint();
            }
            @Override public void mouseDragged(MouseEvent e){
                if(panning){ox+=e.getX()-lastX;oz+=e.getY()-lastY;lastX=e.getX();lastY=e.getY();repaint();}
                else if(dragSegment>=0)host.move(dragSegment,dragPoint,worldAt(e.getX(),e.getY()));
            }
            @Override public void mouseReleased(MouseEvent e){panning=false;dragSegment=-1;dragPoint=-1;setCursor(Cursor.getDefaultCursor());}
            @Override public void mouseWheelMoved(MouseWheelEvent e){
                Point anchor=worldAt(e.getX(),e.getY());scale=Math.max(.0001,Math.min(100,scale*Math.pow(1.15,-e.getPreciseWheelRotation())));
                ox=e.getX()-anchor.x()*scale;oz=e.getY()+anchor.z()*scale;framed=true;repaint();
            }
        };
        addMouseListener(mouse);addMouseMotionListener(mouse);addMouseWheelListener(mouse);
        bind(KeyEvent.VK_F,()->frameAll());
        bind(KeyEvent.VK_LEFT,()->pan(50,0));bind(KeyEvent.VK_A,()->pan(50,0));
        bind(KeyEvent.VK_RIGHT,()->pan(-50,0));bind(KeyEvent.VK_D,()->pan(-50,0));
        bind(KeyEvent.VK_UP,()->pan(0,50));bind(KeyEvent.VK_W,()->pan(0,50));
        bind(KeyEvent.VK_DOWN,()->pan(0,-50));bind(KeyEvent.VK_S,()->pan(0,-50));
    }
    private void bind(int key,Runnable action){String name="view."+key;getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key,0),name);
        getActionMap().put(name,new AbstractAction(){public void actionPerformed(ActionEvent e){action.run();}});}
    private void pan(int x,int y){ox+=x;oz+=y;framed=true;repaint();}
    Point worldAt(double x,double y){return new Point((x-ox)/scale,(oz-y)/scale);}
    private int sx(double x){return (int)Math.round(ox+x*scale);}
    private int sz(double z){return (int)Math.round(oz-z*scale);}
    void frameAll(){
        if(host.fit()==null||getWidth()<=0||getHeight()<=0)return;
        var bounds=new ArrayList<Point>(ScreenGeometry.sample(host.path()));
        for(int s=0;s<host.path().segments().size();s++)bounds.addAll(host.points(s));
        for(int i=0;i<host.fit().columns().size();i++){
            var p=host.fit().columns().get(i);double w=host.columns().get(i).widthMm();bounds.add(p.at(-w/2));bounds.add(p.at(w/2));
        }
        double minX=bounds.stream().mapToDouble(Point::x).min().orElse(0),maxX=bounds.stream().mapToDouble(Point::x).max().orElse(1);
        double minZ=bounds.stream().mapToDouble(Point::z).min().orElse(0),maxZ=bounds.stream().mapToDouble(Point::z).max().orElse(1);
        scale=Math.min(Math.max(1,getWidth()-180)/Math.max(500,maxX-minX),Math.max(1,getHeight()-140)/Math.max(500,maxZ-minZ));
        ox=getWidth()/2.0-(minX+maxX)*scale/2;oz=getHeight()/2.0+(minZ+maxZ)*scale/2;framed=true;repaint();
    }
    @Override protected void paintComponent(Graphics graphics){
        super.paintComponent(graphics);if(host.fit()==null)return;if(!framed)frameAll();
        Graphics2D g=(Graphics2D)graphics.create();
        try{
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(Palette.BORDER);g.drawLine(0,sz(0),getWidth(),sz(0));g.drawLine(sx(0),0,sx(0),getHeight());
            g.setColor(Palette.MUTED);g.drawString("X →   +Z ↑",12,getHeight()-12);
            var target=ScreenGeometry.sample(host.path());
            g.setStroke(new BasicStroke(1, BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND,1,new float[]{4,5},0));
            for(int i=1;i<target.size();i++)line(g,target.get(i-1),target.get(i));
            var controls=host.points(host.selectedSegment());
            for(int i=1;i<controls.size();i++)line(g,controls.get(i-1),controls.get(i));
            g.setStroke(new BasicStroke(4));g.setColor(Palette.ACCENT);
            var poses=host.fit().columns();
            if(!host.fit().endpointsClosed())g.setColor(new Color(220,135,55));
            for(int i=0;i<poses.size();i++){
                var pose=poses.get(i);double w=host.columns().get(i).widthMm();line(g,pose.at(-w/2),pose.at(w/2));
                if(i%Math.max(1,poses.size()/8)==0){
                    double a=Math.toRadians(pose.yawDeg());int x=sx(pose.x()),y=sz(pose.z());
                    arrow(g,x,y,x+Math.sin(a)*28,y-Math.cos(a)*28);
                }
            }
            if(host.showJointAngles()){
                for(int i=0;i<host.fit().joints().size();i++){
                    var left=poses.get(i);var right=poses.get(i+1);
                    Point seam=left.at(host.columns().get(i).widthMm()/2);
                    double a=Math.toRadians(left.yawDeg()+ScreenGeometry.normalize(right.yawDeg()-left.yawDeg())/2);
                    int offset=24+(i%2)*14;
                    String text=angleLabel(host.fit().joints().get(i));
                    int x=sx(seam.x())-(int)(Math.sin(a)*offset)-g.getFontMetrics().stringWidth(text)/2;
                    int y=sz(seam.z())+(int)(Math.cos(a)*offset)+g.getFontMetrics().getAscent()/2;
                    label(g,x,y,text,Palette.TEXT);
                }
            }
            if(!host.fit().endpointsClosed()&&!poses.isEmpty()){
                Point actual=poses.getLast().at(host.columns().getLast().widthMm()/2),wanted=host.path().segments().getLast().end();
                g.setColor(new Color(220,135,55));g.setStroke(new BasicStroke(2,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND,1,new float[]{4,4},0));
                line(g,actual,wanted);
                label(g,sx(actual.x())+10,sz(actual.z())+20,ScreenPathEditor.t("path.endpointGap")+" "+String.format(com.vjstb.ledscheme.i18n.UiText.locale(),"%.1f",host.fit().endpointDeviationMm())+" "+ScreenPathEditor.t("mm"),g.getColor());
            }
            if(!poses.isEmpty()){
                var p=poses.get(poses.size()/2);double a=Math.toRadians(p.yawDeg());
                label(g,sx(p.x())+(int)(Math.sin(a)*55),sz(p.z())-(int)(Math.cos(a)*55),ScreenPathEditor.t("path.front"),Palette.ACCENT);
                label(g,sx(p.x())-(int)(Math.sin(a)*35),sz(p.z())+(int)(Math.cos(a)*35),ScreenPathEditor.t("path.back"),Palette.MUTED);
            }
            for(int s=0;s<host.path().segments().size();s++){
                var pts=host.points(s);
                for(int p=0;p<pts.size();p++){
                    if(s!=host.selectedSegment()&&p>0&&p<pts.size()-1)continue;
                    // A shared seam has one visible label, referring to the selected segment when possible.
                    if(p==0&&s>0&&s!=host.selectedSegment())continue;
                    boolean anchor=ScreenPathEdits.anchored(host.path(),s,p),selected=s==host.selectedSegment()&&p==host.selectedPoint();
                    int x=sx(pts.get(p).x()),y=sz(pts.get(p).z());g.setColor(selected?Palette.ACCENT:Palette.TEXT);
                    if(anchor)g.fillRect(x-5,y-5,10,10);else g.fillOval(x-5,y-5,10,10);
                    String name=(s+1)+"."+(p+1)+(ScreenPathEdits.outerEdge(host.path(),s,p)?" · "+ScreenPathEditor.t(p==0?"path.leftEdge":"path.rightEdge"):"")
                            +(anchor?" · "+ScreenPathEditor.t("path.pinned"):"");
                    label(g,x+9,y-9,name,selected?Palette.ACCENT:Palette.TEXT);
                }
            }
        }finally{g.dispose();}
    }
    static String angleLabel(double value){
        double rounded=Math.rint(value*1000)/1000;
        var format=java.text.NumberFormat.getNumberInstance(com.vjstb.ledscheme.i18n.UiText.locale());
        format.setGroupingUsed(false);format.setMaximumFractionDigits(3);
        return (rounded>0?"+":"")+format.format(rounded==0?0:rounded)+"°";
    }
    private void line(Graphics2D g,Point a,Point b){g.drawLine(sx(a.x()),sz(a.z()),sx(b.x()),sz(b.z()));}
    private static void arrow(Graphics2D g,double x,double y,double ex,double ey){
        g.setStroke(new BasicStroke(1.5f));g.drawLine((int)x,(int)y,(int)ex,(int)ey);double a=Math.atan2(ey-y,ex-x);
        for(double d:new double[]{-.55,.55})g.drawLine((int)ex,(int)ey,(int)(ex-9*Math.cos(a+d)),(int)(ey-9*Math.sin(a+d)));g.setStroke(new BasicStroke(4));
    }
    private void label(Graphics2D g,int x,int y,String text,Color color){
        var fm=g.getFontMetrics();x=Math.max(6,Math.min(x,getWidth()-fm.stringWidth(text)-6));y=Math.max(fm.getAscent()+4,Math.min(y,getHeight()-4));g.setColor(Palette.BG);g.fillRect(x-2,y-fm.getAscent()-1,fm.stringWidth(text)+4,fm.getHeight());
        g.setColor(color);g.drawString(text,x,y);
    }
}
