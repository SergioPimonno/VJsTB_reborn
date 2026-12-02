package com.vjstb.ledscheme.edidui;

import com.vjstb.ledscheme.deviceedid.EdidReader;
import java.awt.Component;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static com.vjstb.ledscheme.edidui.EdidPanelTest.*;
import static com.vjstb.ledscheme.edidui.EdidTemplateStore.*;
import static org.junit.jupiter.api.Assertions.*;

class EdidLibraryPanelTest {
    @TempDir Path temp;
    final List<EdidPanel> panels = new ArrayList<>();
    EdidPanel panel(Dialogs dialogs) throws Exception {
        var panel = edt(() -> new EdidPanel(Locale.ENGLISH, null, temp.resolve("library"), dialogs)); panels.add(panel); return panel;
    }
    Path fixture() throws Exception {
        Path file = temp.resolve("input.hex"); try (var stream = getClass().getResourceAsStream("/synthetic-1080p60.hex")) { Files.copy(stream, file); } return file;
    }
    void load(EdidPanel panel) throws Exception { Path file = fixture(); edt(() -> { panel.load(file); return null; }); settle(panel); }
    void settle(EdidPanel panel) throws Exception { await(() -> edt(() -> !panel.busy())); }
    static void selectLibrary(EdidPanel panel) {
        var library = find(panel, "library"); ((JTabbedPane) library.getParent()).setSelectedComponent(library);
    }
    Path portable() throws Exception {
        var author = new EdidTemplateStore(temp.resolve("author")); var document = EdidReader.readHex(Files.readString(fixture()));
        var item = author.save(EdidTemplateStoreTest.metadata(), document); Path file = temp.resolve("portable" + EXTENSION); author.exportFile(item.id(), file); return file;
    }
    @AfterEach void close() throws Exception { edt(() -> { panels.forEach(EdidPanel::close); return null; }); await(() -> workers() == 0); }
    @Test void constructionAndOpeningEmptyLibraryCreateNoDirectory() throws Exception {
        var panel = panel(new Dialogs(null, null, null)); assertFalse(Files.exists(temp.resolve("library"))); assertEquals(0, workers());
        edt(() -> { assertFalse(find(panel, "templateSave").isEnabled()); selectLibrary(panel); assertTrue(panel.busy()); return null; }); settle(panel);
        assertFalse(Files.exists(temp.resolve("library"))); assertTrue(edt(panel::statusText).contains("Local templates: 0"));
    }
    @Test void actualButtonsSaveOpenAndExportUsingOneParentWorker() throws Exception {
        var dialogs = new Dialogs(EdidTemplateStoreTest.metadata(), null, temp.resolve("copy" + EXTENSION)); var panel = panel(dialogs); load(panel);
        byte[] before = edt(() -> panel.document().bytes()); edt(() -> { selectLibrary(panel); return null; }); settle(panel);
        edt(() -> { mouse(panel, "templateSave"); assertTrue(panel.busy()); assertFalse(find(panel, "open").isEnabled()); assertFalse(find(panel, "templateRefresh").isEnabled()); return null; }); settle(panel);
        edt(() -> {
            assertEquals(1, ((JTable) find(panel, "templateTable")).getRowCount());
            assertTrue(((JTextArea) find(panel, "templateDetails")).getText().contains("Synthetic"));
            mouse(panel, "clear"); assertNull(panel.document()); selectLibrary(panel); mouse(panel, "templateOpen"); return null;
        }); settle(panel);
        assertArrayEquals(before, edt(() -> panel.document().bytes()));
        edt(() -> { selectLibrary(panel); mouse(panel, "templateExport"); return null; }); settle(panel);
        assertArrayEquals(before, readFile(dialogs.output()).document().bytes());
        assertEquals(Claim.UNVERIFIED, readFile(dialogs.output()).metadata().claim());
    }
    @Test void importedTemplateCanBeOpenedAndDuplicateIsNotReplaced() throws Exception {
        Path file = portable(); var panel = panel(new Dialogs(null, file, null));
        edt(() -> { mouse(panel, "templateImport"); return null; }); settle(panel);
        edt(() -> { assertEquals(1, ((JTable) find(panel, "templateTable")).getRowCount()); mouse(panel, "templateOpen"); return null; }); settle(panel);
        assertNotNull(edt(panel::document));
        edt(() -> { mouse(panel, "templateImport"); return null; }); settle(panel);
        assertTrue(edt(panel::statusText).contains("already exists")); assertEquals(1, new EdidTemplateStore(temp.resolve("library")).list().entries().size());
    }
    @Test void cancelledMetadataDoesNotWriteOrStartWorker() throws Exception {
        var panel = panel(new Dialogs(null, null, null)); load(panel);
        edt(() -> { mouse(panel, "templateSave"); assertFalse(panel.busy()); return null; });
        assertFalse(Files.exists(temp.resolve("library"))); assertEquals(0, workers());
    }
    @Test void badImportUsesTemplateErrorAndRetainsDocument() throws Exception {
        Path invalid = temp.resolve("invalid" + EXTENSION); Files.writeString(invalid, "{}");
        var panel = panel(new Dialogs(null, invalid, null)); load(panel); byte[] before = edt(() -> panel.document().bytes());
        edt(() -> { mouse(panel, "templateImport"); return null; }); settle(panel);
        assertArrayEquals(before, edt(() -> panel.document().bytes())); assertTrue(edt(panel::statusText).contains("template is invalid"));
    }
    @Test void corruptCatalogEntriesAreVisibleWithoutErasingThem() throws Exception {
        Path root = Files.createDirectories(temp.resolve("library")); Path bad = root.resolve("broken" + EXTENSION); Files.writeString(bad, "{}");
        var panel = panel(new Dialogs(null, null, null)); edt(() -> { selectLibrary(panel); return null; }); settle(panel);
        edt(() -> { assertTrue(((JTextArea) find(panel, "templateDetails")).getText().contains("Problem file broken"));
            assertFalse(find(panel, "templateOpen").isEnabled()); return null; }); assertEquals("{}", Files.readString(bad));
    }
    @Test void sortedSelectionUsesCorrectTemplateIdentity() throws Exception {
        Path file = portable(); var original = readFile(file); var store = new EdidTemplateStore(temp.resolve("library")); store.importFile(file);
        var m = original.metadata(); store.save(new Metadata("AAA", m.scope(), m.ownerLabel(), m.manufacturer(), "Other model", m.port(), m.mode(), m.deviceVersion(), m.origin(), m.source(), m.claim(), m.evidence()), original.document());
        var panel = panel(new Dialogs(null, null, temp.resolve("sorted" + EXTENSION))); edt(() -> { selectLibrary(panel); return null; }); settle(panel);
        edt(() -> { JTable table = (JTable) find(panel, "templateTable"); table.getRowSorter().toggleSortOrder(0); table.setRowSelectionInterval(0, 0); mouse(panel, "templateExport"); return null; }); settle(panel);
        assertEquals("AAA", readFile(temp.resolve("sorted" + EXTENSION)).metadata().title());
    }
    @Test void provenanceFormDefaultsToUnknownAndRequiresEvidenceForClaims() throws Exception {
        Path file = fixture(); var document = EdidReader.readHex(Files.readString(file)); var panel = panel(new Dialogs(null, null, null));
        edt(() -> {
            var form = new TemplateForm(panel, document); var value = form.value();
            assertEquals(Origin.UNKNOWN, value.origin()); assertEquals(Claim.UNVERIFIED, value.claim()); assertEquals(Scope.PERSONAL, value.scope());
            ((JComboBox<?>) find(form, "templateClaim")).setSelectedItem(Claim.VERIFIED_HARDWARE);
            assertThrows(IllegalArgumentException.class, form::value); return null;
        });
    }
    private record Dialogs(Metadata details, Path input, Path output) implements EdidLibraryPanel.Dialogs {
        public Metadata metadata(Component owner, EdidReader.Document document) { assertTrue(SwingUtilities.isEventDispatchThread()); return details; }
        public Path importFile(Component owner) { return input; }
        public Path exportFile(Component owner, String id) { return output; }
    }
}
