package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.theme.VisualTheme;
import com.vjstb.ledscheme.theme.VisualTheme.Label;
import com.vjstb.ledscheme.theme.VisualTheme.ThemeButton;
import com.vjstb.ledscheme.theme.VisualTheme.ThemeWindow;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Theme windows can outlive a menu rebuild or a module toggle, so a captured handler could bypass the live menu. */
class ThemeWindowDialogTest {
    private static final Label DESK = new Label("Пульт", "Desk");
    private static final Label HELP = new Label("Помощь", "Help");
    private static final VisualTheme THEME = new VisualTheme(1, "Monitor", Map.of(), List.of(
            new ThemeWindow("desk", DESK, List.of(new ThemeButton("planner", new Label("План", "Plan")))),
            new ThemeWindow("help", HELP, List.of(new ThemeButton("guide", HELP)))));

    @TempDir Path directory;
    private final Map<String, String> previous = new HashMap<>();
    private final String language = UiText.locale().getLanguage();
    private AppModel model;
    private SettingsManager settings;

    @BeforeEach void isolateInstallation() {
        for (String key : List.of("ave.app", "ave.data", "ave.addons.dir")) {
            previous.put(key, System.setProperty(key, directory.toString()));
        }
        Modules.reload();
        model = new AppModel(new WorkspaceStore(directory.resolve("workspace.json").toFile()));
        settings = new SettingsManager(new SettingsStore(directory.resolve("settings.json").toFile()));
    }

    @AfterEach void restoreInstallation() {
        previous.forEach((key, value) -> {
            if (value == null) System.clearProperty(key);
            else System.setProperty(key, value);
        });
        Modules.reload();
        UiText.initialize(language);
    }

    @Test void menusUseTheInterfaceLanguageAndExposeOnlyRegisteredCommands() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            for (String locale : List.of("ru", "en")) {
                UiText.initialize(locale);
                MainMenuBar bar = bar(null, THEME);
                JMenu menu = windows(bar);
                assertEquals(UiText.en() ? "Theme windows" : "Окна темы", menu.getText());
                assertEquals(UiText.en() ? "Desk" : "Пульт", menu.getItem(0).getText());
                assertEquals(UiText.en() ? "Help" : "Помощь", menu.getItem(1).getText());
                Map.of("settings", "settings", "guide", "guide", "about", "versionInfo", "hotkeys", "hotkeys",
                        "vtiming", "timing", "planner", "planner").forEach((action, key) ->
                        assertEquals(UiText.get("mainMenus", key), bar.availableThemeAction(action).getText()));
                assertNull(bar.availableThemeAction("update"));
                assertNull(windows(bar(null, null)));
                assertNull(windows(bar(null, new VisualTheme(1, "Colors", Map.of(), List.of()))));
            }
        });
    }

    @Test void openWindowsUseTheReplacementMenuAndRecheckThePlannerFlagOnClick() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        UiText.initialize("en");
        SwingUtilities.invokeAndWait(() -> {
            JFrame frame = new JFrame();
            try {
                MainMenuBar first = bar(frame, THEME);
                frame.setJMenuBar(first);
                JMenu menu = windows(first);
                menu.getItem(0).doClick(0);
                menu.getItem(1).doClick(0);
                List<ThemeWindowDialog> dialogs = dialogs(frame);
                assertEquals(2, dialogs.size());
                var desk = dialogs.stream().filter(d -> d.getTitle().equals("Desk")).findFirst().orElseThrow();
                JButton plan = findButton(desk, "Plan");
                assertNotNull(plan);
                AtomicInteger oldCalls = countClicks(first.availableThemeAction("planner"));
                MainMenuBar rebuilt = bar(frame, THEME);
                frame.setJMenuBar(rebuilt);
                windows(rebuilt).getItem(0).doClick(0);
                assertEquals(dialogs, dialogs(frame));
                JMenuItem target = rebuilt.availableThemeAction("planner");
                AtomicInteger calls = countClicks(target);
                plan.doClick(0);
                assertEquals(0, oldCalls.get());
                assertEquals(1, calls.get());
                target.setEnabled(false);
                plan.doClick(0);
                target.setEnabled(true);
                Files.writeString(directory.resolve("modules.properties"), "planner=false");
                Modules.reload();
                plan.doClick(0);
                assertEquals(1, calls.get());
                assertNull(bar(frame, THEME).availableThemeAction("planner"));
            } catch (java.io.IOException ex) {
                throw new AssertionError(ex);
            } finally {
                frame.dispose();
            }
        });
    }

    private MainMenuBar bar(JFrame frame, VisualTheme theme) {
        return new MainMenuBar(frame, model, settings, () -> {}, theme);
    }

    private static JMenu windows(MainMenuBar bar) {
        for (Component component : bar.getComponents()) {
            if (component instanceof JMenu menu && menu.getText().equals(UiText.get("mainMenus", "personalize"))) {
                for (Component item : menu.getMenuComponents()) {
                    if (item instanceof JMenu sub && sub.getText().equals(UiText.get("mainMenus", "theme.windows"))) {
                        return sub;
                    }
                }
            }
        }
        return null;
    }

    private static List<ThemeWindowDialog> dialogs(JFrame frame) {
        return Arrays.stream(frame.getOwnedWindows()).filter(ThemeWindowDialog.class::isInstance)
                .map(ThemeWindowDialog.class::cast).filter(ThemeWindowDialog::isShowing).toList();
    }

    private static JButton findButton(Container parent, String label) {
        for (Component c : parent.getComponents()) {
            if (c instanceof JButton button && label.equals(button.getText())) return button;
            if (c instanceof Container child) {
                JButton match = findButton(child, label);
                if (match != null) return match;
            }
        }
        return null;
    }

    private static AtomicInteger countClicks(JMenuItem item) {
        for (var listener : item.getActionListeners()) item.removeActionListener(listener);
        AtomicInteger calls = new AtomicInteger();
        item.addActionListener(e -> calls.incrementAndGet());
        return calls;
    }
}
