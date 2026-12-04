package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.addon.*;
import com.vjstb.ledscheme.api.render.NetworkVisualApiExtension;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.util.*;
import static com.vjstb.ledscheme.addon.ProjectDiagrams.*;

/** Existing schema/network painters on a detached scene; anchors never identify physical equipment. */
public final class ProjectDiagramRenderer {
    private ProjectDiagramRenderer(){}
    public static List<Source> catalog(AppModel snapshot){
        var scene=snapshot.getCurrentScene();var result=new ArrayList<Source>();
        for(var sheet:SchemaSheetMigration.sheetsOf(scene,SchemaMode.SIGNAL))
            result.add(new Source(new Key(Kind.SIGNAL,sheet.getId()),Objects.toString(sheet.getName(),"")));
        if(scene.getNetworkManagerPlan()!=null&&!scene.getNetworkManagerPlan().getDevices().isEmpty())
            result.add(new Source(new Key(Kind.NETWORK,"network"),"network"));
        return List.copyOf(result);
    }
    public static Rendered render(AppModel snapshot,Key key,int width,int height,SettingsManager settings){
        var scene=snapshot.getCurrentScene();
        if(catalog(snapshot).stream().noneMatch(source->source.key().equals(key)))
            throw new AddonException("diagram_missing","Diagram no longer exists");
        if(key.kind()==Kind.NETWORK){
            var rendered=NetworkVisualApiExtension.preview(snapshot,width,height);var image=rendered.image();
            var canvas=new NetworkCanvasPanel(snapshot,null);canvas.setPlan(scene.getNetworkManagerPlan(),null);
            var anchors=new ArrayList<Anchor>();
            canvas.contentPreviewAnchors(image.getWidth(),image.getHeight()).forEach((id,r)->
                    anchors.add(new Anchor("networkPlacement",id,r.x,r.y,r.width,r.height)));
            return new Rendered(image,anchors);
        }
        var sheets=SchemaSheetMigration.sheetsOf(scene,SchemaMode.SIGNAL).stream().filter(s->s.getId().equals(key.id())).toList();
        if(sheets.size()!=1)throw new AddonException("diagram_missing","Ambiguous diagram");
        // Selection/migration occurs only inside the isolated snapshot supplied by the host.
        snapshot.selectSchemaSheet(sheets.getFirst());
        var panel=new SchemaCanvasPanel(snapshot,SchemaMode.SIGNAL,settings);
        if(panel.nodes().size()>10000||panel.edges().size()>20000)throw new AddonException("diagram_limit","Diagram exceeds limits");
        var seen=new HashSet<String>();
        for(var n:panel.nodes()){
            if(!seen.add(n.getId())||!Double.isFinite(n.getX())||!Double.isFinite(n.getY())||
                    Math.abs(n.getX())>10_000_000||Math.abs(n.getY())>10_000_000||
                    !Double.isFinite(n.getWidth())||!Double.isFinite(n.getHeight())||n.getWidth()<=0||n.getHeight()<=0)
                throw new AddonException("invalid_image","Invalid node geometry or identity");
        }
        var b=panel.exportContentBounds(1,1);double w=b[2]-b[0],h=b[3]-b[1];
        if(!Double.isFinite(w)||!Double.isFinite(h)||w>10_000_000||h>10_000_000)
            throw new AddonException("invalid_image","Diagram exceeds geometry limits");
        double factor=Math.min(1,Math.min(width/(w*1.1+2),height/(h*1.1+2)));
        int minX=(int)Math.floor(b[0]),minY=(int)Math.floor(b[1]);
        int contentW=(int)Math.ceil(b[2])-minX,contentH=(int)Math.ceil(b[3])-minY;
        int ox=(int)Math.round(contentW*SchemaExporter.EXPORT_MARGIN_FRACTION)-minX;
        int oy=(int)Math.round(contentH*SchemaExporter.EXPORT_MARGIN_FRACTION)-minY;
        var image=panel.renderThumbnail(width,height,false);
        var anchors=panel.nodes().stream().map(n->new Anchor("schemaNode",n.getId(),
                (n.getX()+ox)*factor,(n.getY()+oy)*factor,n.getWidth()*factor,n.getHeight()*factor)).toList();
        return new Rendered(image,anchors);
    }
}
