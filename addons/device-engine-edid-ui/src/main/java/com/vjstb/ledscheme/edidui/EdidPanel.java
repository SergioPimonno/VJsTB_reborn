package com.vjstb.ledscheme.edidui;

import com.vjstb.ledscheme.deviceedid.EdidDiff;
import com.vjstb.ledscheme.deviceedid.EdidFiles;
import com.vjstb.ledscheme.deviceedid.EdidReader;
import com.vjstb.ledscheme.deviceedid.EdidTimingEditor;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;

/** Offline file UI. Disk work has one short-lived worker per explicit action; no timer or persistent executor. */
public final class EdidPanel extends JPanel implements AutoCloseable {
    public interface FileDialogs {
        Path open(Component owner, Path current);
        Path save(Component owner, Path current, String extension);
    }
    private final ResourceBundle strings;
    private final FileDialogs dialogs;
    private final Map<String, JButton> buttons = new LinkedHashMap<>();
    private final JTextField path = new JTextField();
    private final JTextArea status = new JTextArea(2, 1), summary = new JTextArea(), limitations = new JTextArea(2, 1);
    private final JTextArea extensionDetails = new JTextArea();
    private final JTabbedPane tabs = new JTabbedPane();
    private final JTable timings = new JTable(), blocks = new JTable(), differences = new JTable();
    private final EdidLibraryPanel library;
    private final EdidTimingPanel editor;
    private final java.util.Deque<EdidReader.Document> undo = new java.util.ArrayDeque<>();
    private EdidReader.Document sourceDocument;
    private Path loadedPath;
    private EdidReader.Document document;
    private volatile Thread worker;
    private volatile boolean closed;
    private boolean busy;

    public EdidPanel(Locale locale) { this(locale, null); }
    public EdidPanel(Locale locale, FileDialogs dialogs) {
        this(locale, dialogs, null, null);
    }
    public EdidPanel(Locale locale, FileDialogs dialogs, Path templates, EdidLibraryPanel.Dialogs libraryDialogs) {
        requireEdt();
        strings = ResourceBundle.getBundle("com.vjstb.ledscheme.edidui.messages", locale,
                EdidPanel.class.getClassLoader(), new LocalBundles());
        this.dialogs = dialogs == null ? new Choosers() : dialogs;
        setLayout(new BorderLayout(12, 12)); setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        setPreferredSize(new Dimension(960, 640));
        var top = new JPanel(new BorderLayout(8, 8));
        var heading = new JLabel(text("title")); heading.setFont(heading.getFont().deriveFont(java.awt.Font.BOLD, heading.getFont().getSize2D() + 5));
        top.add(heading, BorderLayout.NORTH);
        var fileRow = new JPanel(new BorderLayout(8, 0));
        var label = new JLabel(text("file")); label.setLabelFor(path); fileRow.add(label, BorderLayout.WEST);
        path.setEditable(false); path.setName("filePath"); path.getAccessibleContext().setAccessibleName(text("file")); fileRow.add(path, BorderLayout.CENTER);
        top.add(fileRow, BorderLayout.CENTER);
        var actions = new JPanel(new GridLayout(2, 3, 8, 8));
        addButton(actions, "open", () -> { Path selected = this.dialogs.open(this, loadedPath); if (selected != null) load(selected); });
        addButton(actions, "compare", () -> { Path selected = this.dialogs.open(this, loadedPath); if (selected != null) compare(selected); });
        addButton(actions, "clear", this::clear);
        addButton(actions, "exportBin", () -> chooseExport("bin"));
        addButton(actions, "exportHex", () -> chooseExport("hex"));
        addButton(actions, "help", () -> { tabs.setSelectedIndex(0); summary.requestFocusInWindow(); });
        top.add(actions, BorderLayout.SOUTH); add(top, BorderLayout.NORTH);
        summary.setEditable(false); summary.setLineWrap(true); summary.setWrapStyleWord(true); summary.setMargin(new java.awt.Insets(12, 12, 12, 12));
        summary.getAccessibleContext().setAccessibleName(text("overview"));
        tabs.addTab(text("overview"), new JScrollPane(summary));
        addTable(timings, "timings"); addTable(blocks, "blocks"); addTable(differences, "differences");
        library = templates == null ? null : new EdidLibraryPanel(this, new EdidTemplateStore(templates), libraryDialogs);
        if (library != null) {
            tabs.addTab(text("library"), library);
            tabs.addChangeListener(e -> { if (tabs.getSelectedComponent() == library) library.onSelected(); });
        }
        editor = new EdidTimingPanel(this);
        tabs.addTab(text("timingEditor"), editor);
        extensionDetails.setName("extensionDetails"); extensionDetails.setEditable(false);
        extensionDetails.setLineWrap(true); extensionDetails.setWrapStyleWord(true); extensionDetails.setMargin(new java.awt.Insets(12, 12, 12, 12));
        extensionDetails.getAccessibleContext().setAccessibleName(text("extensions"));
        tabs.addTab(text("extensions"), new JScrollPane(extensionDetails)); tabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        add(tabs, BorderLayout.CENTER);
        var bottom = new JPanel(new BorderLayout(0, 8));
        for (var area : List.of(status, limitations)) {
            area.setEditable(false); area.setLineWrap(true); area.setWrapStyleWord(true); area.setOpaque(false);
            area.setForeground(UIManager.getColor("Label.foreground"));
        }
        status.setName("status"); status.getAccessibleContext().setAccessibleName(text("status"));
        limitations.setText(text("limitations")); limitations.getAccessibleContext().setAccessibleName(text("limitationsLabel"));
        bottom.add(status, BorderLayout.NORTH); bottom.add(limitations, BorderLayout.SOUTH); add(bottom, BorderLayout.SOUTH);
        tabs.addChangeListener(e -> {
            // The editor already displays its own limits; leave room for every timing field at minimum size.
            boolean editing = tabs.getSelectedComponent() == editor;
            limitations.setVisible(!editing); status.setRows(editing ? 1 : 2);
        });
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK), "open");
        getActionMap().put("open", new AbstractAction() { public void actionPerformed(ActionEvent e) { if (buttons.get("open").isEnabled()) buttons.get("open").doClick(); } });
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK), "undoTiming");
        getActionMap().put("undoTiming", new AbstractAction() { public void actionPerformed(ActionEvent e) { undoTiming(); } });
        clear();
    }
    private void addButton(JPanel parent, String key, Runnable action) {
        var button = new JButton(text(key)); button.setName(key); button.addActionListener(e -> action.run());
        button.getAccessibleContext().setAccessibleName(text(key)); buttons.put(key, button); parent.add(button);
    }
    private void addTable(JTable table, String key) {
        table.setName(key); table.setFillsViewportHeight(true); table.setAutoCreateRowSorter(true);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.addPropertyChangeListener("model", e -> sizeColumns(table));
        table.setRowHeight(Math.max(28, table.getFontMetrics(table.getFont()).getHeight() + 10));
        table.getTableHeader().setReorderingAllowed(false); table.getAccessibleContext().setAccessibleName(text(key));
        var scroll = new JScrollPane(table);
        scroll.setColumnHeaderView(table.getTableHeader());
        tabs.addTab(text(key), scroll);
    }
    private static void sizeColumns(JTable table) {
        for (int c = 0; c < table.getColumnCount(); c++) {
            int width = table.getTableHeader().getFontMetrics(table.getTableHeader().getFont()).stringWidth(table.getColumnName(c));
            var metrics = table.getFontMetrics(table.getFont());
            // JTable fires "model" before replacing its sorter; use the new model directly here.
            for (int r = 0; r < Math.min(100, table.getModel().getRowCount()); r++) width = Math.max(width, metrics.stringWidth(String.valueOf(table.getModel().getValueAt(r, c))));
            var column = table.getColumnModel().getColumn(c);
            column.setPreferredWidth(Math.max(80, Math.min(360, width + 24)));
        }
    }
    String text(String key, Object... args) { return String.format(strings.getLocale(), strings.getString(key), args); }
    public boolean busy() { requireEdt(); return busy; }
    public String statusText() { requireEdt(); return status.getText(); }
    public EdidReader.Document document() { requireEdt(); return document; }
    public void load(Path file) {
        requireEdt();
        start(text("reading"), () -> EdidFiles.read(file), loaded -> {
            document = loaded; sourceDocument = loaded; undo.clear(); loadedPath = file.toAbsolutePath().normalize(); path.setText(loadedPath.toString()); path.setCaretPosition(0);
            path.setToolTipText(loadedPath.toString()); showDocument(); differences.setModel(new Rows(List.of(text("compareHint")), List.of()));
            status.setText(text(loaded.checksPassed() ? "loaded" : "loadedIssues")); tabs.setSelectedIndex(0);
        });
    }
    public void compare(Path file) {
        requireDocument(); var original = document;
        start(text("comparing"), () -> {
            var other = EdidFiles.read(file); return new Comparison(other, EdidDiff.compare(original, other));
        }, compared -> {
            List<Object[]> rows = new ArrayList<>();
            for (var change : compared.diff().changes()) rows.add(new Object[]{change.block(), change.offsetInBlock(), change.offset(), octet(change.before()), octet(change.after())});
            differences.setModel(new Rows(List.of(text("block"), text("offset"), text("absolute"), text("before"), text("after")), rows));
            status.setText(text(compared.diff().identical() ? "same" : "different", compared.diff().changes().size(), file.getFileName())
                    + (!original.checksPassed() || !compared.other().checksPassed() ? " " + text("compareIssues") : ""));
            tabs.setSelectedIndex(3);
        });
    }
    private record Comparison(EdidReader.Document other, EdidDiff.Result diff) {}
    private String octet(Integer value) { return value == null ? text("absent") : "%02X".formatted(value); }
    private void chooseExport(String extension) {
        Path selected = dialogs.save(this, loadedPath, extension);
        if (selected != null) {
            if (selected.getFileName() == null || !selected.getFileName().toString().toLowerCase(Locale.ROOT).endsWith("." + extension)) {
                status.setText(text("extension", extension)); return;
            }
            export(selected);
        }
    }
    public void export(Path file) {
        requireDocument(); var original = document;
        start(text("writing"), () -> { EdidFiles.writeNew(original, file); return file; }, saved ->
                status.setText(text("exported", saved.toAbsolutePath()) + (original.checksPassed() ? "" : " " + text("exportIssues"))));
    }
    private void clear() {
        requireEdt(); if (busy || closed) return;
        document = null; sourceDocument = null; undo.clear(); loadedPath = null; path.setText(""); path.setToolTipText(null);
        editor.sourceChanged();
        extensionDetails.setText(text("extensionEmpty"));
        summary.setText(text("emptyHelp")); timings.setModel(new Rows(List.of(text("timings")), List.of()));
        blocks.setModel(new Rows(List.of(text("blocks")), List.of())); differences.setModel(new Rows(List.of(text("compareHint")), List.of()));
        status.setText(text("empty")); tabs.setSelectedIndex(0); updateButtons();
    }
    private void showDocument() {
        var d = document; var identity = d.identity();
        var info = new StringBuilder(text("version", d.version(), d.revision(), d.blocks().size(), d.declaredExtensions())).append("\n\n");
        if (identity == null) info.append(text("identityUnknown"));
        else info.append(text("identity", identity.manufacturer() == null ? text("unknown") : identity.manufacturer(), identity.productCode(), identity.serialNumber()));
        info.append("\n\n").append(text("checksTitle")).append('\n');
        for (var issue : d.issues()) {
            String key = "issue." + issue.code();
            info.append(issue.severity() == EdidReader.Severity.ERROR ? text("error") : text("limit"))
                    .append(": ").append(strings.containsKey(key) ? text(key) : issue.code())
                    .append(" — ").append(text("issuePosition", issue.block(), issue.offset())).append('\n');
        }
        if (modified()) info.insert(0, text("timingModified") + "\n\n");
        info.append('\n').append(text("emptyHelp")); summary.setText(info.toString()); summary.setCaretPosition(0);
        List<Object[]> timingRows = new ArrayList<>();
        for (var t : d.timings()) timingRows.add(new Object[]{t.offset(), t.horizontalActive() + " × " + t.verticalActiveEncoded(),
                (t.horizontalActive() + t.horizontalBlanking()) + " × " + (t.verticalActiveEncoded() + t.verticalBlankingEncoded()),
                t.pixelClockHz() / 1_000_000.0, t.progressiveFrameHz() == null ? text("unknown") : String.format(Locale.ROOT, "%.6f", t.progressiveFrameHz()),
                text(t.interlaced() ? "yes" : "no"), text(t.geometryChecksPassed() ? "checksPass" : "checksFail")});
        timings.setModel(new Rows(List.of(text("offset"), text("active"), text("total"), text("clock"), text("refresh"), text("interlace"), text("geometry")), timingRows));
        List<Object[]> blockRows = new ArrayList<>();
        for (var b : d.blocks()) blockRows.add(new Object[]{b.index(), b.index() == 0 ? text("base") : b.tag() == 2 ? "CTA" : b.tag() == 0x70 ? "DisplayID" : "%02X".formatted(b.tag()),
                text(b.checksumRemainder() == 0 ? "checksumPass" : "checksumFail"), text(b.index() == 0 && d.identity() != null ? "baseDecoded"
                        : d.extensions().stream().anyMatch(e -> e.block() == b.index() && e.checksPassed()) ? "extensionPartial" : "notDecoded")});
        blocks.setModel(new Rows(List.of(text("block"), text("type"), text("checksum"), text("interpretation")), blockRows));
        showExtensions();
        editor.sourceChanged();
    }
    private void showExtensions() {
        var result = new StringBuilder(text("extensionLimits")).append("\n\n");
        if (document.extensions().isEmpty()) result.append(text("extensionEmpty"));
        for (var e : document.extensions()) {
            result.append(text("extensionHeader", e.block(), e.type(), e.revision(), text(e.checksPassed() ? "extensionPartial" : "notDecoded"))).append('\n');
            appendFields(result, e.fields());
            for (var b : e.dataBlocks()) {
                result.append(text("extensionData", b.offset(), b.tag(), b.revision() < 0 ? "—" : Integer.toString(b.revision()), b.payloadHex())).append('\n');
                appendFields(result, b.fields());
            }
            for (var t : e.ctaTimings()) result.append(text("extensionTiming", "CTA DTD", t.offset(), t.horizontalActive(), t.verticalActiveEncoded(),
                    t.pixelClockHz(), t.progressiveFrameHz() == null ? text("unknown") : String.format(Locale.ROOT, "%.6f", t.progressiveFrameHz()), t.flags())).append('\n');
            for (var t : e.displayIdTimings()) result.append(text("extensionTiming", "DisplayID", t.offset(), t.horizontalActive(), t.verticalActiveEncoded(),
                    t.pixelClockHz(), t.progressiveFrameHz() == null ? text("unknown") : String.format(Locale.ROOT, "%.6f", t.progressiveFrameHz()), t.flags())).append('\n');
            result.append('\n');
        }
        extensionDetails.setText(result.toString()); extensionDetails.setCaretPosition(0);
    }
    private void appendFields(StringBuilder result, Map<String, String> fields) {
        fields.forEach((key, value) -> result.append("  ").append(text("extensionField." + key)).append(": ")
                .append(value.equals("true") ? text("yes") : value.equals("false") ? text("no") : value.equals("passed") ? text("checksumPass") : value).append('\n'));
    }
    <T> void start(String label, Callable<T> operation, Consumer<T> apply) {
        requireEdt(); if (closed) throw new IllegalStateException("EDID panel is closed"); if (busy) throw new IllegalStateException("EDID operation already running");
        busy = true; status.setText(label); updateButtons();
        Thread created = new Thread(() -> {
            T value = null; Exception failure = null;
            try { if (!Thread.currentThread().isInterrupted()) value = operation.call(); }
            catch (Exception problem) { failure = problem; }
            T completed = value; Exception error = failure;
            SwingUtilities.invokeLater(() -> {
                if (closed) return;
                worker = null; busy = false;
                if (error == null && completed != null) apply.accept(completed);
                else status.setText(text("failed", error == null ? text("cancelled") : describeFailure(error)));
                updateButtons();
            });
        }, "AVE-EDID-file");
        created.setDaemon(true); worker = created; created.start();
    }
    private void updateButtons() {
        buttons.forEach((key, button) -> button.setEnabled(!closed && !busy && (key.equals("open") || key.equals("help") || document != null)));
        if (library != null) library.updateActions(!closed && !busy, document != null);
        if (editor != null) editor.updateActions(!closed && !busy, !undo.isEmpty());
    }
    void showStatus(String message) { requireEdt(); status.setText(message); }
    void useTemplate(EdidTemplateStore.Template template) {
        requireEdt(); document = template.document(); sourceDocument = document; undo.clear(); loadedPath = null;
        path.setText(text("templatePath", template.metadata().title())); path.setCaretPosition(0); path.setToolTipText(path.getText());
        showDocument(); differences.setModel(new Rows(List.of(text("compareHint")), List.of()));
        showStatus(text("templateLoaded")); tabs.setSelectedIndex(0);
    }
    boolean modified() { return document != null && sourceDocument != null && !java.util.Arrays.equals(document.bytes(), sourceDocument.bytes()); }
    void applyTiming(EdidReader.Document expected, EdidTimingEditor.Result result) {
        requireDocument();
        if (busy || closed || document != expected) throw new IllegalStateException("EDID changed since preview");
        if (result.diff().identical()) return;
        if (undo.size() == 32) undo.removeLast();
        undo.push(document); document = result.document();
        showDocument(); differences.setModel(new Rows(List.of(text("compareHint")), List.of()));
        showStatus(text("timingApplied")); updateButtons();
    }
    private void undoTiming() {
        requireEdt(); if (closed || busy || undo.isEmpty()) return;
        document = undo.pop(); showDocument(); differences.setModel(new Rows(List.of(text("compareHint")), List.of()));
        showStatus(text("timingUndone")); updateButtons();
    }
    private String describeFailure(Exception error) {
        if (error instanceof java.nio.file.FileAlreadyExistsException) return text("fileExists");
        if (error instanceof java.nio.file.AccessDeniedException) return text("accessDenied");
        if (error instanceof java.nio.file.NoSuchFileException) return text("fileMissing");
        if (error instanceof com.fasterxml.jackson.core.JsonProcessingException
                || String.valueOf(error.getMessage()).startsWith("Invalid template:")
                || String.valueOf(error.getMessage()).startsWith("Template exceeds")) return text("templateInvalid");
        if (String.valueOf(error.getMessage()).startsWith("Library")) return text("templateLibraryError");
        if (String.valueOf(error.getMessage()).contains(EdidTemplateStore.EXTENSION)) return text("templateFormatError");
        if (error instanceof IllegalArgumentException) return text("invalidInput");
        return text("ioFailure") + " " + String.valueOf(error.getMessage());
    }
    private void requireDocument() { requireEdt(); if (document == null) throw new IllegalStateException("Load an EDID first"); }
    private static void requireEdt() { if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Swing EDT required"); }
    @Override public void close() {
        closed = true; Thread running = worker; if (running != null) running.interrupt();
        if (SwingUtilities.isEventDispatchThread()) updateButtons(); else SwingUtilities.invokeLater(this::updateButtons);
    }
    private static final class Rows extends AbstractTableModel {
        private final List<String> columns; private final List<Object[]> rows;
        Rows(List<String> columns, List<Object[]> rows) { this.columns = List.copyOf(columns); this.rows = List.copyOf(rows); }
        public int getRowCount() { return rows.size(); }
        public int getColumnCount() { return columns.size(); }
        public String getColumnName(int column) { return columns.get(column); }
        public Object getValueAt(int row, int column) { return rows.get(row)[column]; }
        public Class<?> getColumnClass(int column) { return rows.isEmpty() ? Object.class : rows.getFirst()[column].getClass(); }
    }
    /** A default cached JarURLConnection can retain a Windows JAR after the addon classloader closes. */
    private static final class LocalBundles extends ResourceBundle.Control {
        @Override public List<String> getFormats(String baseName) { return FORMAT_PROPERTIES; }
        @Override public Locale getFallbackLocale(String baseName, Locale locale) { return null; }
        @Override public long getTimeToLive(String baseName, Locale locale) { return TTL_DONT_CACHE; }
        @Override public ResourceBundle newBundle(String baseName, Locale locale, String format, ClassLoader loader, boolean reload) throws java.io.IOException {
            var resource = loader.getResource(toResourceName(toBundleName(baseName, locale), "properties"));
            if (resource == null) return null;
            var connection = resource.openConnection(); connection.setUseCaches(false);
            try (var input = new java.io.InputStreamReader(connection.getInputStream(), java.nio.charset.StandardCharsets.UTF_8)) {
                return new java.util.PropertyResourceBundle(input);
            }
        }
    }
    private final class Choosers implements FileDialogs {
        public Path open(Component owner, Path current) {
            var chooser = new JFileChooser(); chooser.setDialogTitle(text("open")); chooser.setFileFilter(new FileNameExtensionFilter("EDID BIN / HEX", "bin", "hex"));
            if (current != null) chooser.setCurrentDirectory(current.getParent().toFile());
            return chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile().toPath() : null;
        }
        public Path save(Component owner, Path current, String extension) {
            var chooser = new JFileChooser(); chooser.setDialogTitle(text("exportTitle")); chooser.setFileFilter(new FileNameExtensionFilter("EDID " + extension.toUpperCase(Locale.ROOT), extension));
            String name = current == null ? "edid" : current.getFileName().toString().replaceFirst("(?i)\\.(bin|hex)$", "");
            if (current != null) chooser.setCurrentDirectory(current.getParent().toFile());
            chooser.setSelectedFile(new java.io.File(name + "-copy." + extension));
            return chooser.showSaveDialog(owner) == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile().toPath() : null;
        }
    }
}
