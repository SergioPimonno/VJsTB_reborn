package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.*;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.theme.ParameterCatalog;
import com.vjstb.ledscheme.theme.ParameterContext;
import com.vjstb.ledscheme.theme.ThemeParameter;
import com.vjstb.ledscheme.theme.VisualTheme.Instrument;
import com.vjstb.ledscheme.theme.VisualTheme.Label;
import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What an instrument does with a catalog value: views, writes, pinned objects, and why it can be unavailable. */
class BoundInstrumentTest {
    private final String previousLanguage = UiText.locale().getLanguage();

    private AppModel model;
    private SettingsManager settings;
    private Screen first, second;

    @AfterEach void restoreLanguage() { UiText.initialize(previousLanguage); }

    private void setUp(Path dir) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
            settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
            var cabinet = new CabinetType();
            cabinet.setName("Synthetic");
            cabinet.setWidthMm(500);
            cabinet.setHeightMm(500);
            cabinet.setResolutionWidth(128);
            cabinet.setResolutionHeight(128);
            model.addCabinetType(cabinet);
            model.selectProject(model.addProject("P"));
            model.selectScene(model.addScene("S"));
            first = model.addScreen("Left desk", cabinet.getId(), 2, 2, 100, 200);
            second = model.addScreen("Right desk", cabinet.getId(), 1, 1, 900, 800);
            model.selectScreen(first);
        });
    }

    private BoundInstrument make(Instrument i) { return new BoundInstrument(i, model, settings); }

    private static <T extends Component> T first(Container root, Class<T> type) {
        for (Component c : root.getComponents()) {
            if (type.isInstance(c)) return type.cast(c);
            if (c instanceof Container inner) {
                T found = first(inner, type);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String shown(BoundInstrument b) {
        JLabel l = first(b, JLabel.class);
        return l == null ? "" : l.getText();
    }

    @Test void calculatedValuesAreOnlyShown(@TempDir Path dir) throws Exception {
        setUp(dir);
        SwingUtilities.invokeAndWait(() -> {
            // The theme asks for a slider of a calculated value; the instrument degrades to an indicator and never writes.
            var b = make(new Instrument("w1", "signal", "slider", null, "scene.power", null));
            assertNull(first(b, JSlider.class));
            assertNull(first(b, JSpinner.class));
            int depth = model.undoDepth();
            b.refresh(new ParameterContext.Cache());
            assertFalse(shown(b).isBlank());
            assertEquals(depth, model.undoDepth(), "refreshing never writes to the model");
            var patched = make(new Instrument("w2", "signal", "indicator", "patched"));
            patched.refresh(new ParameterContext.Cache());
            assertNotNull(first(patched, JProgressBar.class), "a bounded value gets a scale");
        });
    }

    @Test void oneGestureIsOneUndoStep(@TempDir Path dir) throws Exception {
        setUp(dir);
        SwingUtilities.invokeAndWait(() -> {
            var b = make(new Instrument("w1", "signal", "slider", "screenX"));
            b.refresh(new ParameterContext.Cache());
            var slider = first(b, JSlider.class);
            int depth = model.undoDepth();
            slider.setValueIsAdjusting(true);
            slider.setValue(300);
            slider.setValue(350);
            assertEquals(depth, model.undoDepth(), "dragging does not write");
            slider.setValueIsAdjusting(false);
            assertEquals(350d, first.getPosXMm());
            assertEquals(depth + 1, model.undoDepth());
            model.undo();
            assertEquals(100d, first.getPosXMm());
        });
    }

    @Test void twoDesksCanShowDifferentScreens(@TempDir Path dir) throws Exception {
        setUp(dir);
        SwingUtilities.invokeAndWait(() -> {
            var cache = new ParameterContext.Cache();
            var left = make(new Instrument("w1", "signal", "number", null, "screen.x", "screen:" + first.getId()));
            var right = make(new Instrument("w2", "signal", "number", null, "screen.x", "screen:" + second.getId()));
            var follower = make(new Instrument("w3", "signal", "number", null, "screen.x", null));
            for (var b : List.of(left, right, follower)) b.refresh(cache);
            assertEquals(100d, ((Number) first(left, JSpinner.class).getValue()).doubleValue());
            assertEquals(900d, ((Number) first(right, JSpinner.class).getValue()).doubleValue());
            assertTrue(shown(right).startsWith("Right desk"), shown(right));
            model.selectScreen(second);
            cache = new ParameterContext.Cache();
            for (var b : List.of(left, right, follower)) b.refresh(cache);
            assertEquals(100d, ((Number) first(left, JSpinner.class).getValue()).doubleValue(), "pinned stays");
            assertEquals(900d, ((Number) first(follower, JSpinner.class).getValue()).doubleValue(), "follower moves");
            // Editing the pinned instrument edits its own screen.
            first(left, JSpinner.class).setValue(555d);
            assertEquals(555d, first.getPosXMm());
            assertEquals(900d, second.getPosXMm());
        });
    }

    @Test void deletedPinnedObjectAndMissingSelectionExplainThemselves(@TempDir Path dir) throws Exception {
        setUp(dir);
        SwingUtilities.invokeAndWait(() -> {
            var cache = new ParameterContext.Cache();
            var gone = make(new Instrument("w1", "signal", "number", null, "screen.x", "screen:was-deleted"));
            gone.refresh(cache);
            assertEquals(UiText.get("themeStudio", "value.needTarget"), shown(gone));
            assertFalse(first(gone, JSpinner.class).isEnabled());
            model.selectScreen(null);
            var follower = make(new Instrument("w2", "signal", "number", "screenX"));
            follower.refresh(new ParameterContext.Cache());
            assertEquals(UiText.get("themeStudio", "value.needScreen"), shown(follower));
        });
    }

    @Test void aRemovedModuleKeepsItsPlaceAndComesBack(@TempDir Path dir) throws Exception {
        setUp(dir);
        var parameter = new ThemeParameter("test.module.gauge", "test_module", ThemeParameter.Scope.PROFILE,
                ThemeParameter.Type.NUMBER, "u", new Label("Тестовое", "Sample"), new Label("Модуль", "Module"), null, null, null,
                false, false, List.of(), null, c -> 7d, null);
        Supplier<List<ThemeParameter>> provider = () -> List.of(parameter);
        var definition = new Instrument("w1", "signal", "indicator", null, "test.module.gauge", null);
        SwingUtilities.invokeAndWait(() -> {
            ParameterCatalog.register(provider);
            var b = make(definition);
            try {
                b.refresh(new ParameterContext.Cache());
                assertTrue(shown(b).contains("7"));
                assertFalse(b.stale());
            } finally { ParameterCatalog.unregister(provider); }
            // The module is gone: the same definition stays, says why, and asks for a rebuild when it returns.
            assertTrue(b.stale());
            b.refresh(new ParameterContext.Cache());
            assertEquals(UiText.get("themeStudio", "value.unknown", "test.module.gauge"), shown(b));
            var orphan = make(definition);
            ParameterCatalog.register(provider);
            try { assertTrue(orphan.stale(), "found again: the widget must be rebuilt with the real controls"); }
            finally { ParameterCatalog.unregister(provider); }
        });
    }

    @Test void languageChangesTheCaptionNotTheBinding(@TempDir Path dir) throws Exception {
        setUp(dir);
        SwingUtilities.invokeAndWait(() -> {
            var definition = new Instrument("w1", "signal", "number", "screenX");
            var b = make(definition);
            String ru = ((javax.swing.border.TitledBorder) b.getBorder()).getTitle();
            assertEquals("Экран → Прериг → X, мм", ru);
            UiText.initialize("en");
            b.refresh(new ParameterContext.Cache());
            assertEquals("Screen → Prerig → X, мм", ((javax.swing.border.TitledBorder) b.getBorder()).getTitle());
            assertEquals(definition, b.definition);
        });
    }

    @Test void booleanAndChoiceValuesUseTheirOwnControls(@TempDir Path dir) throws Exception {
        setUp(dir);
        SwingUtilities.invokeAndWait(() -> {
            var toggle = make(new Instrument("w1", "signal", "toggle", null, "profile.snap.center", null));
            var list = make(new Instrument("w2", "signal", "list", null, "profile.schema.arrow", null));
            var cache = new ParameterContext.Cache();
            toggle.refresh(cache);
            list.refresh(cache);
            var box = first(toggle, JCheckBox.class);
            var combo = (JComboBox<?>) first(list, JComboBox.class);
            assertEquals(settings.activeProfile().isCanvasSnapToCenter(), box.isSelected());
            box.doClick();
            assertEquals(box.isSelected(), settings.activeProfile().isCanvasSnapToCenter());
            combo.setSelectedIndex(1);
            assertEquals("SEGMENTS", settings.activeProfile().getSchemaArrowPlacement().name());
            combo.setSelectedIndex(0);
            assertEquals("TARGET", settings.activeProfile().getSchemaArrowPlacement().name());
        });
    }
}
