package com.vjstb.ledscheme.ui.stage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.model.CaseType;
import com.vjstb.ledscheme.model.ControlRoomLayout;
import com.vjstb.ledscheme.model.PhysicalSpec;
import com.vjstb.ledscheme.model.RoomLibRef;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.room.RoomRackLayout;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.Window;
import java.io.File;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Сквозная проверка части вывода «Планер пультовой»: настоящий {@code runExport} пишет в папку сцены «Пульт» картинки
 * выбранных видов и спецификацию, без раскладок кнопка части не создаёт файлов. Модальные окна итога закрывает таймер.
 * Пропускается без дисплея.
 */
class OutputStageControlRoomTest {

    private static AppModel model(Path dir, boolean withLayout) {
        AppModel m = new AppModel(new WorkspaceStore(new File(dir.toFile(), "w.json")));
        m.selectProject(m.addProject("P"));
        m.selectScene(m.addScene("Жара"));
        if (withLayout) {
            CaseType c = new CaseType();
            c.setName("Рэк-кофр 6U");
            c.setWidthMm(600);
            c.setLengthMm(620);
            c.setHeightMm(430);
            PhysicalSpec cp = new PhysicalSpec();
            cp.setRackUnits(6);
            cp.setDepthMm(450.0);
            c.setPhysical(cp);
            m.addCaseType(c);
            ControlRoomLayout l = m.addControlRoomLayout("FOH");
            RoomRackLayout.newTower(l, new RoomLibRef(RoomLibRef.Kind.CASE, c.getId()), 200, 300);
        }
        return m;
    }

    /** Закрывает все показанные модальные окна (итог экспорта «Открыть папку?») каждые 150 мс. */
    private static Timer autoClose() {
        Timer t = new Timer(150, e -> {
            for (Window w : Window.getWindows()) {
                if (w instanceof JDialog d && d.isShowing() && d.isModal()) {
                    d.dispose();
                }
            }
        });
        t.start();
        return t;
    }

    private static void run(OutputStagePanel panel, File folder, EnumSet<OutputPart> parts, boolean single)
            throws Exception {
        var f = OutputStagePanel.class.getDeclaredField("chosenFolder");
        f.setAccessible(true);
        f.set(panel, folder);
        var m = OutputStagePanel.class.getDeclaredMethod("runExport", java.util.Set.class, boolean.class);
        m.setAccessible(true);
        Timer t = autoClose();
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    m.invoke(panel, parts, single);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
        } finally {
            t.stop();
        }
    }

    @Test
    void packageExportWritesTheChosenViewsAndTheSpecIntoTheSceneFolder(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless(), "Нет дисплея — UI-тест пропущен");
        AppModel m = model(dir, true);
        SettingsManager settings = new SettingsManager(new SettingsStore(new File(dir.toFile(), "settings.json")));
        settings.setControlRoomExportOptions(List.of("PLAN", "ELEVATION", "RACKS_TOP"), true);
        File out = new File(dir.toFile(), "out");
        run(new OutputStagePanel(m, settings), out, EnumSet.of(OutputPart.CONTROL_ROOM), false);

        File folder = new File(out, "Жара/Пульт");
        String[] names = folder.list();
        assertTrue(names != null, "папка «Пульт» создана: " + Arrays.toString(out.list()));
        assertEquals(4, names.length, "3 вида + спецификация: " + Arrays.toString(names));
        assertTrue(Arrays.stream(names).anyMatch(n -> n.contains("План")), Arrays.toString(names));
        assertTrue(Arrays.stream(names).anyMatch(n -> n.contains("Вид спереди")));
        assertTrue(Arrays.stream(names).anyMatch(n -> n.contains("Стойки сверху")));
        assertTrue(Arrays.stream(names).anyMatch(n -> n.endsWith("Спецификация.txt")));
        assertTrue(Arrays.stream(names).noneMatch(n -> n.contains("Стойки.") || n.endsWith("Стойки.jpg")),
                "не выбранный вид не рисуется");
    }

    @Test
    void filenamesAndDocumentContentsAreIndependent(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        AppModel model = model(dir, false);
        var settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
        for (boolean ascii : List.of(false, true)) {
            for (String language : List.of("ru", "en")) {
                settings.setEnglishExportNames(ascii);
                settings.setExportTextLanguage(language);
                Path out = java.nio.file.Files.createDirectory(dir.resolve(ascii + "-" + language));
                run(new OutputStagePanel(model, settings), out.toFile(), EnumSet.of(OutputPart.REPORT, OutputPart.SPEC), false);
                String report = java.nio.file.Files.readString(out.resolve(ascii ? "P_report.txt" : "P_отчёт.txt"));
                assertTrue(report.contains("Жара"), "User scene name must survive localization");
                assertEquals(language.equals("ru"), report.contains("ИТОГО ПО ПРОЕКТУ"));
                Path spec = out.resolve(ascii ? "Zhara/P_Zhara_Specification.xlsx" : "Жара/P_Жара_спецификация.xlsx");
                try (var workbook = org.apache.poi.ss.usermodel.WorkbookFactory.create(spec.toFile())) {
                    assertEquals(language.equals("ru"), workbook.getSheetName(0).matches(".*[А-Яа-я].*"));
                }
            }
        }
    }

    @Test
    void specsFollowDistinctSceneFoldersWhenEnglishNamesCollide(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        AppModel m = model(dir, true);
        m.selectScene(m.addScene("Zhara"));
        m.addControlRoomLayout("Пульт");
        SettingsManager settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
        settings.getSettings().setEnglishExportNames(true);
        settings.setControlRoomExportOptions(List.of("PLAN"), true);
        File out = dir.resolve("Папка").toFile();
        run(new OutputStagePanel(m, settings), out, EnumSet.of(OutputPart.CONTROL_ROOM, OutputPart.SPEC), false);

        for (String scene : List.of("Zhara", "Zhara (2)")) {
            assertTrue(new File(out, scene + "/P_Zhara_Specification.xlsx").isFile());
        }
        assertTrue(new File(out, "Zhara/Control Room/Zhara FOH Specification.txt").isFile());
        assertTrue(new File(out, "Zhara (2)/Control Room/Zhara (2) Pult Specification.txt").isFile());
    }

    @Test
    void eachJsxImportsTheActualPngsWhenScreenAndCanvasNamesCollide(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        AppModel m = model(dir, false);
        var cabinet = new com.vjstb.ledscheme.model.CabinetType();
        cabinet.setResolutionWidth(64);
        cabinet.setResolutionHeight(64);
        m.addCabinetType(cabinet);
        var left = m.addScreen("А", cabinet.getId(), 1, 1, 0, 0);
        var right = m.addScreen("A", cabinet.getId(), 1, 1, 0, 0);
        for (String name : List.of("К", "K")) {
            var canvas = m.addCanvas(name, 128, 64);
            m.addScreenToCanvas(canvas, left.getId(), 0, 0);
            m.addScreenToCanvas(canvas, right.getId(), 64, 0);
        }
        SettingsManager settings = new SettingsManager(new SettingsStore(dir.resolve("settings.json").toFile()));
        settings.getSettings().setEnglishExportNames(true);
        run(new OutputStagePanel(m, settings), dir.toFile(), EnumSet.of(OutputPart.AFTER_EFFECTS), false);

        Path presets = dir.resolve("Zhara/Presets");
        var all = new java.util.HashSet<String>();
        for (String canvas : List.of("K", "K (2)")) {
            String jsx = java.nio.file.Files.readString(presets.resolve("AE_Zhara_" + canvas + ".jsx"));
            var imports = java.util.regex.Pattern.compile("importPng\\(\"([^\"]+)\"\\)").matcher(jsx);
            var paths = new java.util.HashSet<String>();
            while (imports.find()) {
                String name = imports.group(1);
                assertTrue(java.nio.file.Files.isRegularFile(presets.resolve(name)), name);
                paths.add(name);
            }
            assertEquals(4, paths.size(), "two different screen masks and two guides");
            all.addAll(paths);
        }
        assertEquals(6, all.size(), "only the two shared screen masks repeat across canvases");
    }

    @Test
    void withoutLayoutsThePartCreatesNothing(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless(), "Нет дисплея — UI-тест пропущен");
        AppModel m = model(dir, false);
        SettingsManager settings = new SettingsManager(new SettingsStore(new File(dir.toFile(), "settings.json")));
        File out = new File(dir.toFile(), "out");
        run(new OutputStagePanel(m, settings), out, EnumSet.of(OutputPart.CONTROL_ROOM), false);
        assertTrue(!new File(out, "Жара/Пульт").exists(), "раскладок нет — папка не создаётся");
    }
}
