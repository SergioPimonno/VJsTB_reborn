package com.vjstb.ledscheme.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.service.FreeStructureOps;
import com.vjstb.ledscheme.service.FreeStructureGeometry;
import com.vjstb.ledscheme.service.stageviz.StageVizCabinetLayout;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Restoring cloud archives must not leak unrelated personal types or flatten 3.1 geometry. */
class CloudProjectJsonTest {
    private static final ObjectMapper JSON = new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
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

    @Test void includesCellAndTowerFrameOverridesButNeverInventsMissingTypes() throws Exception {
        Workspace workspace = new Workspace();
        Project project = new Project("Frames"); Scene scene = new Scene(); project.getScenes().add(scene);
        Screen screen = new Screen(); scene.getScreens().add(screen);
        screen.setStructureFrameTypeId("nominal"); screen.setStructureCupTypeId("cup"); screen.setStructureBallastTypeId("ballast");
        var cell = new StructureFrameCell(0, 0, 0); cell.setFrameTypeId("cell-override"); screen.getStructureFrameCells().add(cell);
        screen.getStructureTowerWidths().add(new StructureTowerWidth(0, "width-override"));
        screen.setCabinetTypeId("missing-cabinet");
        var missing = new StructureFrameCell(1, 0, 0); missing.setFrameTypeId("missing-frame"); screen.getStructureFrameCells().add(missing);
        for (String id : List.of("nominal", "cup", "ballast", "cell-override", "width-override", "unrelated-private-frame")) {
            var frame = new StructureFrameType(); frame.setId(id); frame.setHeightMm(950d); workspace.getStructureFrameTypes().add(frame);
        }
        String before = JSON.writeValueAsString(workspace);
        var archive = JSON.readTree(CloudProjectJson.write(project, workspace, JSON));
        Set<String> ids = new HashSet<>(); archive.path("visualizationLibrary").path("structureFrameTypes").forEach(n -> ids.add(n.path("id").asText()));
        assertEquals(Set.of("nominal", "cup", "ballast", "cell-override", "width-override"), ids);
        assertTrue(archive.path("visualizationLibrary").path("cabinetTypes").isEmpty());
        assertEquals("missing-cabinet", archive.at("/scenes/0/screens/0/cabinetTypeId").asText());
        assertEquals("missing-frame", archive.at("/scenes/0/screens/0/structureFrameCells/1/frameTypeId").asText());
        assertEquals(before, JSON.writeValueAsString(workspace));
    }

    @Test void archiveKeepsMixedCabinetMeshAndBoundSymbolAndMontageJson() throws Exception {
        Workspace workspace = new Workspace(); Project project = new Project("3.1");
        Scene scene = new Scene("Scene"); project.getScenes().add(scene);
        CabinetType nominal = cabinet("personal-main", 500, 500, 100);
        CabinetType triangle = cabinet("personal-triangle", 250, 500, 180); triangle.setShape(CabinetShape.TRIANGLE);
        workspace.getCabinetTypes().addAll(List.of(nominal, triangle, cabinet("unrelated-private", 900, 900, 200)));
        Screen screen = new Screen(); screen.setCabinetTypeId(nominal.getId()); screen.setRows(1); screen.setCols(2);
        scene.getScreens().add(screen);
        for (int col = 0; col < 2; col++) {
            var c = new CabinetInstance(); c.setRowIndex(0); c.setColIndex(col);
            if (col == 1) c.setCabinetTypeId(triangle.getId()); screen.getCabinets().add(c);
        }
        screen.setScreenPath(new ScreenPath(new ScreenPath.Point(0, 0),
                List.of(ScreenPath.Segment.line(new ScreenPath.Point(1000, 0))), true, .5, false, 100, 0, List.of(15d)));
        screen.setStructurePoseXMm(1400); screen.setStructurePoseYawDeg(27); screen.setStructureScreenElevationMm(150);
        var symbol = new Template("own-symbol", 1, "Support", List.of(new PhysicalPart("plate",600,400,60,0,0,0,null)), List.of());
        var assembly = FreeStructureOps.add(Assembly.forScreen("Bound", screen.getId()), symbol, Pose.of(40,70,90,10,20,30));
        scene.setFreeStructureAssemblies(List.of(assembly));
        MontageDocument montage = new MontageDocument(); var page = new MontageDocument.Page();
        var block = new MontageDocument.Block(); block.kind = MontageDocument.Kind.SIGNAL; block.screenId = screen.getId();
        page.blocks.add(block); montage.pages.add(page); scene.setMontageDocument(montage);
        String before = JSON.writeValueAsString(project);
        var archive = JSON.readTree(CloudProjectJson.write(project, workspace, JSON));
        Project restored = JSON.treeToValue(archive, Project.class);
        assertEquals(JSON.readTree(before), JSON.valueToTree(restored));
        assertEquals(before, JSON.writeValueAsString(project));
        assertFalse(archive.toString().contains("unrelated-private"));
        Workspace preview = new Workspace();
        for (var node : archive.path("visualizationLibrary").path("cabinetTypes")) preview.getCabinetTypes().add(JSON.treeToValue(node, CabinetType.class));
        Screen restoredScreen = restored.getScenes().getFirst().getScreens().getFirst();
        var originalMesh = StageVizCabinetLayout.of(screen, nominal, workspace);
        var previewMesh = StageVizCabinetLayout.of(restoredScreen, preview.cabinetTypeById(nominal.getId()), preview);
        assertFalse(originalMesh.isEmpty());
        assertEquals(JSON.valueToTree(originalMesh), JSON.valueToTree(previewMesh));
        assertEquals(FreeStructureGeometry.evaluate(assembly, scene),
                FreeStructureGeometry.evaluate(restored.getScenes().getFirst().getFreeStructureAssemblies().getFirst(), restored.getScenes().getFirst()));
    }

    @Test void legacyProjectWithoutNewFieldsOpensAndDoesNotMaterializeStructure() throws Exception {
        // Historical JSON shape, deliberately independent of current serializer defaults.
        Project project = JSON.readValue("""
                {"id":"old-project","name":"Old","scenes":[{"id":"old-scene","name":"S",
                "screens":[{"id":"old-screen","name":"A","cabinetTypeId":"old-type","rows":1,"cols":1,
                "structurePoseXMm":1200,"structurePoseZMm":-300,"structurePoseYawDeg":25,
                "cabinets":[{"id":"old-cell","rowIndex":0,"colIndex":0}]}]}]}
                """, Project.class);
        Workspace workspace = new Workspace(); workspace.getCabinetTypes().add(cabinet("old-type",500,1000,100));
        String before = JSON.writeValueAsString(project);
        var restored = JSON.readValue(CloudProjectJson.write(project,workspace,JSON), Project.class);
        var scene = restored.getScenes().getFirst(); var screen = scene.getScreens().getFirst();
        assertEquals(JSON.readTree(before), JSON.valueToTree(restored));
        assertTrue(scene.getFreeStructureAssemblies().isEmpty()); assertNull(scene.getMontageDocument());
        assertTrue(screen.getStructureTowerPlacements().isEmpty()); assertFalse(screen.isStructureManualLayout());
        assertEquals(1200, screen.getStructurePoseXMm()); assertEquals(25,screen.getStructurePoseYawDeg());
    }

    private static CabinetType cabinet(String id, double width, double height, double depth) {
        CabinetType type = new CabinetType(); type.setId(id); type.setWidthMm(width); type.setHeightMm(height); type.setDepthMm(depth);
        return type;
    }
}
