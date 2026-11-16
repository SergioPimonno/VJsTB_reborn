package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.stage.LibrariesStagePanel;
import com.vjstb.ledscheme.ui.stage.OutputStagePanel;
import com.vjstb.ledscheme.ui.stage.PowerStagePanel;
import com.vjstb.ledscheme.ui.stage.Scene3DStagePanel;
import com.vjstb.ledscheme.ui.stage.SetupStagePanel;
import com.vjstb.ledscheme.ui.stage.SignalStagePanel;
import com.vjstb.ledscheme.ui.stage.VisualizationStagePanel;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Контракт панели этапа ({@link StagePanel}): главное окно и оболочки спрашивают у панелей, а не проверяют название этапа.
 * Тест ловит расхождение (этап без панели, два этапа с одним id, цепочки или цифровые клавиши не на тех панелях),
 * после которого окно молча перестало бы обрабатывать клавиши или показало бы не тот этап.
 */
class StagePanelContractTest {

    @Test
    void everyStageHasExactlyOnePanelAndOnlyWiringStagesBuildChains(@TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Нет дисплея — UI-тест пропущен");
        SwingUtilities.invokeAndWait(() -> {
            AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "ws.json")));
            model.selectProject(model.addProject("P"));
            model.selectScene(model.addScene("S"));
            SettingsManager settings = new SettingsManager(new SettingsStore(new File(dir.toFile(), "s.json")));
            SetupStagePanel setup = new SetupStagePanel(model, settings);
            PowerStagePanel power = new PowerStagePanel(model, settings);
            SignalStagePanel signal = new SignalStagePanel(model, settings);
            List<StagePanel> all = List.of(setup, power, signal, new VisualizationStagePanel(model, settings),
                    new Scene3DStagePanel(model, settings, s -> { }), new OutputStagePanel(model, settings),
                    new LibrariesStagePanel(model, settings));

            List<String> ids = new ArrayList<>();
            for (StagePanel p : all) {
                ids.add(p.stageId());
                assertNotNull(p.component());
            }
            assertEquals(new HashSet<>(List.of(StageSwitcher.STAGES)), new HashSet<>(ids), "по панели на каждый этап");
            assertEquals(ids.size(), new HashSet<>(ids).size(), "id этапов не повторяются");

            assertNotNull(power.chainController());
            assertNotNull(signal.chainController());
            assertNull(setup.chainController(), "в Сетапе цепочек нет");
            assertFalse(setup.handleDigitHotkey(1), "цифры в Сетапе не перехватываются");
            assertTrue(power.handleDigitHotkey(2), "фаза питания 1–3");
            assertFalse(power.handleDigitHotkey(7), "вне 1–3 клавиша питания не занята");
            assertEquals(Modules.SCENE_3D, all.get(4).requiredModule(), "3D-сцена скрывается вместе со своим модулем");
            assertNull(setup.requiredModule());
        });
    }
}
