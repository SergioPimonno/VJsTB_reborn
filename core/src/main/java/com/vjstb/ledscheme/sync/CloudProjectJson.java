package com.vjstb.ledscheme.sync;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.Workspace;
import java.util.LinkedHashSet;
import java.util.Set;

/** Cloud archives include the geometry dependencies they actually use. Personal cabinet types
 * otherwise exist only on the author's computer, making a web preview impossible or inaccurate.
 * The project itself is not mutated, and unrelated personal library entries are not exported. */
public final class CloudProjectJson {
    private CloudProjectJson() {}
    public static String write(Project project, Workspace workspace, ObjectMapper mapper) throws JsonProcessingException {
        Set<String> cabinets = new LinkedHashSet<>(), frames = new LinkedHashSet<>();
        for (var scene : project.getScenes()) for (var screen : scene.getScreens()) {
            cabinets.add(screen.getCabinetTypeId());
            for (var cabinet : screen.getCabinets()) cabinets.add(cabinet.getCabinetTypeId());
            frames.add(screen.getStructureFrameTypeId());
            frames.add(screen.getStructureCupTypeId());
            frames.add(screen.getStructureBallastTypeId());
            // Manual layouts can select personal frames independently of the nominal screen type.
            for (var cell : screen.getStructureFrameCells()) frames.add(cell.getFrameTypeId());
            for (var width : screen.getStructureTowerWidths()) frames.add(width.getFrameTypeId());
        }
        cabinets.remove(null);frames.remove(null);
        ObjectNode result = mapper.valueToTree(project);
        ObjectNode library = result.putObject("visualizationLibrary");
        library.put("version", 1);
        var types = library.putArray("cabinetTypes");
        for (String id : cabinets) {
            var type = workspace.cabinetTypeById(id);
            if (type != null) types.add(mapper.valueToTree(type));
        }
        var parts = library.putArray("structureFrameTypes");
        for (String id : frames) {
            var type = workspace.structureFrameTypeById(id);
            if (type != null) parts.add(mapper.valueToTree(type));
        }
        return mapper.writeValueAsString(result);
    }
}
