package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.formdev.flatlaf.FlatDarkLaf;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Скриншоты обликов для сверки с эскизами ({@code docs/avetb-visuals}). Запускается только с
 * {@code -Dshell.shots=<папка>}: окно не показывается на экране, кадр рисуется в картинку. Обычный прогон тестов его пропускает.
 */
class ShellScreenshotsTest {

    @Test
    void renderShells(@TempDir Path dir) throws Exception {
        String out = System.getProperty("shell.shots");
        assumeTrue(out != null, "скриншоты не запрошены");
        assumeFalse(GraphicsEnvironment.isHeadless(), "Нет дисплея");
        new File(out).mkdirs();
        for (UiShellKind kind : new UiShellKind[] {UiShellKind.GUIDE, UiShellKind.WORKSPACES}) {
            for (String stage : new String[] {StageSwitcher.SETUP, StageSwitcher.POWER, StageSwitcher.SIGNAL}) {
                MainFrame[] frame = new MainFrame[1];
                SwingUtilities.invokeAndWait(() -> frame[0] = build(dir, kind, stage));
                // панели перестраиваются отложенно (invokeLater): даём очереди событий отработать несколько кругов
                for (int i = 0; i < 6; i++) {
                    SwingUtilities.invokeAndWait(() -> { });
                    Thread.sleep(60);
                }
                SwingUtilities.invokeAndWait(() -> paint(frame[0], out, kind, stage));
            }
        }
    }

    private static void paint(MainFrame frame, String out, UiShellKind kind, String stage) {
        try {
            frame.validate();
            frame.doLayout();
            frame.validate();
            BufferedImage img = new BufferedImage(1500, 900, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            frame.getRootPane().paint(g);
            g.dispose();
            ImageIO.write(img, "png", new File(out, kind.id() + "-" + stage + ".png"));
            frame.dispose();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static MainFrame build(Path dir, UiShellKind kind, String stage) {
        try {
            ShellTheme.prepare(kind);
            UIManager.setLookAndFeel(new FlatDarkLaf());
            Palette.applyTheme(true);
            ShellTheme.applyPalette(kind, false);
            AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), kind.id() + stage + "-ws.json")));
            CabinetType type = new CabinetType();
            type.setName("P2.6 " + kind.id() + stage + System.nanoTime());
            model.addCabinetType(type);
            model.selectProject(model.addProject("Чемпионат 2026"));
            model.selectScene(model.addScene("Основная сцена"));
            model.selectScreen(model.addScreen("Центр", type.getId(), 4, 8, 0, 0));
            model.addScreen("Левый борт", type.getId(), 3, 6, 6000, 0);
            SettingsManager settings = new SettingsManager(
                    new SettingsStore(new File(dir.toFile(), kind.id() + stage + "-settings.json")));
            settings.setUiShell(kind.id());
            MainFrame frame = new MainFrame(model, settings);
            frame.pack();
            frame.setSize(1500, 900);
            frame.gotoStage(stage);
            return frame;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
