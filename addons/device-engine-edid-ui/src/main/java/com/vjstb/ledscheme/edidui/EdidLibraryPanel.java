package com.vjstb.ledscheme.edidui;

import com.vjstb.ledscheme.deviceedid.EdidReader;
import static com.vjstb.ledscheme.edidui.EdidTemplateStore.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;

/** Local library UI sharing the parent file worker. Construction/idle do not touch the library filesystem. */
public final class EdidLibraryPanel extends JPanel {
    public interface Dialogs {
        Metadata metadata(Component owner, EdidReader.Document document);
        Path importFile(Component owner);
        Path exportFile(Component owner, String id);
        default Path sharedDirectory(Component owner) { return null; }
    }
    private final EdidPanel parent;
    private final EdidTemplateStore store;
    private EdidTemplateStore shared;
    private boolean showingShared, selectingSource;
    private final JComboBox<String> source = new JComboBox<>();
    private final JTextField directory = new JTextField();
    private final Dialogs dialogs;
    private final JTable table = new JTable();
    private final JTextArea details = new JTextArea(8, 1);
    private final Map<String, JButton> buttons = new LinkedHashMap<>();
    private Catalog catalog = new Catalog(List.of(), List.of());
    private boolean loaded, available = true, hasDocument;

    EdidLibraryPanel(EdidPanel parent, EdidTemplateStore store, Dialogs dialogs) {
        this.parent = parent; this.store = store; this.dialogs = dialogs == null ? new Choosers() : dialogs;
        setName("library"); setLayout(new BorderLayout(8, 8)); setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        var actions = new JPanel(new GridLayout(1, 5, 6, 0));
        button(actions, "templateSave", this::save); button(actions, "templateOpen", this::open);
        button(actions, "templateImport", this::importFile); button(actions, "templateExport", this::exportFile);
        button(actions, "templateRefresh", this::refresh);
        var top = new JPanel(new BorderLayout(0, 6)); top.add(actions, BorderLayout.NORTH);
        var sharing = new JPanel(new GridLayout(1, 3, 6, 0));
        source.setName("templateLocation"); source.addItem(t("templatePersonal")); source.addItem(t("templateShared"));
        source.getAccessibleContext().setAccessibleName(t("templateLocation")); sharing.add(source);
        button(sharing, "templateChooseShared", this::chooseShared); button(sharing, "templateCopy", this::copy);
        top.add(sharing, BorderLayout.CENTER);
        directory.setName("templateDirectory"); directory.setEditable(false); directory.setText(store.directory().toString());
        directory.getAccessibleContext().setAccessibleName(t("templateDirectory")); top.add(directory, BorderLayout.SOUTH); add(top, BorderLayout.NORTH);
        source.addActionListener(e -> { if (!selectingSource) changeSource(source.getSelectedIndex() == 1); });
        table.setName("templateTable"); table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoCreateRowSorter(true); table.setFillsViewportHeight(true); table.setRowHeight(Math.max(28, table.getFontMetrics(table.getFont()).getHeight() + 10));
        table.getAccessibleContext().setAccessibleName(t("library")); table.getTableHeader().setReorderingAllowed(false);
        table.getSelectionModel().addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) { showDetails(); updateActions(available, hasDocument); } });
        var scroll = new JScrollPane(table); scroll.setColumnHeaderView(table.getTableHeader());
        details.setName("templateDetails"); details.setEditable(false); details.setLineWrap(true); details.setWrapStyleWord(true);
        details.setMargin(new Insets(8, 8, 8, 8)); details.getAccessibleContext().setAccessibleName(t("templateDetails"));
        var detailScroll = new JScrollPane(details); scroll.setMinimumSize(new Dimension(0, 70)); detailScroll.setMinimumSize(new Dimension(0, 100));
        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, scroll, detailScroll); split.setResizeWeight(0.35); split.setDividerLocation(90);
        add(split, BorderLayout.CENTER); replaceCatalog(catalog); loaded = false;
    }
    private String t(String key, Object... args) { return parent.text(key, args); }
    private void button(JPanel panel, String key, Runnable action) {
        JButton button = new JButton(t(key)); button.setName(key); button.addActionListener(e -> action.run());
        button.getAccessibleContext().setAccessibleName(t(key)); buttons.put(key, button); panel.add(button);
    }
    void updateActions(boolean available, boolean hasDocument) {
        this.available = available; this.hasDocument = hasDocument;
        buttons.get("templateSave").setEnabled(available && hasDocument && !showingShared);
        for (String key : List.of("templateOpen", "templateExport")) buttons.get(key).setEnabled(available && selected() != null);
        buttons.get("templateImport").setEnabled(available && !showingShared); buttons.get("templateRefresh").setEnabled(available);
        buttons.get("templateChooseShared").setEnabled(available); source.setEnabled(available);
        buttons.get("templateCopy").setText(t(showingShared ? "templateCopyPersonal" : "templateCopyShared"));
        buttons.get("templateCopy").getAccessibleContext().setAccessibleName(buttons.get("templateCopy").getText());
        buttons.get("templateCopy").setToolTipText(t("templateCopyHint"));
        buttons.get("templateCopy").setEnabled(available && shared != null && selected() != null
                && (showingShared || selected().metadata().scope() == Scope.TEAM));
        table.setEnabled(available);
    }
    void onSelected() { if (!loaded && available) refresh(); }
    private Summary selected() { int row = table.getSelectedRow(); return row < 0 ? null : catalog.entries().get(table.convertRowIndexToModel(row)); }
    private EdidTemplateStore current() { return showingShared ? shared : store; }
    private void refresh() { parent.start(t("templateReading"), current()::list, this::replaceCatalog); }
    private void setSourceSelection(boolean shared) {
        selectingSource = true; source.setSelectedIndex(shared ? 1 : 0); selectingSource = false;
    }
    private void chooseShared() {
        Path selected = dialogs.sharedDirectory(this); if (selected == null) return;
        var candidate = new EdidTemplateStore(selected);
        parent.start(t("templateReading"), () -> {
            if (!java.nio.file.Files.isDirectory(candidate.directory(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
                throw new java.io.IOException("Library shared directory must already exist and not be a symlink");
            if (candidate.directory().equals(store.directory()) || java.nio.file.Files.exists(store.directory())
                    && java.nio.file.Files.isSameFile(candidate.directory(), store.directory()))
                throw new java.io.IOException("Library shared and personal paths must differ");
            return candidate.list();
        }, value -> { shared = candidate; showSource(true, value); parent.showStatus(t("templateSharedSelected")); });
    }
    private void changeSource(boolean nextShared) {
        setSourceSelection(showingShared);
        if (nextShared == showingShared) return;
        if (nextShared && shared == null) { chooseShared(); return; }
        var next = nextShared ? shared : store;
        parent.start(t("templateReading"), next::list, value -> showSource(nextShared, value));
    }
    private void showSource(boolean nextShared, Catalog value) {
        showingShared = nextShared; setSourceSelection(nextShared); directory.setText(current().directory().toString());
        directory.setCaretPosition(0); directory.setToolTipText(directory.getText()); replaceCatalog(value);
    }
    private void copy() {
        var item = selected(); if (item == null || shared == null) return;
        if (!showingShared && item.metadata().scope() != Scope.TEAM) return;
        var origin = current(); var destination = showingShared ? store : shared;
        parent.start(t("templateWriting"), () -> origin.copyTo(item.id(), destination), copied -> parent.showStatus(t("templateCopied", destination.directory())));
    }
    private void save() {
        var document = parent.document(); if (document == null) return;
        var metadata = dialogs.metadata(this, document); if (metadata == null) return;
        parent.start(t("templateWriting"), () -> { var item = store.save(metadata, document); return new Saved(item.id(), store.list()); }, result -> {
            replaceCatalog(result.catalog()); select(result.id()); parent.showStatus(t("templateSaved"));
        });
    }
    private record Saved(String id, Catalog catalog) {}
    private void open() {
        var selected = selected(); if (selected == null) return;
        var current = current(); parent.start(t("templateReading"), () -> current.load(selected.id()), parent::useTemplate);
    }
    private void importFile() {
        Path file = dialogs.importFile(this); if (file == null) return;
        parent.start(t("templateReading"), () -> { var item = store.importFile(file); return new Saved(item.id(), store.list()); }, result -> {
            replaceCatalog(result.catalog()); select(result.id()); parent.showStatus(t("templateImported"));
        });
    }
    private void exportFile() {
        var selected = selected(); if (selected == null) return;
        Path file = dialogs.exportFile(this, selected.id()); if (file == null) return;
        var current = current(); parent.start(t("templateWriting"), () -> { current.exportFile(selected.id(), file); return file; }, saved -> parent.showStatus(t("exported", saved)));
    }
    private void replaceCatalog(Catalog value) {
        table.clearSelection(); catalog = value; loaded = true;
        table.setModel(new AbstractTableModel() {
            private final String[] columns = {t("templateTitle"), t("templateModel"), t("templateMode"), t("templateClaim"), t("templateOwner")};
            public int getRowCount() { return catalog.entries().size(); }
            public int getColumnCount() { return columns.length; }
            public String getColumnName(int column) { return columns[column]; }
            public Object getValueAt(int row, int column) {
                Metadata m = catalog.entries().get(row).metadata();
                return switch (column) { case 0 -> m.title(); case 1 -> m.model(); case 2 -> m.mode();
                    case 3 -> t("claim." + m.claim()); default -> m.ownerLabel(); };
            }
        });
        showDetails(); parent.showStatus(t("templateCount", value.entries().size(), value.problems().size()));
        updateActions(available, parent.document() != null);
    }
    private void select(String id) { for (int i = 0; i < catalog.entries().size(); i++) if (catalog.entries().get(i).id().equals(id)) {
        int row = table.convertRowIndexToView(i); table.setRowSelectionInterval(row, row); return;
    } }
    private void showDetails() {
        var item = selected(); var text = new StringBuilder();
        if (item != null) {
            var m = item.metadata(); text.append(t("templateSummary", m.title(), t("scope." + m.scope()), m.ownerLabel(),
                    m.manufacturer(), m.model(), m.port(), m.mode(), m.deviceVersion(), t("origin." + m.origin()), m.source(),
                    t("claim." + m.claim()), m.evidence().isBlank() ? t("unknown") : m.evidence(), item.createdAt(), item.sha256(),
                    t(item.checksPassed() ? "checksPass" : "checksFail")));
        }
        for (var problem : catalog.problems()) text.append("\n\n").append(t("templateProblem", problem.file(), problem.reason()));
        details.setText(text.toString()); details.setCaretPosition(0);
    }
    private final class Choosers implements Dialogs {
        public Metadata metadata(Component owner, EdidReader.Document document) {
            var form = new TemplateForm(parent, document);
            while (JOptionPane.showConfirmDialog(owner, form, t("templateSaveTitle"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
                try { return form.value(); }
                catch (IllegalArgumentException | NullPointerException invalid) { JOptionPane.showMessageDialog(owner, t("templateMetadataError"), t("error"), JOptionPane.ERROR_MESSAGE); }
            }
            return null;
        }
        public Path importFile(Component owner) {
            var chooser = new JFileChooser(); chooser.setDialogTitle(t("templateImport")); chooser.setFileFilter(new FileNameExtensionFilter("EDID template JSON", "json"));
            return chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile().toPath() : null;
        }
        public Path exportFile(Component owner, String id) {
            var chooser = new JFileChooser(); chooser.setDialogTitle(t("templateExport")); chooser.setSelectedFile(new java.io.File(id + EXTENSION));
            return chooser.showSaveDialog(owner) == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile().toPath() : null;
        }
        public Path sharedDirectory(Component owner) {
            var chooser = new JFileChooser(); chooser.setDialogTitle(t("templateChooseShared")); chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            return chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile().toPath() : null;
        }
    }
}
