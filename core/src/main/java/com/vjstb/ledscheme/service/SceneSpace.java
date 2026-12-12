package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.stageviz.StageVizLayouts;
import java.util.*;
import java.util.function.Function;

/** Shared spatial state. Screen's historical structure pose is an adapter for engineering calculations;
 * both viewports read the active layout. Migration preserves the old Setup arrangement as a variant
 * when it differs from every saved preview layout, instead of overwriting either side. */
public final class SceneSpace {
    private SceneSpace() { }

    public static StageVizLayout active(Scene scene) {
        if (scene == null) return null;
        return scene.getStageVizLayouts().stream()
                .filter(l -> Objects.equals(l.getId(), scene.getActiveStageVizLayoutId())).findFirst().orElse(null);
    }

    public static StageVizLayout ensure(Scene scene, Function<Screen, CabinetType> types, Workspace workspace) {
        if (scene == null) return null;
        StageVizLayout active = active(scene);
        if (active == null) {
            List<StageVizPlacement> setup = new ArrayList<>();
            for (Screen s : scene.getScreens()) if (types.apply(s) != null)
                setup.add(PrerigLayouts.placement(s, types.apply(s), workspace));
            if (setup.isEmpty() && scene.getStageVizLayouts().isEmpty()) return null;
            for (StageVizLayout candidate : scene.getStageVizLayouts()) {
                if (setup.stream().allMatch(p -> samePose(p, candidate.placementFor(p.getScreenId())))) {
                    active = candidate;
                    break;
                }
            }
            if (active == null) {
                boolean legacy = !scene.getStageVizLayouts().isEmpty();
                active = StageVizLayouts.create(scene, UiText.get("sceneMedia", legacy ? "space.legacySetup" : "space.default"));
                active.setPlacements(setup);
            }
            // Explicit conversion preserves saved variants and their own connections.
            if (active.getAttachments().isEmpty()) captureAttachments(active, scene.getScreens());
            scene.setActiveStageVizLayoutId(active.getId());
            projectToScreens(scene, active, types, workspace);
        }
        for (Screen s : scene.getScreens()) if (active.placementFor(s.getId()) == null && types.apply(s) != null) {
            active.getPlacements().add(PrerigLayouts.placement(s, types.apply(s), workspace));
            s.setPrerigPlaced(true);
            captureAttachments(active, List.of(s));
        }
        return active;
    }

    public static boolean samePose(StageVizPlacement a, StageVizPlacement b) {
        return a != null && b != null && Math.abs(a.getXMm() - b.getXMm()) < 1e-6
                && Math.abs(a.getYMm() - b.getYMm()) < 1e-6 && Math.abs(a.getZMm() - b.getZMm()) < 1e-6
                && Math.abs(com.vjstb.ledscheme.service.stageviz.StageVizMath.normalizeDeg(a.getYawDeg() - b.getYawDeg())) < 1e-6;
    }

    public static void copyPose(StageVizPlacement from, StageVizPlacement to) {
        to.setXMm(from.getXMm()); to.setYMm(from.getYMm()); to.setZMm(from.getZMm()); to.setYawDeg(from.getYawDeg());
    }

    public static void captureAttachments(StageVizLayout layout, List<Screen> screens) {
        for (Screen s : screens) {
            // Absence means detached; retain sparse historical JSON and undo snapshots.
            if (s.getStructureAttachRefId() != null || layout.getAttachments().containsKey(s.getId()))
                layout.getAttachments().put(s.getId(), new StageVizLayout.Attachment(
                        s.getStructureAttachRefId(), s.isStructureAttachRight(), s.getStructureAttachAngleDeg(), s.isStructureAttachToward()));
        }
    }

    public static void projectToScreens(Scene scene, StageVizLayout layout, Function<Screen, CabinetType> types, Workspace workspace) {
        for (Screen s : scene.getScreens()) {
            StageVizPlacement p = layout.placementFor(s.getId());
            if (p != null && types.apply(s) != null) {
                PrerigLayouts.projectPlacement(s, p, types.apply(s), workspace);
                s.setPrerigPlaced(true);
            }
            StageVizLayout.Attachment link = layout.getAttachments().get(s.getId());
            if (link != null) {
                s.setStructureAttachRefId(link.referenceId()); s.setStructureAttachRight(link.right());
                s.setStructureAttachAngleDeg(link.angleDeg()); s.setStructureAttachToward(link.toward());
            } else {
                s.setStructureAttachRefId(null);
            }
        }
    }
}
