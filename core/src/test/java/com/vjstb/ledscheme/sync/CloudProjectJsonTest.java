package com.vjstb.ledscheme.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.vjstb.ledscheme.model.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CloudProjectJsonTest {
    @Test void archivesOnlyReferencedTypesWithoutMutatingTheWorkspaceAndOldReadersStillOpenIt() throws Exception {
        var mapper=new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        var workspace=new Workspace();
        var used=new CabinetType();used.setId("used");used.setWidthMm(500);used.setHeightMm(1000);
        var other=new CabinetType();other.setId("unrelated-private");
        workspace.getCabinetTypes().add(used);workspace.getCabinetTypes().add(other);
        var project=new Project("project");var scene=new Scene();project.getScenes().add(scene);
        var screen=new Screen();screen.setCabinetTypeId("used");scene.getScreens().add(screen);
        String before=mapper.writeValueAsString(project);
        String archive=CloudProjectJson.write(project,workspace,mapper);
        var types=mapper.readTree(archive).path("visualizationLibrary").path("cabinetTypes");
        assertEquals(1,types.size());assertEquals(500,types.get(0).path("widthMm").asDouble());
        assertFalse(archive.contains("unrelated-private"));assertEquals(before,mapper.writeValueAsString(project));
        assertEquals(project.getId(),mapper.readValue(archive,Project.class).getId());
        assertEquals(2,workspace.getCabinetTypes().size());
    }
}
