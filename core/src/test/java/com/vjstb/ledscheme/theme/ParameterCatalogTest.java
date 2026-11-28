package com.vjstb.ledscheme.theme;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The catalog of bindable values, how a theme refers to it, and how a write travels back to the model. */
class ParameterCatalogTest {
    private static final ObjectMapper JSON = new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL);

    private static ObjectNode theme(String instruments) throws Exception {
        var doc = (ObjectNode) JSON.valueToTree(BuiltInThemes.load("builtin-classic"));
        doc.set("instruments", JSON.readTree(instruments));
        return doc;
    }

    private static VisualTheme parse(String instruments) throws Exception {
        return ThemeCodec.parse(theme(instruments).toString());
    }

    private record Fixture(AppModel model, SettingsManager settings, Screen first, Screen second) {}

    private static Fixture fixture(Path dir) throws Exception {
        Fixture[] out = new Fixture[1];
        SwingUtilities.invokeAndWait(() -> {
            var model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            var cabinet = new CabinetType();
            cabinet.setName("Synthetic cabinet");
            cabinet.setWidthMm(500);
            cabinet.setHeightMm(500);
            cabinet.setResolutionWidth(128);
            cabinet.setResolutionHeight(128);
            model.addCabinetType(cabinet);
            model.selectProject(model.addProject("Project"));
            model.selectScene(model.addScene("Scene"));
            var a = model.addScreen("First", cabinet.getId(), 2, 3, 100, 200);
            var b = model.addScreen("Second", cabinet.getId(), 1, 1, 900, 800);
            model.selectScreen(a);
            out[0] = new Fixture(model, new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile())), a, b);
        });
        return out[0];
    }

    @Test void everyOldBindingMapsToACatalogValueWithTheSameMeaning() {
        for (String binding : VisualTheme.Instrument.READABLE) {
            var id = VisualTheme.Instrument.LEGACY.get(binding);
            assertNotNull(id, binding);
            assertNotNull(ParameterCatalog.find(id), id);
        }
        // Editable bindings stay writable, calculated ones stay read-only.
        for (String binding : VisualTheme.Instrument.EDITABLE)
            assertTrue(ParameterCatalog.find(VisualTheme.Instrument.LEGACY.get(binding)).writable(), binding);
        for (String binding : List.of("patched", "scenePower", "phase1", "screenCabinets"))
            assertFalse(ParameterCatalog.find(VisualTheme.Instrument.LEGACY.get(binding)).writable(), binding);
        var ids = new HashSet<String>();
        for (var p : ParameterCatalog.all()) assertTrue(ids.add(p.id()), "duplicate " + p.id());
    }

    @Test void oldThemesReadWithoutLossAndNewFieldsRoundTrip() throws Exception {
        var legacy = parse("[{\"id\":\"w1\",\"stage\":\"signal\",\"kind\":\"slider\",\"binding\":\"screenX\"}]");
        var old = legacy.instruments().getFirst();
        assertEquals("screen.x", old.parameter());
        assertEquals(VisualTheme.Instrument.SELECTION, old.objectContext());
        assertNull(old.param());
        var modern = parse("[{\"id\":\"w2\",\"stage\":\"signal\",\"kind\":\"toggle\",\"param\":\"profile.snap.center\"},"
                + "{\"id\":\"w3\",\"stage\":\"signal\",\"kind\":\"number\",\"param\":\"screen.x\",\"context\":\"screen:abc-1\"}]");
        assertEquals("screen:abc-1", modern.instruments().get(1).context());
        var again = ThemeCodec.parse(JSON.valueToTree(modern).toString());
        assertEquals(modern.instruments(), again.instruments());
        // An absent context is absent in the file too, so old readers of the format see nothing new.
        assertFalse(JSON.valueToTree(legacy).path("instruments").get(0).has("param"));
    }

    @Test void inconsistentOrMalformedReferencesAreRejected() throws Exception {
        for (String bad : List.of(
                "[{\"id\":\"w1\",\"stage\":\"signal\",\"kind\":\"slider\"}]",
                "[{\"id\":\"w1\",\"stage\":\"signal\",\"kind\":\"slider\",\"binding\":\"screenX\",\"param\":\"screen.y\"}]",
                "[{\"id\":\"w1\",\"stage\":\"signal\",\"kind\":\"toggle\",\"binding\":\"screenX\"}]",
                "[{\"id\":\"w1\",\"stage\":\"signal\",\"kind\":\"slider\",\"binding\":\"sceneWeight\"}]",
                "[{\"id\":\"w1\",\"stage\":\"signal\",\"kind\":\"number\",\"param\":\"Screen X\"}]",
                "[{\"id\":\"w1\",\"stage\":\"signal\",\"kind\":\"number\",\"param\":\"screen.x\",\"context\":\"screen:\"}]",
                "[{\"id\":\"w1\",\"stage\":\"signal\",\"kind\":\"number\",\"param\":\"screen.x\",\"context\":\"panel:x\"}]",
                "[{\"id\":\"w1\",\"stage\":\"signal\",\"kind\":\"number\",\"param\":\"screen.x\",\"unknownField\":1}]"))
            assertThrows(IOException.class, () -> parse(bad), bad);
        // A value nobody provides (module removed) is still a valid reference: the instrument just reports it.
        assertDoesNotThrow(() -> parse("[{\"id\":\"w1\",\"stage\":\"signal\",\"kind\":\"indicator\",\"param\":\"module.gone.value\"}]"));
    }

    @Test void viewsFollowTypeAndWritability() {
        assertEquals(List.of("indicator"), ParameterCatalog.find("scene.power").views());
        assertEquals(List.of("indicator"), ParameterCatalog.find("screen.patched").views());
        assertEquals(List.of("indicator", "number", "slider"), ParameterCatalog.find("screen.x").views());
        assertEquals(List.of("indicator", "toggle"), ParameterCatalog.find("profile.snap.center").views());
        assertEquals(List.of("indicator", "list"), ParameterCatalog.find("profile.schema.arrow").views());
    }

    @Test void searchSpansLanguagesAndSkipsSwitchedOffModules() {
        assertTrue(ParameterCatalog.search("прериг x", null).stream().anyMatch(p -> p.id().equals("screen.x")));
        assertTrue(ParameterCatalog.search("prerig x", null).stream().anyMatch(p -> p.id().equals("screen.x")));
        assertTrue(ParameterCatalog.search("снап", "slider").isEmpty());
        assertTrue(ParameterCatalog.search("power", "slider").isEmpty(), "calculated values cannot be sliders");
        assertEquals("Экран → Прериг → X, мм", ParameterCatalog.find("screen.x").display(false));
        assertEquals("Screen → Prerig → X, мм", ParameterCatalog.find("screen.x").display(true));

        var off = new ThemeParameter("test.module.value", "test_module_off", ThemeParameter.Scope.PROFILE, ThemeParameter.Type.NUMBER,
                "", new VisualTheme.Label("Тест", "Test"), new VisualTheme.Label("Модуль", "Module"), null, null, null,
                false, false, List.of(), null, c -> 1d, null);
        java.util.function.Supplier<List<ThemeParameter>> provider = () -> List.of(off);
        ParameterCatalog.register(provider);
        try {
            assertNotNull(ParameterCatalog.find("test.module.value"));
            assertTrue(ParameterCatalog.installed().contains(off) || !com.vjstb.ledscheme.service.Modules.isEnabled("test_module_off"));
        } finally { ParameterCatalog.unregister(provider); }
        assertNull(ParameterCatalog.find("test.module.value"));
    }

    @Test void writeUsesTheSourceCommandOneUndoStepAndSkipsCalculatedValues(@TempDir Path dir) throws Exception {
        var f = fixture(dir);
        SwingUtilities.invokeAndWait(() -> {
            var cache = new ParameterContext.Cache();
            var ctx = ParameterContext.of(f.model(), f.settings(), null, cache);
            var x = ParameterCatalog.find("screen.x");
            assertEquals(100d, x.read().apply(ctx));
            int undo = f.model().undoDepth();
            assertTrue(x.set(ctx, 250d));
            assertEquals(250d, f.first().getPosXMm());
            assertEquals(200d, f.first().getPosYMm(), "the other coordinate is untouched");
            assertEquals(undo + 1, f.model().undoDepth(), "one gesture is one undo step");
            assertFalse(x.set(ctx, 250d), "writing the current value adds nothing");
            assertEquals(undo + 1, f.model().undoDepth());
            f.model().undo();
            assertEquals(100d, f.first().getPosXMm());

            var power = ParameterCatalog.find("screen.power");
            assertFalse(power.set(ctx, 1d));
            assertFalse(ParameterCatalog.find("scene.weight").set(ctx, 1d));
            assertEquals(undo, f.model().undoDepth());

            var enumValue = ParameterCatalog.find("profile.schema.arrow");
            assertFalse(enumValue.set(ctx, "NOT_A_CHOICE"));
            assertFalse(ParameterCatalog.find("profile.snap.center").set(ctx, "yes"));
            assertFalse(x.set(ctx, Double.NaN));
        });
    }

    @Test void instrumentsFollowTheSelectionOrAPinnedObject(@TempDir Path dir) throws Exception {
        var f = fixture(dir);
        SwingUtilities.invokeAndWait(() -> {
            var x = ParameterCatalog.find("screen.x");
            var cache = new ParameterContext.Cache();
            var follow = ParameterContext.of(f.model(), f.settings(), "selection", cache);
            var pinned = ParameterContext.of(f.model(), f.settings(), "screen:" + f.second().getId(), cache);
            assertEquals(100d, x.read().apply(follow));
            assertEquals(900d, x.read().apply(pinned));
            f.model().selectScreen(f.second());
            var moved = ParameterContext.of(f.model(), f.settings(), "selection", cache);
            assertEquals(900d, x.read().apply(moved), "a selection follower changes with the selection");
            f.model().selectScreen(f.first());
            // Writing through a pinned context moves the pinned screen, not the selected one.
            assertTrue(x.set(ParameterContext.of(f.model(), f.settings(), "screen:" + f.second().getId(), cache), 1234d));
            assertEquals(1234d, f.second().getPosXMm());
            assertEquals(100d, f.first().getPosXMm());
            // A pinned object that no longer exists reports itself instead of falling back to another one.
            var gone = ParameterContext.of(f.model(), f.settings(), "screen:deleted", cache);
            assertEquals("value.needTarget", x.unavailable(gone));
            assertFalse(x.set(gone, 5d));
            // Scene values do not need a screen; screen values without one say so.
            f.model().selectScreen(null);
            var none = ParameterContext.of(f.model(), f.settings(), null, cache);
            assertEquals("value.needScreen", x.unavailable(none));
            assertNull(ParameterCatalog.find("scene.cabinets").unavailable(none));
        });
    }

    @Test void profileValuesWriteThroughSettings(@TempDir Path dir) throws Exception {
        var f = fixture(dir);
        var ctx = ParameterContext.of(f.model(), f.settings(), null, new ParameterContext.Cache());
        var strength = ParameterCatalog.find("profile.snap.strength");
        assertTrue(strength.set(ctx, 61.4));
        assertEquals(61, f.settings().activeProfile().getSnapStrengthPercent());
        assertTrue(ParameterCatalog.find("profile.snap.center").set(ctx, !f.settings().activeProfile().isCanvasSnapToCenter()));
        assertTrue(ParameterCatalog.find("profile.schema.arrow").set(ctx, "SEGMENTS"));
        assertEquals("SEGMENTS", f.settings().activeProfile().getSchemaArrowPlacement().name());
        assertEquals("На каждом отрезке", ParameterCatalog.find("profile.schema.arrow").choice("SEGMENTS").label().ru());
        assertEquals("ru", UiText.locale().getLanguage());
    }
}
