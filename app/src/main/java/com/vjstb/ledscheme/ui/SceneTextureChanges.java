package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import java.util.*;

/** Per-view invalidation only: moving a screen keeps its GL texture alive. GPU objects stay context-owned. */
public final class SceneTextureChanges {
    private final ObjectMapper mapper = new ObjectMapper();
    private record Stamp(JsonNode screen, Object geometry) { }
    private Map<String, Stamp> previous = Map.of();
    public Set<String> changed(AppModel model, List<Screen> screens) {
        Map<String, Stamp> next = new HashMap<>();
        Set<String> changed = new HashSet<>();
        for (Screen screen : screens) {
            ObjectNode state = mapper.valueToTree(screen);
            state.remove(List.of("structurePoseXMm", "structurePoseZMm", "structurePoseYawDeg", "structureScreenElevationMm",
                    "structureAttachRefId", "structureAttachRight", "structureAttachAngleDeg", "structureAttachToward", "prerigPlaced"));
            Stamp stamp = new Stamp(state, model.sceneGeometry(screen));
            next.put(screen.getId(), stamp);
            if (!stamp.equals(previous.get(screen.getId()))) changed.add(screen.getId());
        }
        for (String id : previous.keySet()) if (!next.containsKey(id)) changed.add(id);
        previous = next;
        return changed;
    }
}
