package com.vjstb.ledscheme.ui;

import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.io.File;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Dev helper, off by default: shows the loading window with a simulated progress and photographs it. */
class SplashShotTest {
    @Test
    void shoot() throws Exception {
        String dir = System.getProperty("splash.shots");
        Assumptions.assumeTrue(dir != null);
        var tmp = java.nio.file.Files.createTempDirectory("splash-cal");
        com.vjstb.ledscheme.startup.StartupProgress.start(tmp.resolve("c.json"));
        com.vjstb.ledscheme.startup.StartupProgress.enter("settings", "Чтение настроек");
        var holder = new StartupSplash[1];
        // like the application: the splash is made on the Swing thread, which then stays busy while the window is built
        SwingUtilities.invokeLater(() -> {
            holder[0] = new StartupSplash();
            try { Thread.sleep(6000); } catch (InterruptedException ignored) { }
        });
        Thread.sleep(300);
        Window w = null;
        for (Window x : Window.getWindows()) if (x.isShowing() && x.getType() == Window.Type.UTILITY) w = x;
        System.out.println("splash window: " + (w == null ? "none" : w.getBounds() + " showing=" + w.isShowing()));
        var robot = new Robot();
        String[][] stages = {{"theme", "Применение темы"}, {"workspace", "Проекты"}, {"panels", "Модули"}, {"show", "Открытие окна"}};
        for (int i = 0; i < 5; i++) {
            Thread.sleep(900);
            if (i > 0 && i <= stages.length) com.vjstb.ledscheme.startup.StartupProgress.enter(stages[i - 1][0], stages[i - 1][1]);
            Rectangle r = w == null ? new Rectangle(600, 400, 408, 208) : w.getBounds();
            javax.imageio.ImageIO.write(robot.createScreenCapture(r), "png", new File(dir, "splash_test_" + i + ".png"));
        }
        holder[0].close();
    }
}
