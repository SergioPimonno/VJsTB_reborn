package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Складская потребность не должна удваивать оборудование листов или смешивать длины кабеля. */
class OneCSceneDemandTest {
    @TempDir Path directory;

    private AppModel model() {
        AppModel model = new AppModel(new WorkspaceStore(directory.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("Проект"));
        model.selectScene(model.addScene("Сцена"));
        return model;
    }

    @Test void onlySelectedSheetIsIncludedAndSameNamesKeepIndependentIdentities() {
        AppModel model = model();
        SchemaSheet first = model.addSchemaSheet(SchemaMode.SIGNAL, "Первая");
        model.selectSchemaSheet(first);
        SchemaNode a = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Одинаково", 0, 0, null);
        SchemaNode b = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Одинаково", 200, 0, null);
        SchemaSheet second = model.addSchemaSheet(SchemaMode.SIGNAL, "Вторая");
        model.selectSchemaSheet(second);
        model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Другой лист", 0, 0, null);
        var result = OneCSceneDemand.extract(model, model.getCurrentScene(), first.getId());
        assertEquals(2, result.lines().size());
        assertNotEquals(result.lines().get(0).sourceKey(), result.lines().get(1).sourceKey());
        String originalKey = result.lines().getFirst().sourceKey();
        a.setLabel("Новое имя");
        assertEquals(originalKey, OneCSceneDemand.extract(model, model.getCurrentScene(), first.getId()).lines().getFirst().sourceKey());
        assertTrue(result.lines().stream().anyMatch(l -> l.sourceKey().contains(b.getId())));
    }

    @Test void repeatedScreenReferencesCountVisibleCabinetsOnceAndIgnoreLegends() {
        AppModel model = model();
        CabinetType type = new CabinetType(); type.setName("Панель"); type.setWidthMm(500); type.setHeightMm(500);
        type = model.addCabinetType(type);
        Screen screen = model.addScreen("Экран", type.getId(), 2, 2, 0, 0);
        screen.getCabinets().getFirst().setHidden(true);
        SchemaSheet sheet = model.addSchemaSheet(SchemaMode.SIGNAL, "Экран"); model.selectSchemaSheet(sheet);
        model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SCREEN, "Первый вид", 0, 0, screen.getId());
        model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.SCREEN, "Второй вид", 200, 0, screen.getId());
        SchemaNode legend = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "Легенда", 400, 0, null);
        legend.setAutoLineLegend(true);
        var result = OneCSceneDemand.extract(model, model.getCurrentScene(), sheet.getId());
        assertEquals(1, result.lines().size());
        assertEquals(3, result.lines().getFirst().quantity());
        assertEquals(3, result.lines().getFirst().sourceIds().size());
    }

    @Test void cablesAreCountedAsReadyPiecesAndUnknownLinesRemainWarnings() {
        AppModel model = model();
        SchemaSheet sheet = model.addSchemaSheet(SchemaMode.SIGNAL, "Кабели"); model.selectSchemaSheet(sheet);
        SchemaNode a = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "A", 0, 0, null);
        SchemaNode b = model.addSchemaNode(SchemaMode.SIGNAL, SchemaNodeType.CUSTOM, "B", 200, 0, null);
        CableLengthProfile profile = new CableLengthProfile();
        profile.setName("Кабель тест 1С"); profile.setMode(SchemaMode.SIGNAL);
        profile.setAvailableLengthsM(List.of(10.0, 20.0)); profile.setMarginPercent(0);
        model.addCableLengthProfile(profile);
        SchemaEdge edge = model.addSchemaEdge(SchemaMode.SIGNAL, a.getId(), b.getId(), "");
        model.updateSchemaEdgeWire(edge, 2, profile.getName(), 25.0);
        SchemaEdge unknown = new SchemaEdge(SchemaMode.SIGNAL, a.getId(), b.getId(), "Без типа");
        unknown.setSheetId(sheet.getId()); model.getCurrentScene().getSchemaEdges().add(unknown);
        var result = OneCSceneDemand.extract(model, model.getCurrentScene(), sheet.getId());
        var cables = result.lines().stream().filter(l -> l.sourceKey().startsWith("cable:")).toList();
        assertEquals(2, cables.size());
        assertEquals(4, cables.stream().mapToInt(l -> l.quantity()).sum());
        assertTrue(cables.stream().anyMatch(l -> l.sourceKey().endsWith(":mm:10000") && l.quantity() == 2));
        assertTrue(cables.stream().anyMatch(l -> l.sourceKey().endsWith(":mm:20000") && l.quantity() == 2));
        assertFalse(result.warnings().isEmpty());
    }

    @Test void missingLengthIsNotQuietlyConvertedToOneAvailableCable() {
        AppModel model = model();
        SchemaSheet sheet = model.addSchemaSheet(SchemaMode.SIGNAL, "Без длины"); model.selectSchemaSheet(sheet);
        CableLengthProfile profile = new CableLengthProfile(); profile.setName("Нужна длина");
        profile.setMode(null); profile.setAvailableLengthsM(List.of(20.0)); model.addCableLengthProfile(profile);
        SchemaEdge edge = new SchemaEdge(SchemaMode.SIGNAL, "a", "b", ""); edge.setSheetId(sheet.getId());
        edge.setWireType(profile.getName()); edge.setWireCount(2); model.getCurrentScene().getSchemaEdges().add(edge);
        var result = OneCSceneDemand.extract(model, model.getCurrentScene(), sheet.getId());
        assertTrue(result.lines().isEmpty());
        assertTrue(result.warnings().stream().anyMatch(w -> w.contains("не задана длина")));
    }
}
