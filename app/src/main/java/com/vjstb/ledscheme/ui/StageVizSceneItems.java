package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.stageviz.StageVizCabinetLayout;
import java.util.*;

/** Identical cabinet geometry/textures for the interactive viewport and detached export. */
public final class StageVizSceneItems {
 private StageVizSceneItems() { }
 public static List<StageViz3DPanel.Item> build(AppModel model,Scene scene,StageVizLayout layout,double timeSec,int textureMax,int contentMax){
  return build(model,scene,layout,()->timeSec,textureMax,contentMax);
 }
 /** Live preview reads the clock when a texture is requested; export keeps a fixed timestamp. */
 public static List<StageViz3DPanel.Item> build(AppModel model,Scene scene,StageVizLayout layout,java.util.function.DoubleSupplier timeSec,int textureMax,int contentMax){
  List<StageViz3DPanel.Item> items=new ArrayList<>();if(layout==null||scene==null)return items;
  for(Screen s:model.screensWithSurfaces(scene)){CabinetType t=model.typeOf(s);StageVizPlacement p=layout.placementFor(s.getId());if(t==null||p==null)continue;
   var lay=StageVizCabinetLayout.of(s,t,model.getWorkspace());List<StageViz3DPanel.CabinetBox> boxes=new ArrayList<>();
   for(var b:lay.boxes())boxes.add(new StageViz3DPanel.CabinetBox(b.xMm(),b.yMm(),b.wMm(),b.hMm(),b.depthMm(),b.cabU0(),b.cabV0(),b.cabU1(),b.cabV1(),b.maskU0(),b.maskV0(),b.maskU1(),b.maskV1(),b.mesh()));
   var st=ScreenLogic.stats(s,t,model.getWorkspace());items.add(new StageViz3DPanel.Item(s.getId(),s.getName(),st.resolutionWidthPx()+"×"+st.resolutionHeightPx()+" px",lay.widthMm(),lay.heightMm(),p,boxes,lay.maskRectMm(),lay.maskOnMissingRectsMm(),
    ()->StageVizTextures.cabinets(s,t,model.getWorkspace(),textureMax),()->{if(!layout.isContentMode())return StageVizTextures.mask(s,t,model.getWorkspace(),textureMax);
     var geo=MaskGeometry.of(s,t,model.getWorkspace());double scale=Math.min(1.0,contentMax/(double)Math.max(1,Math.max(geo.width(),geo.height())));
     return StageVizTextures.contentOnBlack(model.contentFrame(s,timeSec.getAsDouble(),scale),Math.max(1,(int)Math.round(geo.width()*scale)),Math.max(1,(int)Math.round(geo.height()*scale)));},false,lay.solids()));
  }return items;
 }
}
