package com.vjstb.ledscheme.signalui;

import com.vjstb.ledscheme.devicesignal.CapabilityProfileJson;
import com.vjstb.ledscheme.devicesignal.SignalInspector;
import com.vjstb.ledscheme.devicesignal.SignalInspector.*;
import com.vjstb.ledscheme.service.VideoTimingCalc;
import com.vjstb.ledscheme.service.VideoTimingCalc.*;
import com.vjstb.ledscheme.ui.MathExpr;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.NumberFormat;
import java.util.List;
import java.util.*;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.*;
import javax.swing.undo.*;

/** Offline analysis of a selected profile; never treats profile metadata as observed hardware identity. */
public final class SignalPanel extends JPanel implements AutoCloseable {
    public interface FileDialog { Path choose(Component owner); }
    interface Loader { Profile read(Path path) throws Exception; }
    private final ResourceBundle strings;
    private final FileDialog dialog;
    private final Loader loader;
    private final NumberFormat numbers;
    private final Map<String, JTextField> fields = new LinkedHashMap<>();
    private final UndoManager undo = new UndoManager();
    private final JComboBox<Standard> standard = new JComboBox<>(Standard.values());
    private final JComboBox<ColorFormat> color = new JComboBox<>(ColorFormat.values());
    private final JTextArea profileText = area(3), status = area(2), source = area(4), timing = area(2), outcome = area(2);
    private final DefaultTableModel rows;
    private final JTable findings;
    private final JButton open, calculate, undoButton;
    private Profile profile;
    private Signal signal;
    private Result result;
    private volatile Thread worker;
    private volatile boolean closed;
    private boolean busy, undoing;

    public SignalPanel(Locale locale) { this(locale, null); }
    public SignalPanel(Locale locale, FileDialog dialog) { this(locale, dialog, SignalPanel::readProfile); }
    SignalPanel(Locale locale, FileDialog dialog, Loader loader) {
        requireEdt(); this.loader = loader;
        strings = ResourceBundle.getBundle("com.vjstb.ledscheme.signalui.messages", locale,
                SignalPanel.class.getClassLoader(), new LocalBundles());
        numbers = NumberFormat.getNumberInstance(locale); numbers.setMaximumFractionDigits(12); numbers.setGroupingUsed(false);
        this.dialog = dialog == null ? owner -> {
            var chooser = new JFileChooser(); chooser.setDialogTitle(text("open"));
            chooser.setFileFilter(new FileNameExtensionFilter(text("profileFiles"), "json"));
            return chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile().toPath() : null;
        } : dialog;
        setLayout(new BorderLayout(12, 12)); setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        setPreferredSize(new Dimension(1040, 710)); undo.setLimit(100);
        var top = new JPanel(new BorderLayout(8, 8));
        var title = new JLabel(text("title")); title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 5));
        var bar = new JPanel(new BorderLayout()); bar.add(title, BorderLayout.CENTER);
        var actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 8, 0));
        open = button("open", () -> { Path path = this.dialog.choose(this); if (path != null) load(path); });
        actions.add(open); actions.add(button("guide", this::guide)); bar.add(actions, BorderLayout.EAST); top.add(bar, BorderLayout.NORTH);
        profileText.setName("profile"); profileText.setText(text("chooseProfile"));
        var profileScroll = new JScrollPane(profileText); profileScroll.setBorder(null); top.add(profileScroll, BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);

        var form = new JPanel(new GridBagLayout()); form.setBorder(BorderFactory.createTitledBorder(text("signal")));
        standard.setSelectedItem(Standard.CUSTOM); combo(standard, "standard"); combo(color, "color");
        int row = 0;
        row(form, "standard", standard, row++);
        field(form, "width", "1920", row++); field(form, "height", "1080", row++);
        field(form, "refresh", "59.94", row++); field(form, "hBlank", "280", row++); field(form, "vBlank", "45", row++);
        row(form, "color", color, row++); field(form, "depth", "8", row++);
        standard.setToolTipText(text("standardHint"));
        fields.get("hBlank").setToolTipText(text("blankHint")); fields.get("vBlank").setToolTipText(text("blankHint"));
        standard.addActionListener(e -> blankEnabled());
        calculate = button("calculate", this::calculate); undoButton = button("undo", this::undo);
        var controls = new JPanel(new GridLayout(1, 2, 8, 0)); controls.add(calculate); controls.add(undoButton);
        var left = new JPanel(new BorderLayout(0, 8)); left.add(form, BorderLayout.NORTH); left.add(timing, BorderLayout.CENTER); left.add(controls, BorderLayout.SOUTH);
        left.setPreferredSize(new Dimension(320, 420));

        rows = new DefaultTableModel(new Object[]{text("parameter"), text("value"), text("limit"), text("result")}, 0) {
            public boolean isCellEditable(int r, int c) { return false; }
        };
        findings = new JTable(rows); findings.setName("findings"); findings.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        findings.setRowHeight(findings.getRowHeight() + 8); findings.getTableHeader().setReorderingAllowed(false);
        findings.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            { putClientProperty("html.disable", Boolean.TRUE); }
        });
        findings.getAccessibleContext().setAccessibleName(text("results"));
        findings.getSelectionModel().addListSelectionListener(e -> showSource());
        var right = new JPanel(new BorderLayout(0, 8)); outcome.setName("outcome"); outcome.setFont(outcome.getFont().deriveFont(Font.BOLD));
        right.add(outcome, BorderLayout.NORTH);
        var tableScroll = new JScrollPane(findings);
        // Also configure explicitly for offscreen rendering, which does not call JTable.addNotify().
        tableScroll.setColumnHeaderView(findings.getTableHeader()); right.add(tableScroll, BorderLayout.CENTER);
        source.setName("source"); var sourcePane = new JScrollPane(source); sourcePane.setBorder(BorderFactory.createTitledBorder(text("source")));
        right.add(sourcePane, BorderLayout.SOUTH);
        var content = new JPanel(new BorderLayout(12, 0)); content.add(left, BorderLayout.WEST); content.add(right, BorderLayout.CENTER);
        add(content, BorderLayout.CENTER); status.setName("status"); add(status, BorderLayout.SOUTH);
        for (var entry : Map.of(profileText, "profile", status, "status", source, "source", timing, "timing", outcome, "result").entrySet())
            entry.getKey().getAccessibleContext().setAccessibleName(text(entry.getValue()));
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("control Z"), "undo");
        getActionMap().put("undo", new AbstractAction() { public void actionPerformed(ActionEvent e) { undo(); } });
        blankEnabled(); updateButtons();
    }

    private static JTextArea area(int lines) {
        var area = new JTextArea(lines, 1); area.setEditable(false); area.setLineWrap(true); area.setWrapStyleWord(true);
        area.setOpaque(false); area.setForeground(UIManager.getColor("Label.foreground")); area.setFont(UIManager.getFont("Label.font")); return area;
    }
    private String text(String key) { return strings.getString(key); }
    private JButton button(String key, Runnable action) {
        var b = new JButton(text(key)); b.setName(key); b.addActionListener(e -> { if (!closed) action.run(); }); return b;
    }
    private void row(JPanel form, String key, JComponent input, int y) {
        var label = new JLabel(text(key)); label.setLabelFor(input); input.setName(key); input.getAccessibleContext().setAccessibleName(label.getText());
        var c = new GridBagConstraints(); c.gridy = y; c.gridx = 0; c.anchor = GridBagConstraints.LINE_START; c.insets = new Insets(6, 8, 6, 8);
        form.add(label, c); c.gridx = 1; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL; form.add(input, c);
    }
    private void field(JPanel form, String key, String value, int row) {
        var input = new JTextField(value, 9); fields.put(key, input); input.setToolTipText(text("expressionHint")); row(form, key, input, row);
        // MathFields wraps numeric spinner editors and rounds integer expressions. Use the same MathExpr
        // parser directly so a fractional pixel count is rejected rather than silently rounded.
        input.getDocument().addUndoableEditListener(e -> { if (!undoing) undo.addEdit(e.getEdit()); updateButtons(); });
        input.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { invalidateResult(); }
            public void removeUpdate(DocumentEvent e) { invalidateResult(); }
            public void changedUpdate(DocumentEvent e) { invalidateResult(); }
        });
    }
    private <T> void combo(JComboBox<T> combo, String key) {
        combo.setRenderer(new DefaultListCellRenderer() {
            public Component getListCellRendererComponent(JList<?> l, Object value, int i, boolean selected, boolean focus) {
                return super.getListCellRendererComponent(l, value == null ? "" : text(key + "." + ((Enum<?>) value).name()), i, selected, focus);
            }
        });
        final Object[] previous = {combo.getSelectedItem()};
        combo.addActionListener(e -> {
            Object before = previous[0], after = combo.getSelectedItem(); previous[0] = after;
            if (!undoing && !Objects.equals(before, after)) undo.addEdit(new AbstractUndoableEdit() {
                public void undo() { super.undo(); combo.setSelectedItem(before); }
                public void redo() { super.redo(); combo.setSelectedItem(after); }
            });
            invalidateResult(); updateButtons();
        });
    }
    private void blankEnabled() {
        boolean custom = standard.getSelectedItem() == Standard.CUSTOM;
        for (String key : List.of("hBlank", "vBlank")) fields.get(key).setEnabled(custom && !closed);
    }
    private void undo() {
        if (closed || !undo.canUndo()) return;
        undoing = true; try { undo.undo(); } finally { undoing = false; updateButtons(); }
    }
    private void updateButtons() {
        if (calculate == null) return;
        open.setEnabled(!closed && !busy); calculate.setEnabled(!closed && !busy && profile != null);
        undoButton.setEnabled(!closed && undo.canUndo());
    }
    private void invalidateResult() {
        result = null; signal = null;
        if (rows != null) rows.setRowCount(0);
        outcome.setText(""); source.setText(""); timing.setText(""); status.setText("");
    }
    public boolean busy() { requireEdt(); return busy; }
    public Profile profile() { requireEdt(); return profile; }
    public Result result() { requireEdt(); return result; }

    /** A user-selected local file is bounded before parsing. No URI fetching or reference expansion. */
    static Profile readProfile(Path path) throws Exception {
        if (!Files.isRegularFile(path)) throw new IOException("Not a regular file");
        try (var input = Files.newInputStream(path)) {
            byte[] bytes = input.readNBytes(CapabilityProfileJson.MAX_BYTES + 1);
            try { return CapabilityProfileJson.decode(bytes); }
            catch (IOException e) { throw new IllegalArgumentException("Invalid capability profile", e); }
        }
    }
    public void load(Path path) {
        requireEdt(); Objects.requireNonNull(path); if (closed || busy) return;
        profile = null; invalidateResult(); profileText.setText(text("loading")); busy = true; updateButtons();
        Thread task = new Thread(() -> {
            Profile loaded = null; Exception failure = null;
            try { loaded = loader.read(path); } catch (Exception e) { failure = e; }
            Profile complete = loaded; Exception error = failure;
            SwingUtilities.invokeLater(() -> {
                busy = false; worker = null;
                if (closed) return;
                if (error == null) {
                    profile = complete; Scope s = profile.scope();
                    profileText.setText(text("profile") + ": " + path.getFileName() + "\n" + s.manufacturer() + " · " + s.model()
                            + " · " + s.card() + "\n" + text("port") + ": " + s.port() + " · " + text("firmware") + ": " + s.firmware());
                } else {
                    profileText.setText(text("chooseProfile"));
                    status.setText(text(error instanceof IOException ? "readError" : "profileError") + "\n" + path.getFileName());
                }
                updateButtons();
            });
        }, "AVE-Signal-file");
        task.setDaemon(true); worker = task; task.start();
    }
    private double value(String key, double min, double max, boolean integer) {
        JTextField f = fields.get(key); String raw = f.getText(); Double n = raw.length() <= 128 ? MathExpr.tryEval(raw) : null;
        if (n == null || !Double.isFinite(n) || n < min || n > max || integer && n != Math.rint(n)) {
            f.requestFocusInWindow();
            throw new IllegalArgumentException(text(key) + ": " + text(integer ? "integerRange" : "numberRange") + " " + numbers.format(min) + "–" + numbers.format(max));
        }
        return n;
    }
    private void calculate() {
        if (closed || busy || profile == null) return;
        invalidateResult();
        try {
            int width = (int) value("width", 1, 65535, true), height = (int) value("height", 1, 65535, true);
            double refresh = value("refresh", 0.001, 1000, false);
            boolean custom = standard.getSelectedItem() == Standard.CUSTOM;
            int hb = custom ? (int) value("hBlank", 0, 65535, true) : 0, vb = custom ? (int) value("vBlank", 0, 65535, true) : 0;
            int depth = (int) value("depth", 1, 32, true);
            Timing t = VideoTimingCalc.compute((Standard) standard.getSelectedItem(), new Input(width, height, refresh, false, false, false, hb, vb));
            signal = new Signal(t, new Format((ColorFormat) color.getSelectedItem(), depth, Scan.PROGRESSIVE));
            result = SignalInspector.check(signal, profile.scope(), profile);
            timing.setText(t.hActive() + " × " + t.vActive() + " · " + numbers.format(t.vFreqHz()) + " Hz\n"
                    + text("total") + ": " + t.hTotal() + " × " + t.vTotal() + "\n" + text("clock") + ": " + numbers.format(t.pixelClockHz() / 1e6) + " MHz");
            outcome.setText(text("outcome." + result.outcome()));
            for (Finding finding : result.findings()) rows.addRow(new Object[]{text("field." + finding.field()), actual(finding), limit(finding), text("state." + finding.outcome())});
            if (rows.getRowCount() > 0) findings.setRowSelectionInterval(0, 0);
        } catch (IllegalArgumentException ex) { signal = null; result = null; status.setText(ex.getMessage()); }
    }
    private String actual(Finding f) {
        Timing t = signal.timing();
        return switch (f.field()) {
            case "format" -> text("color." + signal.format().color().name()) + " / " + signal.format().bitsPerComponent() + " bit";
            case "WIDTH" -> "" + t.hActive(); case "HEIGHT" -> "" + t.vActive(); case "H_TOTAL" -> "" + t.hTotal(); case "V_TOTAL" -> "" + t.vTotal();
            case "PIXEL_CLOCK_HZ" -> numbers.format(t.pixelClockHz() / 1e6) + " MHz"; case "REFRESH_HZ" -> numbers.format(t.vFreqHz()) + " Hz";
            case "payload" -> signal.format().color() == ColorFormat.RGB_444 || signal.format().color() == ColorFormat.YUV_444
                    ? numbers.format(VideoTimingCalc.bandwidth(t, signal.format().bitsPerComponent(), signal.format().color()).peakBps() / 1e9) + " Gbit/s" : "—";
            default -> "—";
        };
    }
    private String limit(Finding f) {
        ModeLimits limits = profile.formats().get(signal.format());
        if (f.field().equals("format")) return text(limits != null ? "formatPresent" : profile.formatsExhaustive() ? "formatAbsent" : "noData");
        if (limits == null) return text("noData");
        if (f.field().equals("mode_policy")) return limits.timingPolicy() == null ? text("noData") : text("policy." + limits.timingPolicy().policy());
        if (f.field().equals("payload")) return limits.payloadBudget() == null || limits.payloadBudget().model() == PayloadModel.UNKNOWN
                ? text("noData") : "≤ " + numbers.format(limits.payloadBudget().bitsPerSecond() / 1e9) + " Gbit/s";
        try {
            Metric metric = Metric.valueOf(f.field()); Range range = limits.ranges().get(metric); if (range == null) return text("noData");
            double scale = metric == Metric.PIXEL_CLOCK_HZ ? 1e6 : 1;
            return numbers.format(range.minimum() / scale) + "–" + numbers.format(range.maximum() / scale)
                    + (metric == Metric.PIXEL_CLOCK_HZ ? " MHz" : metric == Metric.REFRESH_HZ ? " Hz" : "");
        } catch (IllegalArgumentException ignored) { return text("noData"); }
    }
    private void showSource() {
        int row = findings.getSelectedRow();
        if (result == null || row < 0 || row >= result.findings().size()) { source.setText(""); return; }
        Finding f = result.findings().get(row); Evidence e = f.evidence();
        source.setText(text("field." + f.field()) + ": " + actual(f) + " · " + text("limit") + ": " + limit(f)
                + "\n" + (e == null ? text("noData") : text("provenance." + e.provenance()) + " · " + e.revision() + "\n" + e.reference()));
        source.setCaretPosition(0);
    }
    private void guide() {
        var help = area(20); help.setText(text("guideText")); help.setCaretPosition(0);
        var scroll = new JScrollPane(help); scroll.setPreferredSize(new Dimension(630, 400));
        JOptionPane.showMessageDialog(this, scroll, text("guide"), JOptionPane.PLAIN_MESSAGE);
    }
    private static void requireEdt() { if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Swing EDT required"); }
    public void close() {
        closed = true; Thread running = worker; if (running != null) running.interrupt();
        Runnable clear = () -> { profile = null; invalidateResult(); undo.discardAllEdits(); updateButtons(); };
        if (SwingUtilities.isEventDispatchThread()) clear.run(); else SwingUtilities.invokeLater(clear);
    }
    /** Avoid retaining a Windows JAR through the global resource-bundle/URL cache. */
    private static final class LocalBundles extends ResourceBundle.Control {
        public List<String> getFormats(String baseName) { return FORMAT_PROPERTIES; }
        public Locale getFallbackLocale(String name, Locale locale) { return null; }
        public long getTimeToLive(String name, Locale locale) { return TTL_DONT_CACHE; }
        public ResourceBundle newBundle(String name, Locale locale, String format, ClassLoader loader, boolean reload) throws IOException {
            var url = loader.getResource(toResourceName(toBundleName(name, locale), "properties")); if (url == null) return null;
            var connection = url.openConnection(); connection.setUseCaches(false);
            try (var input = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) { return new PropertyResourceBundle(input); }
        }
    }
}
