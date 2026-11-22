package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileWriter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Generator of the frames for the interactive scenarios of the current version (the C series and the re-shot steps of
 * the older ones) — not a regression. Builds the real {@code MainFrame} on the demo workspace of
 * {@link ScenarioShotSpike}, renders every frame to {@code <name>.png} and writes {@code hotspots.json}: for every key a
 * rectangle in fractions (0..1) of the frame, found by the real position of a button, a label or a component, so a
 * hotspot is never measured by eye. Run: {@code mvn test -Dtest=ScenarioShotsV3 -Dscenario.shots.v3=true}; the output
 * folder is {@code tools/interactive-scenarios/shots/v3} (override with {@code -Dscenario.shots.dir=…}).
 */
class ScenarioShotsV3 {
    private static final File OUT = new File(System.getProperty("scenario.shots.dir", "tools/interactive-scenarios/shots/v3"));
    private final Map<String, double[]> hotspots = new LinkedHashMap<>();

    @Test
    void render() throws Exception {
        Assumptions.assumeTrue(Boolean.getBoolean("scenario.shots.v3"), "-Dscenario.shots.v3=true");
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "no display");
        System.setProperty("user.home", "C:\\Users\\Demo"); // the default folders on a picture show a neutral name
        OUT.mkdirs();
        File tmp = new File(OUT, "ws");
        deleteRec(tmp); // a fresh demo workspace every run
        tmp.mkdirs();
        MainFrame[] frame = new MainFrame[1];
        SettingsManager[] settings = new SettingsManager[1];
        SwingUtilities.invokeAndWait(() -> {
            // the look of the application as a user sees it: the dark FlatLaf style and the palette of the app
            try {
                var style = LafStyle.byId(null);
                javax.swing.UIManager.setLookAndFeel(style.createLaf());
                Palette.applyTheme(style.isDark());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            AppModel model = new AppModel(new WorkspaceStore(new File(tmp, "ws.json")));
            new com.vjstb.ledscheme.ScenarioShotSpike().buildSampleWorkspace(model);
            settings[0] = new SettingsManager(new SettingsStore(new File(tmp, "settings.json")));
            settingsRef = settings[0];
            this.model = model;
            frame[0] = new MainFrame(model, settings[0]);
            frame[0].setSize(1500, 920);
            frame[0].setLocation(40, 30);
            frame[0].setVisible(true);
        });
        Thread.sleep(1200);

        for (FrameJob job : jobs(frame[0], settings[0])) {
            System.out.println("FRAME START " + job.name);
            try {
                job.run();
            } catch (Throwable t) {
                System.out.println("FRAME SKIPPED " + job.name + ": " + t + (t.getCause() != null ? " / " + t.getCause() : "") + (t.getCause() != null && t.getCause().getCause() != null ? " / " + t.getCause().getCause() : ""));
            }
        }
        SwingUtilities.invokeAndWait(() -> frame[0].dispose());
        writeHotspots();
    }

    // ---- the frames ----------------------------------------------------------------------------------------

    private AppModel model;
    private SettingsManager settingsRef;

    private java.util.List<FrameJob> jobs(MainFrame f, SettingsManager settings) {
        java.util.List<FrameJob> jobs = new java.util.ArrayList<>();
        jobs.add(new FrameJob("dump") {
            void run() throws Exception {
                if (!Boolean.getBoolean("scenario.dump")) return;
                for (String stage : new String[] {"Сетап", "Питание", "Сигнал", "Генерация масок", "3D-сцена", "Библиотеки"}) {
                    click(f.getContentPane(), stage);
                    Thread.sleep(500);
                    onEdt(() -> {
                        StringBuilder sb = new StringBuilder("DUMP " + stage + ": ");
                        collect(f.getContentPane(), sb);
                        System.out.println(sb);
                    });
                }
            }
        });
        jobs.add(new FrameJob("output") {
            void run() throws Exception {
                click(f.getContentPane(), "Вывод");
                Thread.sleep(500);
                onEdt(() -> {
                    Container cp = f.getContentPane();
                    button("folder", cp, "Выбрать папку");
                    button("settings", cp, "Параметры экспорта");
                    button("package", cp, "Сформировать пакет документации проекта (отмеченное галочками)");
                    label("parts", cp, "Состав вывода");
                    button("export", cp, "Экспортировать");
                    label("rowSpec", cp, "Спецификация оборудования");
                    label("rowPower", cp, "Питание");
                    label("rowScreens", cp, "Экраны");
                    label("colInclude", cp, "В общий вывод");
                });
                shootContent("output", f);
            }
        });
        for (String[] section : new String[][] {{"general", "settings-general"}, {"scheme", "settings-scheme"},
                {"wiring", "settings-wiring"}, {"modular", "settings-modular"}, {"export", "settings-export"},
                {"server", "settings-server"}, {"look", "settings-look"}}) {
            jobs.add(new FrameJob(section[1]) {
                void run() throws Exception {
                    onEdt(() -> {
                        var dialog = new SettingsDialog(f, settings);
                        dialog.setModalityType(java.awt.Dialog.ModalityType.MODELESS);
                        dialog.setSize(980, 700);
                        dialog.setLocation(-12000, -12000); // laid out like a shown window, but out of the user's sight
                        dialog.setVisible(true);
                        dialog.showSection(section[0]);
                        dialog.validate();
                        Container cp = dialog.getContentPane();
                        labelRow("socket", cp, "Линия цепляется за разъём");
                        labelRow("entry", cp, "Вход связей в блоки экранов");
                        labelRow("logo", cp, "Логотип для масок");
                        Component sectionList = find(cp, x -> x instanceof javax.swing.JList);
                        if (sectionList != null) rect("sections", cp, sectionList);
                        Component searchField = find(cp, x -> x instanceof javax.swing.JTextField);
                        if (searchField != null) rect("search", cp, searchField);
                        shootNow(section[1], cp);
                        dialog.dispose();
                    });
                }
            });
        }
        for (String menu : new String[] {"Настройки", "База данных", "Инструменты", "Персонализация", "О программе"}) {
            jobs.add(new FrameJob("menu-" + menu) {
                void run() throws Exception {
                    onEdt(() -> {
                        JMenuBar bar = f.getJMenuBar();
                        JMenu m = null;
                        for (int i = 0; i < bar.getMenuCount(); i++) {
                            if (bar.getMenu(i) != null && menu.equals(bar.getMenu(i).getText())) m = bar.getMenu(i);
                        }
                        if (m == null) throw new IllegalStateException("no menu " + menu);
                        // the list of a menu is a window of its own and is not part of the frame; it is drawn here under
                        // its menu, exactly as it lays out (nothing is opened on the screen)
                        javax.swing.JPopupMenu popup = m.getPopupMenu();
                        popup.setSize(popup.getPreferredSize());
                        layoutAll(popup);
                        Point at = SwingUtilities.convertPoint(m.getParent(), m.getLocation(), f.getRootPane());
                        at.y += m.getHeight();
                        BufferedImage img = new BufferedImage(f.getRootPane().getWidth(), f.getRootPane().getHeight(), BufferedImage.TYPE_INT_RGB);
                        Graphics2D g = img.createGraphics();
                        f.getRootPane().printAll(g);
                        Graphics2D pg = (Graphics2D) g.create(at.x, at.y, popup.getWidth(), popup.getHeight());
                        popup.printAll(pg);
                        pg.dispose();
                        g.setColor(new java.awt.Color(0x3d6fb5));
                        g.drawRect(at.x, at.y, popup.getWidth() - 1, popup.getHeight() - 1);
                        g.dispose();
                        try {
                            ImageIO.write(img, "png", new File(OUT, "menu-" + menu + ".png"));
                        } catch (java.io.IOException e) {
                            throw new RuntimeException(e);
                        }
                        for (Component item : popup.getComponents()) {
                            if (item instanceof javax.swing.JMenuItem mi && mi.getText() != null) {
                                hotspots.put("menu-" + menu + "/" + strip(mi.getText()).replace("…", ""), new double[] {
                                        (at.x + item.getX() + 2.0) / img.getWidth(), (at.y + item.getY() + 1.0) / img.getHeight(),
                                        (item.getWidth() - 4.0) / img.getWidth(), (item.getHeight() - 2.0) / img.getHeight()});
                            }
                        }
                        Point mp = SwingUtilities.convertPoint(m.getParent(), m.getLocation(), f.getRootPane());
                        hotspots.put("menu-" + menu + "/menu", new double[] {(double) mp.x / img.getWidth(), (double) mp.y / img.getHeight(),
                                (double) m.getWidth() / img.getWidth(), (double) m.getHeight() / img.getHeight()});
                    });
                }
            });
        }
        jobs.add(new FrameJob("modules") {
            void run() throws Exception {
                onEdt(() -> {
                    var dialog = new ModulesDialog(f);
                    dialog.setModalityType(java.awt.Dialog.ModalityType.MODELESS);
                    dialog.setLocation(-12000, -12000);
                    dialog.setVisible(true);
                    dialog.setSize(980, 720);
                    dialog.validate();
                    // the path of the user's own ffmpeg must not reach a picture
                    Component found = find(dialog.getContentPane(), x -> x instanceof JLabel l && l.getText() != null && l.getText().startsWith("ffmpeg найден"));
                    if (found instanceof JLabel l) l.setText("ffmpeg найден: C:/Users/Demo/AppData/Local/AVE_ToolBox/ffmpeg/bin");
                    dialog.validate();
                    Container cp = dialog.getContentPane();
                    label("ffmpeg", cp, "ffmpeg для видео");
                    label("groups", cp, "Этапы и расчёты");
                    button("save", cp, "Сохранить");
                    shootNow("modules", cp);
                    dialog.dispose();
                });
            }
        });
        jobs.add(new FrameJob("palette") {
            void run() throws Exception {
                onEdt(() -> {
                    try {
                        var field = MainFrame.class.getDeclaredField("palette");
                        field.setAccessible(true);
                        Object palette = field.get(f);
                        var open = palette.getClass().getDeclaredMethod("open");
                        open.setAccessible(true);
                        open.invoke(palette);
                        var dialogField = palette.getClass().getDeclaredField("dialog");
                        dialogField.setAccessible(true);
                        javax.swing.JDialog dialog = (javax.swing.JDialog) dialogField.get(palette);
                        dialog.validate();
                        Container cp = dialog.getContentPane();
                        Component input = find(cp, x -> x instanceof javax.swing.JTextField);
                        if (input != null) rect("input", cp, input);
                        Component list = find(cp, x -> x instanceof javax.swing.JScrollPane);
                        if (list != null) rect("list", cp, list);
                        shootNow("palette", cp);
                        dialog.setVisible(false);
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                });
            }
        });
        jobs.add(new FrameJob("planner") {
            void run() throws Exception {
                onEdt(() -> ControlRoomPlannerDialog.showWindow(f, model, settingsRef));
                Thread.sleep(900);
                onEdt(() -> {
                    for (java.awt.Window w : java.awt.Window.getWindows()) {
                        if (w instanceof ControlRoomPlannerDialog d && d.isShowing()) {
                            d.validate();
                            Container pc = d.getContentPane();
                            buttonLike("new", pc, "Новая");
                            buttonLike("library", pc, "Библиотека");
                            buttonLike("spec", pc, "Спецификация");
                            buttonLike("towers", pc, "Стойки и башни");
                            buttonLike("plan", pc, "План");
                            buttonLike("size", pc, "Размер зоны");
                            shootNow("planner", pc);
                            d.dispose();
                        }
                    }
                });
            }
        });
        jobs.add(new FrameJob("planner-layout") {
            void run() throws Exception {
                onEdt(() -> {
                    var layout = model.addControlRoomLayout("FOH центр");
                    layout.setRoomWidthCm(600);
                    layout.setRoomDepthCm(400);
                    model.controlRoomLayoutEdited();
                    ControlRoomPlannerDialog.showWindow(f, model, settingsRef);
                });
                Thread.sleep(900);
                onEdt(() -> {
                    for (java.awt.Window w : java.awt.Window.getWindows()) {
                        if (w instanceof ControlRoomPlannerDialog d && d.isShowing()) {
                            d.validate();
                            Container cp = d.getContentPane();
                            buttonLike("towers", cp, "Стойки и башни");
                            buttonLike("plan", cp, "План");
                            buttonLike("front", cp, "Спереди");
                            buttonLike("top", cp, "Сверху");
                            buttonLike("library", cp, "Библиотека");
                            buttonLike("spec", cp, "Спецификация");
                            buttonLike("add", cp, "Добавить");
                            buttonLike("new", cp, "Новая");
                            shootNow("planner-layout", cp);
                            d.dispose();
                        }
                    }
                });
            }
        });
        jobs.add(new FrameJob("schema-signal") {
            void run() throws Exception {
                click(f.getContentPane(), "Сигнал");
                Thread.sleep(300);
                click(f.getContentPane(), "Общая схема сигнала");
                Thread.sleep(500);
                onEdt(() -> {
                    Container cp = f.getContentPane();
                    buttonLike("yed", cp, "Импорт .graphml");
                    buttonLike("arrange", cp, "Расставить блоки");
                    buttonLike("fit", cp, "Подогнать блоки");
                    buttonLike("font", cp, "Шрифт схемы");
                    buttonLike("clear", cp, "Очистить схему");
                    buttonLike("connect", cp, "Соединение");
                    buttonLike("addNode", cp, "Добавить узел");
                });
                shootContent("schema-signal", f);
            }
        });
        jobs.add(new FrameJob("stage-setup") {
            void run() throws Exception {
                click(f.getContentPane(), "Сетап");
                Thread.sleep(500);
                onEdt(() -> {
                    Container cp = f.getContentPane();
                    buttonLike("addScreen", cp, "+ Добавить экран");
                    buttonLike("addSurface", cp, "+ Поверхность");
                    buttonLike("params", cp, "Параметры экрана");
                    buttonLike("rigging", cp, "Подвес");
                });
                shootContent("stage-setup", f);
            }
        });
        jobs.add(new FrameJob("stage-3d") {
            void run() throws Exception {
                click(f.getContentPane(), "3D-сцена");
                Thread.sleep(900);
                onEdt(() -> {
                    Container cp = f.getContentPane();
                    buttonLike("addLayer", cp, "+ Слой");
                    buttonLike("loop", cp, "Зациклить");
                    buttonLike("layerProps", cp, "Свойства слоя");
                    buttonLike("mask", cp, "Маска сверху");
                    buttonLike("content", cp, "Контент слоёв");
                    buttonLike("labels", cp, "Подписи экранов");
                    buttonLike("mappings", cp, "Маппинги");
                    buttonLike("saveView", cp, "Сохранить ракурс");
                    buttonLike("fitAll", cp, "Показать всё");
                    buttonLike("render", cp, "Рендер текущего вида");
                    buttonLike("allViews", cp, "Все ракурсы");
                    buttonLike("newLayout", cp, "+");
                });
                shootContent("stage-3d", f);
            }
        });
        jobs.add(new FrameJob("modular") {
            void run() throws Exception {
                onEdt(() -> {
                    var mt = new com.vjstb.ledscheme.model.CabinetType();
                    mt.setName("Модуль 250×250");
                    mt.setWidthMm(250);
                    mt.setHeightMm(250);
                    mt.setResolutionWidth(96);
                    mt.setResolutionHeight(96);
                    mt.setPowerConsumptionW(40);
                    mt.setWeightKg(1.2);
                    mt.setReceiverCardSeparate(true);
                    model.addCabinetType(mt);
                    var card = new com.vjstb.ledscheme.model.ReceiverCardType();
                    card.setName("Novastar A8s-N");
                    card.setModuleOutputs(8);
                    model.addReceiverCardType(card);
                    var psu = new com.vjstb.ledscheme.model.PowerSupplyType();
                    psu.setName("БП 200 Вт");
                    psu.setOutputs(4);
                    psu.setRatedPowerW(200.0);
                    model.addPowerSupplyType(psu);
                    var s = model.addScreen("Модульный экран", mt.getId(), 4, 8, 0, 20);
                    model.selectScreen(s);
                    var all = new com.vjstb.ledscheme.model.GridRect(0, 0, 3, 7);
                    model.assignReceiverCardsAuto(all, card.getId(), 4, 2);
                    model.assignPowerSuppliesAuto(all, psu.getId());
                });
                Thread.sleep(500);
                click(f.getContentPane(), "Сигнал");
                Thread.sleep(400);
                if (Boolean.getBoolean("scenario.dump")) {
                    onEdt(() -> {
                        StringBuilder sb = new StringBuilder("DUMP modular-signal: ");
                        collect(f.getContentPane(), sb);
                        System.out.println(sb);
                    });
                }
                click(f.getContentPane(), "Приёмные карты");
                Thread.sleep(600);
                onEdt(() -> {
                    Container cp = f.getContentPane();
                    buttonLike("cards", cp, "Приёмные карты");
                    buttonLike("hookup", cp, "Расключение экрана");
                    buttonLike("auto", cp, "Автоматически");
                    buttonLike("manual", cp, "Вручную");
                    buttonLike("remove", cp, "Снять карту");
                });
                shootContent("modular-cards", f);
                click(f.getContentPane(), "Питание");
                Thread.sleep(400);
                click(f.getContentPane(), "Блоки питания");
                Thread.sleep(600);
                onEdt(() -> {
                    Container cp = f.getContentPane();
                    buttonLike("psu", cp, "Блоки питания");
                    buttonLike("auto", cp, "Автоматически");
                    buttonLike("manual", cp, "Вручную");
                });
                shootContent("modular-psu", f);
            }
        });
        return jobs;
    }

    // ---- helpers ---------------------------------------------------------------------------------------------

    private abstract static class FrameJob {
        final String name;

        FrameJob(String name) {
            this.name = name;
        }

        abstract void run() throws Exception;
    }

    private static void collect(Container c, StringBuilder sb) {
        for (Component x : c.getComponents()) {
            if (x instanceof AbstractButton ab && ab.isShowing() && !strip(ab.getText()).isEmpty()) sb.append('[').append(strip(ab.getText())).append("] ");
            if (x instanceof JLabel l && l.isShowing() && l.getText() != null && !strip(l.getText()).isEmpty()) sb.append('{').append(strip(l.getText())).append("} ");
            if (x instanceof Container inner) collect(inner, sb);
        }
    }

    private static void layoutAll(Container c) {
        c.doLayout();
        for (Component child : c.getComponents()) {
            if (child instanceof Container inner) layoutAll(inner);
        }
    }

    private static void onEdt(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    private static void click(Container root, String text) throws Exception {
        onEdt(() -> {
            AbstractButton b = findButton(root, text);
            if (b != null) b.doClick();
        });
    }

    private static void hideGl(Container c, java.util.List<Component> out) {
        for (Component x : c.getComponents()) {
            if (x instanceof com.jogamp.opengl.awt.GLJPanel) {
                if (x.isVisible()) {
                    x.setVisible(false);
                    out.add(x);
                }
            } else if (x instanceof Container inner) {
                hideGl(inner, out);
            }
        }
    }

    private void shootContent(String name, MainFrame f) throws Exception {
        onEdt(() -> shootNow(name, f.getContentPane()));
    }

    private void shootNow(String name, Container root) {
        try {
            BufferedImage img = new BufferedImage(Math.max(1, root.getWidth()), Math.max(1, root.getHeight()), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            // the GL view cannot be printed offscreen: it is left out (a flat panel stays in its place)
            java.util.List<Component> gl = new java.util.ArrayList<>();
            hideGl(root, gl);
            root.printAll(g);
            for (Component c : gl) c.setVisible(true);
            g.dispose();
            ImageIO.write(img, "png", new File(OUT, name + ".png"));
            // the hotspots of this frame were measured against `root`; remember its size to turn them into fractions
            for (Map.Entry<String, double[]> e : pending.entrySet()) {
                double[] r = e.getValue();
                hotspots.put(name + "/" + e.getKey(), new double[] {r[0] / root.getWidth(), r[1] / root.getHeight(), r[2] / root.getWidth(), r[3] / root.getHeight()});
            }
            pending.clear();
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    /** Rectangles in pixels of the frame being prepared; shootNow turns them into fractions under "<frame>/<key>". */
    private final Map<String, double[]> pending = new LinkedHashMap<>();

    private void button(String key, Container root, String text) {
        AbstractButton b = findButton(root, text);
        if (b != null && b.isShowing()) rect(key, root, b);
    }

    private void buttonLike(String key, Container root, String part) {
        Component c = find(root, x -> x instanceof AbstractButton ab && ab.isShowing() && strip(ab.getText()).startsWith(part));
        if (c != null) rect(key, root, c);
    }

    private void label(String key, Container root, String text) {
        Component c = find(root, x -> x instanceof JLabel l && l.getText() != null && l.getText().replaceAll("<[^>]+>", "").trim().startsWith(text));
        if (c != null) rect(key, root, c);
    }

    /** The whole row of a setting: the panel that holds the label. */
    private void labelRow(String key, Container root, String text) {
        Component c = find(root, x -> x instanceof JLabel l && l.getText() != null && strip(l.getText()).startsWith(text));
        if (c != null) rect(key, root, c.getParent() != null && c.getParent() != root ? c.getParent() : c);
    }

    private void rect(String key, Container root, Component c) {
        Point p = SwingUtilities.convertPoint(c.getParent(), c.getLocation(), root);
        double padX = c.getWidth() * 0.04, padY = c.getHeight() * 0.08;
        pending.put(key, new double[] {p.x + padX, p.y + padY, c.getWidth() - 2 * padX, c.getHeight() - 2 * padY});
    }

    private static AbstractButton findButton(Container root, String text) {
        Component c = find(root, x -> x instanceof AbstractButton ab && text.equals(strip(ab.getText())));
        return (AbstractButton) c;
    }

    private static Component find(Container root, java.util.function.Predicate<Component> test) {
        for (Component c : root.getComponents()) {
            if (test.test(c)) return c;
            if (c instanceof Container inner) {
                Component found = find(inner, test);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String strip(String s) {
        return s == null ? "" : s.replaceAll("<[^>]+>", "").trim();
    }

    private void writeHotspots() throws Exception {
        try (FileWriter w = new FileWriter(new File(OUT, "hotspots.json"))) {
            w.write("{\n");
            int i = 0;
            for (Map.Entry<String, double[]> e : hotspots.entrySet()) {
                double[] r = e.getValue();
                w.write(String.format(java.util.Locale.ROOT, "  \"%s\": [%.5f, %.5f, %.5f, %.5f]%s%n", e.getKey(), r[0], r[1], r[2], r[3],
                        ++i < hotspots.size() ? "," : ""));
            }
            w.write("}\n");
        }
        System.out.println("FRAMES + hotspots.json WRITTEN TO " + OUT.getAbsolutePath());
    }

    private static void deleteRec(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRec(k);
        f.delete();
    }
}
