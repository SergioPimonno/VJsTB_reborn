package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.theme.schema.ThemeContract;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import java.util.List;

final class ThemeWorkflowReview {
    static final List<String> WORKFLOWS = List.of("selected","full","setup","wiring","masks","preview","content","output");
    private static final Map<String,List<String>> PANELS = Map.of(
            "setup", List.of("tree","canvas","inspector"), "power", List.of("canvas","chains","schema"),
            "signal", List.of("canvas","ports","schema"), "masks", List.of("canvas","grids","export"),
            "scene3d", List.of("view"), "output", List.of("generate"));
    private ThemeWorkflowReview() {}

    static List<String> notes(ObjectNode draft, String workflow, Map<String,Boolean> panels, boolean scene3d, boolean content) {
        var chosen = new LinkedHashSet<>(ThemeContract.stages());
        if (draft.has("stages")) {
            chosen.clear();
            draft.path("stages").forEach(n -> chosen.add(n.asText()));
        }
        if (!scene3d) chosen.remove("scene3d");
        // Stage selection is independent of the purpose. Review panels only for work the theme includes.
        var issues = new ArrayList<String>();
        for (String stage : chosen) {
            List<String> panelsToCheck = PANELS.getOrDefault(stage, List.of());
            if (ThemeContract.SETUP.equals(stage) && !List.of("setup", "selected", "full").contains(workflow))
                panelsToCheck = List.of("tree");
            for (String panel : panelsToCheck) {
                String key=stage+"."+panel;
                if (Boolean.FALSE.equals(panels.get(key))) issues.add(ThemeStudioTools.t("hidden."+key));
            }
        }
        if (workflow.equals("content") && chosen.contains("scene3d") && !content) issues.add(ThemeStudioTools.t("moduleContent"));
        if ((workflow.equals("content") || workflow.equals("full")) && content && scene3d && chosen.contains("scene3d"))
            for (var role : List.of("scene3d.timeline","scene3d.mapping"))
                if (Boolean.FALSE.equals(panels.get(role))) issues.add(ThemeStudioTools.t("hidden."+role));
        for (var layer : draft.path("inspectors")) {
            String mode = layer.path("mode").asText();
            if (com.vjstb.ledscheme.theme.VisualTheme.InspectorLayer.needsStructure(mode)
                    && !com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.STRUCTURE)) {
                issues.add(ThemeStudioTools.t("missingInspectorModule", ThemeStudioTools.t("mode." + mode)));
            }
        }
        var destinations = new LinkedHashSet<String>();
        draft.path("cabinetMenu").forEach(sector -> destinations.add(sector.asText()));
        draft.path("windows").forEach(window -> window.path("buttons").forEach(button -> destinations.add(button.path("action").asText())));
        for (String command : destinations) {
            if (!command.startsWith("stage:")) continue;
            String stage = command.substring(6);
            if (ThemeContract.stages().contains(stage) && !chosen.contains(stage))
                issues.add(ThemeStudioTools.t("missingCommandStage", StageSwitcher.displayName(StageNavigation.nativeId(stage))));
        }
        return issues;
    }

    static Map<String,Boolean> access(MainFrame frame, ObjectNode draft) {
        var hidden = new HashSet<String>();
        draft.path("elements").fields().forEachRemaining(e -> {
            if (e.getValue().path("hidden").asBoolean()) hidden.add(e.getKey());
        });
        if (hidden.isEmpty()) return Map.of();
        var alternate = new HashSet<String>();
        draft.path("windows").forEach(w -> w.path("buttons").forEach(b -> addButton(alternate,b.path("action").asText())));
        draft.path("cabinetMenu").forEach(b -> addButton(alternate,b.asText()));
        return ThemeElementCatalog.capabilityAccess(frame,frame.studioPanels(),hidden,alternate);
    }
    private static void addButton(Set<String> out,String id) {
        if (id.startsWith("element:")) out.add(id.substring(8));
    }
}
