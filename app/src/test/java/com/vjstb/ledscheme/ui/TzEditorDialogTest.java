package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.service.tz.SceneTzDataSource;
import com.vjstb.ledscheme.service.tz.TzDocument;
import com.vjstb.ledscheme.service.tz.TzDocumentBuilder;
import com.vjstb.ledscheme.service.tz.TzHtmlPreview;
import com.vjstb.ledscheme.model.TzTemplate;
import com.vjstb.ledscheme.service.tz.TzTemplateStore;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Редактор ТЗ на контент: хранилище шаблонов переживает перезапуск и не падает на битом файле, боевой источник данных
 * берёт из сцены экраны/плоскости/канвасы (таблицы ТЗ совпадают с тем, что видит инженер), HTML-превью строится, а окно
 * открывается на реальной модели (в headless тест окна пропускается, как остальные GUI-«дымовые»).
 */
class TzEditorDialogTest {

    @Test
    void templateStoreRoundTripsAndFallsBackOnBrokenFile(@TempDir Path dir) throws Exception {
        File f = dir.resolve("tz-templates.json").toFile();
        TzTemplateStore store = new TzTemplateStore(f);
        assertEquals(1, store.load().size(), "файла нет — встроенный шаблон");
        TzTemplate t = TzTemplate.defaultTemplate();
        t.setName("Мой шаблон");
        t.getVariables().put("fps", "50");
        store.save(List.of(t));
        TzTemplate back = new TzTemplateStore(f).load().get(0);
        assertEquals("Мой шаблон", back.getName());
        assertEquals("50", back.getVariables().get("fps"));
        Files.writeString(f.toPath(), "{не json");
        assertEquals("ТЗ на видеоконтент (как ХХС)", store.load().get(0).getName(), "битый файл — встроенный шаблон");
    }

    @Test
    void moduleFlagIsRegistered() {
        assertTrue(Modules.optional().stream().anyMatch(i -> i.id().equals(Modules.CONTENT_TZ)));
    }

    @Test
    void sceneDataSourceFeedsTablesAndPreview(@TempDir Path dir) throws Exception {
        AppModel m = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        m.selectProject(m.addProject("ХХС"));
        m.selectScene(m.addScene("Сцена"));
        m.addProjectionSurface("roof");
        SceneTzDataSource data = new SceneTzDataSource(m, m.getCurrentScene(), null);
        TzDocument doc = TzDocumentBuilder.build(TzTemplate.defaultTemplate(), data);
        TzDocument.Table surfaces = doc.elements().stream().filter(e -> e instanceof TzDocument.Table)
                .map(e -> (TzDocument.Table) e).filter(t -> "Проекция".equals(t.caption())).findFirst().orElseThrow();
        assertEquals("roof", surfaces.rows().get(0).get(1));
        assertEquals("ХХС", data.builtinVariables().get("project"));
        File img = Files.createTempDirectory(dir, "img").toFile();
        String html = TzHtmlPreview.toHtml(doc, img);
        assertTrue(html.contains("Техническое задание на производство видеоконтента"));
        assertTrue(html.contains("<table"));
        assertFalse(html.contains("{codec}"), "переменные подставлены");
    }

    @Test
    void teamTemplatesArriveBySyncUpdateAndDisappearOnDeletion(@TempDir Path dir) throws Exception {
        AppModel m = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        String payload = "{\"name\":\"ТЗ команды\",\"fontName\":\"Arial\",\"accentColor\":\"112233\","
                + "\"variables\":{\"fps\":\"50\"},\"blocks\":[{\"type\":\"HEADING\",\"title\":\"ТЗ\",\"level\":1}],"
                + "\"поле-из-будущего\":1}";
        var dto = new com.vjstb.ledscheme.sync.LibrarySyncClient.LibraryItemDto("srv-tz", "TZ_TEMPLATE", "ТЗ команды",
                payload, 1, false);
        m.applyLibrarySyncItems(List.of(dto));
        var shared = m.getWorkspace().getLibrary().getSharedTzTemplates();
        assertEquals(1, shared.size());
        assertEquals("srv-tz", shared.get(0).getId(), "id берётся с сервера, не из payload");
        assertEquals("50", shared.get(0).getVariables().get("fps"));
        assertEquals(1, shared.get(0).getBlocks().size());
        m.applyLibrarySyncItems(List.of(new com.vjstb.ledscheme.sync.LibrarySyncClient.LibraryItemDto("srv-tz",
                "TZ_TEMPLATE", "ТЗ команды", payload.replace("\"50\"", "\"60\""), 2, false)));
        assertEquals(1, m.getWorkspace().getLibrary().getSharedTzTemplates().size(), "обновление, а не дубликат");
        assertEquals("60", m.getWorkspace().getLibrary().getSharedTzTemplates().get(0).getVariables().get("fps"));
        m.applyLibrarySyncItems(List.of(new com.vjstb.ledscheme.sync.LibrarySyncClient.LibraryItemDto("srv-tz",
                "TZ_TEMPLATE", "ТЗ команды", "{}", 3, true)));
        assertTrue(m.getWorkspace().getLibrary().getSharedTzTemplates().isEmpty());
    }

    @Test
    void dialogShowsTeamTemplatesReadOnly(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        System.setProperty("ave.data", dir.toString());
        try {
            AppModel m = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
            m.applyLibrarySyncItems(List.of(new com.vjstb.ledscheme.sync.LibrarySyncClient.LibraryItemDto("srv-tz",
                    "TZ_TEMPLATE", "ТЗ команды", "{\"name\":\"ТЗ команды\",\"blocks\":[{\"type\":\"TEXT\",\"text\":\"a\"}]}",
                    1, false)));
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                TzEditorDialog d = new TzEditorDialog(null, m, null);
                javax.swing.JComboBox<?> combo = findCombo(d);
                assertEquals(2, combo.getItemCount(), "личный по умолчанию и шаблон команды");
                combo.setSelectedIndex(1); // шаблон команды
                for (java.awt.Component c : allButtons(d)) {
                    if (c instanceof javax.swing.JButton b && (b.getText().equals("Удалить") || b.getText().equals("Переименовать")
                            || b.getText().equals("Предложить команде"))) {
                        assertFalse(b.isEnabled(), b.getText() + " недоступно для шаблона команды");
                    }
                    if (c instanceof javax.swing.JButton b && b.getText().equals("Копия")) {
                        assertTrue(b.isEnabled());
                    }
                    if (c instanceof javax.swing.JButton b && "tz.chooseLogo".equals(b.getName())) {
                        assertFalse(b.isEnabled(), "A team template's logo is read-only");
                    }
                }
                d.dispose();
            });
        } finally {
            System.clearProperty("ave.data");
        }
    }

    private static javax.swing.JComboBox<?> findCombo(java.awt.Container root) {
        for (java.awt.Component c : allComponents(root)) {
            if (c instanceof javax.swing.JComboBox<?> cb && cb.getItemCount() > 0 && cb.getItemAt(0) instanceof com.vjstb.ledscheme.model.TzTemplate) {
                return cb;
            }
        }
        throw new AssertionError("нет списка шаблонов");
    }

    private static List<java.awt.Component> allButtons(java.awt.Container root) {
        return allComponents(root);
    }

    private static List<java.awt.Component> allComponents(java.awt.Container root) {
        List<java.awt.Component> out = new java.util.ArrayList<>();
        for (java.awt.Component c : root.getComponents()) {
            out.add(c);
            if (c instanceof java.awt.Container cont) {
                out.addAll(allComponents(cont));
            }
        }
        if (root instanceof javax.swing.JDialog d) {
            out.addAll(allComponents(d.getContentPane()));
        }
        return out;
    }

    @Test
    void dialogBuildsOnRealModel(@TempDir Path dir) throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        System.setProperty("ave.data", dir.toString());
        try {
            AppModel m = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
            m.selectProject(m.addProject("P"));
            m.selectScene(m.addScene("S"));
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                TzEditorDialog d = new TzEditorDialog(null, m, null);
                d.setVisible(false);
                d.dispose();
            });
        } finally {
            System.clearProperty("ave.data");
        }
    }
}
