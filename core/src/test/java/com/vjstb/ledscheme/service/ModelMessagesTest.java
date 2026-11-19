package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.CableLengthProfile;
import com.vjstb.ledscheme.model.SchemaEdge;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import static org.junit.jupiter.api.Assertions.*;

/** Changing display language must not rename saved objects or classify a user's cable by its label. */
@Isolated
class ModelMessagesTest {
    @Test void openingARussianProjectInEnglishPreservesNamesAndUndoRestoresTheOriginal(@TempDir Path dir) {
        String previous = UiText.locale().getLanguage();
        try {
            UiText.initialize("ru");
            var store = new WorkspaceStore(dir.resolve("workspace.json").toFile());
            var model = new AppModel(store);
            String project = "Сигнал — {0}";
            String scene = "Сцена 'А'";
            String surface = "Переименование поверхности";
            model.selectProject(model.addProject(project));
            model.selectScene(model.addScene(scene));
            String id = model.addProjectionSurface(surface).getId();

            UiText.initialize("en");
            var reopened = new AppModel(store);
            reopened.selectProject(reopened.getWorkspace().getProjects().stream()
                    .filter(p -> project.equals(p.getName())).findFirst().orElseThrow());
            reopened.selectScene(reopened.getCurrentProject().getScenes().stream()
                    .filter(s -> scene.equals(s.getName())).findFirst().orElseThrow());
            var original = reopened.projectionSurfaces().getFirst();
            assertEquals(id, original.getId());
            assertEquals(surface, original.getName());
            reopened.renameProjectionSurface(original, "Новый экран {1}");
            assertEquals("Rename projection surface", reopened.undoLabels().getFirst());
            reopened.undo();
            assertEquals(surface, reopened.projectionSurfaces().getFirst().getName());
            assertEquals(id, reopened.projectionSurfaces().getFirst().getId());
        } finally {
            UiText.initialize(previous);
        }
    }

    @Test void unnamedWireAndNamedCableWithIdenticalLabelsKeepSeparateCountsAcrossLanguages() {
        String previous = UiText.locale().getLanguage();
        try {
            UiText.initialize("en");
            String name = SceneSpecCalc.unknownTypeLabel(null);
            var named = new SchemaEdge(SchemaMode.SIGNAL, "a", "b", null);
            named.setWireType(name);
            named.setWireCount(4);
            var unnamed = new SchemaEdge(SchemaMode.SIGNAL, "c", "d", null);
            var sheets = List.of(new SceneSpecCalc.SheetData("id", SchemaMode.SIGNAL, "Лист",
                    List.of(), List.of(named, unnamed)));
            var profile = new CableLengthProfile();
            Function<String, CableLengthProfile> profileOf = type -> name.equals(type) ? profile : null;
            var wiring = SceneSpecCalc.wiring(sheets, profileOf, type -> null, (sheet, edge) -> null);
            assertEquals(2, wiring.purchase().size());
            assertEquals("Signal", wiring.purchase().getFirst().modeLabel());
            assertEquals("length unspecified", wiring.purchase().getFirst().note());
            assertEquals(name, wiring.purchase().getFirst().wireType());

            UiText.initialize("ru");
            var rows = SceneSpecCalc.wireSpecRows(wiring, sheets, profileOf, (sheet, edge) -> null);
            assertEquals(2, rows.size());
            assertEquals("Сигнал: " + name + " (длина не указана)", rows.getFirst().label());
            assertArrayEquals(new int[]{4}, rows.getFirst().counts());
            assertArrayEquals(new int[]{1}, rows.getLast().counts());
        } finally {
            UiText.initialize(previous);
        }
    }

    @Test void renumberingControllersInEnglishKeepsAnEngineersRussianLabel(@TempDir Path dir) {
        String previous = UiText.locale().getLanguage();
        try {
            var model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            model.selectProject(model.addProject("P"));
            model.selectScene(model.addScene("S"));
            var type = new CabinetType();
            type.setName("LED");
            var screen = model.addScreen("E", model.addCabinetType(type).getId(), 1, 1, 0, 0);
            var preset = model.addControllerPreset("VX", "", 4, 1000, 0, false, List.of());
            var owned = model.addControllerToScreen(screen, preset.getId(), null);
            owned.setLabel("Контроллер FOH");

            UiText.initialize("en");
            var next = model.addControllerToScreen(screen, preset.getId(), null);
            assertEquals("Контроллер FOH", owned.getLabel());
            assertEquals("Controller 2", next.getLabel());
            next.setLabel("Controller 17");
            UiText.initialize("ru");
            assertEquals("Контроллер 3", model.addControllerToScreen(screen, preset.getId(), null).getLabel());
            assertEquals("Controller 17", next.getLabel());
        } finally {
            UiText.initialize(previous);
        }
    }
}
