package com.vjstb.ledscheme.service.stageviz;

import com.vjstb.ledscheme.model.*;
import java.util.*;

/** Full state for explicit API layout edits. Ordinary UI undo still snapshots placements only. */
public final class StageVizState {
    private final List<StageVizLayout> layouts;
    private final Map<StageVizLayout,StageVizLayout> states=new IdentityHashMap<>();
    private StageVizState(Scene scene) {
        layouts=new ArrayList<>(scene.getStageVizLayouts());
        for(var layout:layouts) {var copy=new StageVizLayout();copy.setId(layout.getId());copyInto(layout,copy);states.put(layout,copy);}
    }
    public static StageVizState capture(Scene scene){return new StageVizState(scene);}
    public void restore(Scene scene) {
        scene.setStageVizLayouts(new ArrayList<>(layouts));
        states.forEach((original,snapshot)->copyInto(snapshot,original)); // UI holds references to the original layouts.
    }
    public static StageVizCamera copyCamera(StageVizCamera camera) {
        if(camera==null)return null;var copy=camera.copy();copy.setId(camera.getId());return copy;
    }
    private static void copyInto(StageVizLayout from,StageVizLayout to) {
        to.setName(from.getName());to.setOrderIndex(from.getOrderIndex());
        to.setPlacements(new ArrayList<>(from.getPlacements().stream().map(StageVizPlacement::copy).toList()));
        to.setCameras(new ArrayList<>(from.getCameras().stream().map(StageVizState::copyCamera).toList()));
        to.setLastCamera(copyCamera(from.getLastCamera()));to.setMaskOverlay(from.isMaskOverlay());
        to.setContentMode(from.isContentMode());to.setShowLabels(from.isShowLabels());
        to.setFloorWidthMm(from.getFloorWidthMm());to.setFloorDepthMm(from.getFloorDepthMm());
    }
}
