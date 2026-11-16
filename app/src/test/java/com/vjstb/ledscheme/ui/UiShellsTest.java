package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Облики главного окна (ветка avetb_visuals): профиль с неизвестным обликом открывается классическим, столы читаются и
 * пишутся без потерь и не пропускают недопустимые сочетания («Питание» и «Сигнал» рядом дали бы два холста в одном
 * режиме), а главное окно собирается в каждом из трёх обликов и переносит панели этапов между панелями стола.
 */
class UiShellsTest {

    @Test
    void unknownOrEmptyShellFallsBackToClassic() {
        assertEquals(UiShellKind.CLASSIC, UiShellKind.byId(null));
        assertEquals(UiShellKind.CLASSIC, UiShellKind.byId("что-то"));
        assertEquals(UiShellKind.GUIDE, UiShellKind.byId("guide"));
        assertEquals(UiShellKind.WORKSPACES, UiShellKind.byId("workspaces"));
    }

    @Test
    void desksRoundTripAndDropInvalidStages() {
        List<WorkspaceDesks.Desk> parsed = WorkspaceDesks.parse(List.of(
                "Монтаж|Сетап,Питание", "Мусор|Нет такого этапа", "Сразу оба|Питание,Сигнал", "без-черты"));
        assertEquals(2, parsed.size(), "строка без известных этапов и без разделителя отброшена");
        assertEquals(List.of("Сетап", "Питание"), parsed.get(0).stages());
        assertEquals(List.of("Питание", "Сигнал"), parsed.get(1).stages(), "«Питание» и «Сигнал» рядом разрешены");
        assertEquals(List.of("Питание", "Питание"), WorkspaceDesks.parse(List.of("Две|Питание,Питание")).get(0).stages(),
                "«Питание» можно открыть дважды (с разными экранами)");
        assertEquals(List.of("Сетап"), WorkspaceDesks.parse(List.of("Две|Сетап,Сетап")).get(0).stages(),
                "остальные этапы дважды не открываются");
        assertEquals(List.of("Монтаж|Сетап,Питание", "Сразу оба|Питание,Сигнал"), WorkspaceDesks.serialize(parsed));
    }

    @Test
    void emptyProfileGetsDefaultDesksAndConflictsAreExplained() {
        assertFalse(WorkspaceDesks.parse(List.of()).isEmpty());
        assertFalse(WorkspaceDesks.parse(null).isEmpty());
        assertNull(WorkspaceDesks.conflict(List.of(StageSwitcher.POWER), StageSwitcher.SIGNAL));
        assertNotNull(WorkspaceDesks.conflict(List.of(StageSwitcher.SETUP), StageSwitcher.SETUP));
        assertNull(WorkspaceDesks.conflict(List.of(StageSwitcher.SETUP), StageSwitcher.POWER));
    }

    /** Панель-заглушка этапа: считает, сколько раз ей закрепляли экран. */
    private static final class Dummy extends JPanel implements StagePanel {
        private final String id;
        private java.util.function.Supplier<com.vjstb.ledscheme.model.Screen> override;

        Dummy(String id) {
            this.id = id;
        }

        @Override
        public String stageId() {
            return id;
        }

        @Override
        public boolean supportsScreenPin() {
            return StageSwitcher.POWER.equals(id) || StageSwitcher.SIGNAL.equals(id);
        }

        @Override
        public void setScreenOverride(java.util.function.Supplier<com.vjstb.ledscheme.model.Screen> screen) {
            override = screen;
        }
    }

    @Test
    void workspaceMovesStagePanelsAndPinsDifferentScreensToTwoPanesOfOneStage(@TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Нет дисплея — UI-тест пропущен");
        SwingUtilities.invokeAndWait(() -> {
            AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "ws.json")));
            com.vjstb.ledscheme.model.CabinetType type = new com.vjstb.ledscheme.model.CabinetType();
            type.setName("T");
            model.addCabinetType(type);
            model.selectProject(model.addProject("P"));
            model.selectScene(model.addScene("S"));
            com.vjstb.ledscheme.model.Screen a = model.addScreen("A", type.getId(), 1, 1, 0, 0);
            com.vjstb.ledscheme.model.Screen b = model.addScreen("B", type.getId(), 1, 1, 5000, 0);
            model.selectScreen(a);

            List<StagePanel> primary = new java.util.ArrayList<>();
            for (String s : StageSwitcher.STAGES) {
                primary.add(new Dummy(s));
            }
            List<StagePanel> extras = new java.util.ArrayList<>();
            List<StagePanel> focused = new java.util.ArrayList<>();
            List<List<String>> saved = new java.util.ArrayList<>();
            WorkspaceShell shell = new WorkspaceShell(primary, List.of(StageSwitcher.STAGES), WorkspaceDesks.parse(List.of(
                    "Один|Сетап", "Два|Питание,Питание")), d -> saved.add(WorkspaceDesks.serialize(d)), focused::add,
                    stage -> {
                        Dummy d = new Dummy(stage);
                        extras.add(d);
                        return d;
                    }, model);
            assertEquals(1, shell.paneCount());
            assertEquals(StageSwitcher.SETUP, shell.focusedStage());

            shell.showStage(StageSwitcher.POWER); // этап есть на другом столе: переход на него
            assertEquals(2, shell.paneCount());
            assertEquals(1, extras.size(), "для второй панели «Питания» создан второй экземпляр");
            assertEquals(StageSwitcher.POWER, focused.get(focused.size() - 1).stageId());
            String pin0 = shell.pinOf(0);
            String pin1 = shell.pinOf(1);
            assertNotNull(pin0);
            assertNotNull(pin1);
            assertFalse(pin0.equals(pin1), "два экрана одного этапа не повторяются");
            assertTrue(((Dummy) primary.get(1)).override != null && ((Dummy) extras.get(0)).override != null,
                    "обеим панелям закреплён свой экран");

            shell.showStage(StageSwitcher.OUTPUT); // нет на столе: занимает сфокусированную панель
            assertEquals(StageSwitcher.OUTPUT, shell.focusedStage());
            assertEquals(2, shell.paneCount());
            assertNull(shell.pinOf(1), "у единственной панели «Питание» закрепления нет: она снова следует за выбором");
            assertFalse(saved.isEmpty(), "правка стола сохранена в профиль");
        });
    }

    @Test
    void mainFrameBuildsInEveryShell(@TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Нет дисплея — UI-тест пропущен");
        for (UiShellKind kind : UiShellKind.values()) {
            SwingUtilities.invokeAndWait(() -> {
                AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), kind.id() + "-ws.json")));
                model.selectProject(model.addProject("P"));
                model.selectScene(model.addScene("S"));
                SettingsManager settings = new SettingsManager(
                        new SettingsStore(new File(dir.toFile(), kind.id() + "-settings.json")));
                settings.setUiShell(kind.id());
                MainFrame frame = new MainFrame(model, settings);
                frame.pack();
                frame.dispose();
            });
        }
    }
}
