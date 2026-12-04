package com.vjstb.ledscheme.devicemonitor;

import com.vjstb.ledscheme.addon.ProjectDiagrams;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Rectangle2D;
import java.util.*;
import java.util.List;
import java.util.function.*;
import javax.swing.*;

/** Existing project image with non-persistent, clickable status labels. */
final class MonitorDiagram extends JPanel {
    private final Function<String,String> text;
    private final Consumer<String> select;
    private final BooleanSupplier current;
    private MonitorProject.Data project;
    private MonitorSnapshot snapshot;
    private long snapshotNanos;
    private MonitorProjection.Filter filter=MonitorProjection.Filter.all();
    private Map<Rectangle,String> hits=Map.of();
    private String empty="no.diagram";
    MonitorDiagram(Function<String,String> text,Consumer<String> select,BooleanSupplier current){
        this.text=text;this.select=select;this.current=current;
        setPreferredSize(new Dimension(900,400));setFocusable(true);
        getAccessibleContext().setAccessibleName(text.apply("diagram"));
        setToolTipText(text.apply("diagram.tip"));
        addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent event){
            if(current.getAsBoolean())hits.forEach((rect,id)->{if(rect.contains(event.getPoint()))select.accept(id);});
        }});
    }
    void update(MonitorProject.Data project,MonitorSnapshot snapshot,MonitorProjection.Filter filter,String empty){
        this.project=project;this.snapshot=snapshot;this.filter=filter;this.empty=empty;snapshotNanos=System.nanoTime();hits=Map.of();repaint();
    }
    @Override protected void paintComponent(Graphics original){
        super.paintComponent(original);var g=(Graphics2D)original.create();
        try{
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            if(project==null||project.image()==null||!current.getAsBoolean()){
                hits=Map.of();g.setColor(getForeground());g.drawString(text.apply(empty),16,28);return;
            }
            var preview=project.preview();double scale=Math.min(1,Math.min((getWidth()-24d)/preview.width(),(getHeight()-80d)/preview.height()));
            if(scale<=0)return;int x=(int)((getWidth()-preview.width()*scale)/2),y=60;
            g.drawImage(project.image(),x,y,(int)(preview.width()*scale),(int)(preview.height()*scale),null);
            var now=System.nanoTime();var aged=snapshot==null?null:snapshot.aged(java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(Math.max(0,now-snapshotNanos)));
            var visible=MonitorProjection.devices(aged,project,filter,now).stream().map(MonitorSnapshot.Device::id).collect(java.util.stream.Collectors.toSet());
            var scope=MonitorProjection.references(project,filter.screen(),filter.sheet());
            var byDevice=new HashMap<MonitorProject.Binding,MonitorSnapshot.Device>();
            if(aged!=null)for(var d:aged.devices())byDevice.put(new MonitorProject.Binding(d.id(),d.adapterId()),d);
            var bindings=project.bindingsAt(now);var occupied=new HashSet<String>();
            var next=new LinkedHashMap<Rectangle,String>();var fm=g.getFontMetrics();
            g.setColor(getForeground());g.drawString(text.apply("diagram.legend"),12,18);
            for(var anchor:preview.anchors()){
                var ref=new MonitorProject.Reference(anchor.sourceKind(),anchor.sourceId());
                var device=byDevice.get(bindings.get(ref));
                boolean included=scope.contains(ref)&&(device==null?filter.adapter()==null&&filter.status()==MonitorProjection.Status.ALL:visible.contains(device.id()));
                if(!included)continue;
                var facts=new ArrayList<String>();
                if(device==null)facts.add(text.apply(project.problem()!=null||now-project.bindingsExpireNanos()>=0?"bindings.missing":bindings.containsKey(ref)?"no.data":"unbound"));
                else{
                    facts.add(text.apply("coverage."+device.coverage()));
                    if(MonitorProjection.matches(device,MonitorProjection.Status.LINK_DOWN))facts.add(text.apply("filter.LINK_DOWN"));
                    if(MonitorProjection.matches(device,MonitorProjection.Status.BACKUP_ACTIVE))facts.add(text.apply("filter.BACKUP_ACTIVE"));
                }
                String label=String.join(" · ",facts);int maxWidth=Math.max(32,getWidth()-24);
                while(fm.stringWidth(label)>maxWidth-12&&label.length()>4)label=label.substring(0,label.length()-2)+"…";
                int w=fm.stringWidth(label)+12,h=fm.getHeight()+6;
                int ax=(int)(x+anchor.x()*scale),ay=(int)(y+anchor.y()*scale);
                g.setColor(color(device));g.setStroke(new BasicStroke(2));
                g.draw(new Rectangle2D.Double(ax,ay,Math.max(4,anchor.width()*scale),Math.max(4,anchor.height()*scale)));
                var rect=new Rectangle(Math.max(8,Math.min(ax,getWidth()-w-8)),Math.max(28,ay-h),w,h);
                // Offset crowded labels instead of silently covering another clickable state.
                int attempts=0;while(occupied.contains(rect.x/160+":"+rect.y/(h+2))&&attempts++<12)rect.y+=h+2;
                occupied.add(rect.x/160+":"+rect.y/(h+2));
                g.fillRoundRect(rect.x,rect.y,rect.width,rect.height,8,8);
                g.setColor(Color.WHITE);g.drawString(label,rect.x+6,rect.y+fm.getAscent()+3);
                if(device!=null)next.put(rect,device.id());
            }
            hits=Map.copyOf(next);
        }finally{g.dispose();}
    }
    private static Color color(MonitorSnapshot.Device device){
        if(device==null)return new Color(84,91,101);
        if(MonitorProjection.matches(device,MonitorProjection.Status.LINK_DOWN))return new Color(157,40,40);
        if(MonitorProjection.matches(device,MonitorProjection.Status.BACKUP_ACTIVE))return new Color(113,64,151);
        return switch(device.coverage()){
            case CURRENT->new Color(31,89,145);case PARTIAL->new Color(126,84,21);case STALE,EMPTY->new Color(84,91,101);
        };
    }
}
