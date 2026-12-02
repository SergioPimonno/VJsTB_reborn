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
import static com.vjstb.ledscheme.edidui.EdidLibraryPanelTest.selectLibrary;
import static com.vjstb.ledscheme.edidui.EdidTemplateStore.*;
import static org.junit.jupiter.api.Assertions.*;

/** Proves explicit two-library transfer preserves provenance and never publishes personal templates implicitly. */
class EdidSharedLibraryTest {
    @TempDir Path temp;
    final List<EdidPanel> panels=new ArrayList<>();
    EdidReader.Document document() throws Exception {
        try(var in=getClass().getResourceAsStream("/synthetic-1080p60.hex")) { return EdidReader.readHex(new String(in.readAllBytes(),java.nio.charset.StandardCharsets.US_ASCII)); }
    }
    Metadata metadata(Scope scope) { var m=EdidTemplateStoreTest.metadata();
        return new Metadata(m.title(),scope,m.ownerLabel(),m.manufacturer(),m.model(),m.port(),m.mode(),m.deviceVersion(),m.origin(),m.source(),m.claim(),m.evidence()); }
    EdidPanel panel(Path personal,Path shared) throws Exception {
        var panel=edt(() -> new EdidPanel(Locale.ENGLISH,null,personal,new Dialogs(shared))); panels.add(panel);
        edt(() -> {selectLibrary(panel);return null;});settle(panel);return panel;
    }
    void settle(EdidPanel panel) throws Exception { await(() -> edt(() -> !panel.busy())); }
    void shared(EdidPanel panel) throws Exception {edt(() -> {mouse(panel,"templateChooseShared");return null;});settle(panel);}
    void source(EdidPanel panel,int index) throws Exception {edt(() -> {((JComboBox<?>)find(panel,"templateLocation")).setSelectedIndex(index);return null;});settle(panel);}
    void select(EdidPanel panel) throws Exception {edt(() -> {((JTable)find(panel,"templateTable")).setRowSelectionInterval(0,0);return null;});}
    @AfterEach void close() throws Exception {edt(() -> {panels.forEach(EdidPanel::close);return null;});await(() -> workers()==0);}
    @Test void publishAndReceiveKeepIdDateClaimAndBytesAndRejectDuplicate() throws Exception {
        Path own=temp.resolve("author"), group=Files.createDirectory(temp.resolve("shared")), receiver=temp.resolve("receiver");
        var authorStore=new EdidTemplateStore(own);var original=authorStore.save(metadata(Scope.TEAM),document());
        byte[] sourceBytes=Files.readAllBytes(own.resolve(original.id()+EXTENSION));
        var author=panel(own,group);shared(author);source(author,0);select(author);
        edt(() -> {mouse(author,"templateCopy");assertFalse(find(author,"templateChooseShared").isEnabled());return null;});settle(author);
        var sharedStore=new EdidTemplateStore(group);var published=sharedStore.load(original.id());
        assertEquals(original.metadata(),published.metadata());assertEquals(original.createdAt(),published.createdAt());
        assertArrayEquals(sourceBytes,Files.readAllBytes(group.resolve(original.id()+EXTENSION)));
        edt(() -> {mouse(author,"templateCopy");return null;});settle(author);assertTrue(edt(author::statusText).contains("already exists"));
        var peer=panel(receiver,group);shared(peer);select(peer);
        edt(() -> {assertFalse(find(peer,"templateSave").isEnabled());assertFalse(find(peer,"templateImport").isEnabled());mouse(peer,"templateCopy");return null;});settle(peer);
        var received=new EdidTemplateStore(receiver).load(original.id());assertEquals(original.sha256(),received.sha256());assertEquals(Claim.UNVERIFIED,received.metadata().claim());
        source(peer,0);select(peer);edt(() -> {mouse(peer,"templateOpen");return null;});settle(peer);
        assertArrayEquals(original.document().bytes(),edt(() -> peer.document().bytes()));assertArrayEquals(sourceBytes,Files.readAllBytes(own.resolve(original.id()+EXTENSION)));
    }
    @Test void personalTemplateHasNoPublishAction() throws Exception {
        Path own=temp.resolve("personal"),group=Files.createDirectory(temp.resolve("shared"));
        new EdidTemplateStore(own).save(metadata(Scope.PERSONAL),document());var panel=panel(own,group);shared(panel);source(panel,0);select(panel);
        edt(() -> {assertFalse(find(panel,"templateCopy").isEnabled());return null;});assertTrue(new EdidTemplateStore(group).list().entries().isEmpty());
    }
    @Test void missingOrSameFolderRetainsCurrentLibraryAndCreatesNothing() throws Exception {
        Path own=temp.resolve("personal");new EdidTemplateStore(own).save(metadata(Scope.TEAM),document());
        for(Path candidate:List.of(own,temp.resolve("absent"))) {
            var panel=panel(own,candidate);shared(panel);edt(() -> {assertEquals(0,((JComboBox<?>)find(panel,"templateLocation")).getSelectedIndex());
                assertEquals(1,((JTable)find(panel,"templateTable")).getRowCount());assertFalse(find(panel,"templateCopy").isEnabled());return null;});
        }
        assertFalse(Files.exists(temp.resolve("absent")));
    }
    @Test void refreshIsExplicitAndFolderSelectionAloneWritesNothing() throws Exception {
        Path own=temp.resolve("personal"),group=Files.createDirectory(temp.resolve("shared"));var panel=panel(own,group);shared(panel);
        assertFalse(Files.exists(own));assertEquals(0,workers());var store=new EdidTemplateStore(group);store.save(metadata(Scope.TEAM),document());
        edt(() -> {assertEquals(0,((JTable)find(panel,"templateTable")).getRowCount());mouse(panel,"templateRefresh");return null;});settle(panel);
        edt(() -> {assertEquals(1,((JTable)find(panel,"templateTable")).getRowCount());return null;});assertFalse(Files.exists(own));
    }
    @Test void cancelDoesNotSelectSharedAndGuideOpensOnceWithoutReadingFolders() throws Exception {
        Path own=temp.resolve("personal");var panel=panel(own,null);source(panel,1);
        edt(() -> {assertEquals(0,((JComboBox<?>)find(panel,"templateLocation")).getSelectedIndex());
            mouse(panel,"help");var guide=(JTextArea)find(panel,"guide");assertTrue(guide.getText().contains("Edit timings"));
            var tabs=(JTabbedPane)SwingUtilities.getAncestorOfClass(JTabbedPane.class,guide);int count=tabs.getTabCount();
            mouse(panel,"help");assertEquals(count,tabs.getTabCount());return null;});assertFalse(Files.exists(own));
    }
    private record Dialogs(Path folder) implements EdidLibraryPanel.Dialogs {
        public Metadata metadata(Component owner,EdidReader.Document document){return null;}
        public Path importFile(Component owner){return null;}
        public Path exportFile(Component owner,String id){return null;}
        public Path sharedDirectory(Component owner){return folder;}
    }
}
