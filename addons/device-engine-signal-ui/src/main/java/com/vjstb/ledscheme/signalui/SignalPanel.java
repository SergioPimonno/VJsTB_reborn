package com.vjstb.ledscheme.signalui;

import com.vjstb.ledscheme.devicesignal.CapabilityProfileJson;
import com.vjstb.ledscheme.addon.AddonHost;
import com.vjstb.ledscheme.devicesignal.SignalInspector;
import com.vjstb.ledscheme.devicesignal.SignalInspector.*;
import com.vjstb.ledscheme.service.VideoTimingCalc;
import com.vjstb.ledscheme.service.VideoTimingCalc.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.text.NumberFormat;
import java.util.List;
import java.util.*;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.*;

/** Offline analysis of a selected profile; never treats profile metadata as observed hardware identity. */
public final class SignalPanel extends JPanel implements AutoCloseable {
    public interface FileDialog { Path choose(Component owner); }
    interface Loader { Profile read(Path path) throws Exception; }
    private final ResourceBundle strings;
    private final Locale locale;
    private final SignalRoutePanel route;
    private final JTabbedPane tabs = new JTabbedPane();
    private final FileDialog dialog;
    private final Loader loader;
    private final NumberFormat numbers;
    private final SignalTimingForm timingForm;
    private final JTextArea profileText = area(3), status = area(2), source = area(4), timing = area(2), outcome = area(2);
    private final DefaultTableModel rows;
    private final JTable findings;
    private final JButton open, calculate, undoButton;
    private Profile profile;
    private Signal signal;
    private Result result;
    private volatile Thread worker;
    private volatile boolean closed;
    private boolean busy;

    public SignalPanel(Locale locale) { this(locale, null); }
    public SignalPanel(Locale locale, FileDialog dialog) { this(locale, dialog, SignalPanel::readProfile); }
    SignalPanel(Locale locale, FileDialog dialog, Loader loader) {
        this(locale, dialog, loader, null, null);
    }
    public SignalPanel(Locale locale, FileDialog dialog, AddonHost host, SignalRoutePanel.OutputDialog outputs) {
        this(locale, dialog, SignalPanel::readProfile, host, outputs);
    }
    private SignalPanel(Locale locale, FileDialog dialog, Loader loader, AddonHost host, SignalRoutePanel.OutputDialog outputs) {
        requireEdt(); this.loader = loader; this.locale = locale;
        strings = ResourceBundle.getBundle("com.vjstb.ledscheme.signalui.messages", locale,
                SignalPanel.class.getClassLoader(), new LocalBundles());
        numbers = NumberFormat.getNumberInstance(locale); numbers.setMaximumFractionDigits(12); numbers.setGroupingUsed(false);
        this.dialog = dialog == null ? owner -> {
            var chooser = new JFileChooser(); chooser.setDialogTitle(text("open"));
            chooser.setFileFilter(new FileNameExtensionFilter(text("profileFiles"), "json"));
            return chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION ? chooser.getSelectedFile().toPath() : null;
        } : dialog;
        setLayout(new BorderLayout(12, 12)); setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        setPreferredSize(new Dimension(1040, 710));
        var top = new JPanel(new BorderLayout(8, 8));
        var title = new JLabel(text("title")); title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 5));
        var bar = new JPanel(new BorderLayout()); bar.add(title, BorderLayout.CENTER);
        var actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 8, 0));
        open = button("open", () -> { Path path = this.dialog.choose(this); if (path != null) load(path); });
        actions.add(open); actions.add(button("guide", this::guide)); bar.add(actions, BorderLayout.EAST); top.add(bar, BorderLayout.NORTH);
        profileText.setName("profile"); profileText.setText(text("chooseProfile"));
        var profileScroll = new JScrollPane(profileText); profileScroll.setBorder(null); top.add(profileScroll, BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);

        timingForm = new SignalTimingForm(locale, this::text, () -> { invalidateResult(); updateButtons(); });
        calculate = button("calculate", this::calculate); undoButton = button("undo", this::undo);
        var controls = new JPanel(new GridLayout(1, 2, 8, 0)); controls.add(calculate); controls.add(undoButton);
        var left = new JPanel(new BorderLayout(0, 8)); left.add(timingForm, BorderLayout.NORTH); left.add(timing, BorderLayout.CENTER); left.add(controls, BorderLayout.SOUTH);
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
        tabs.setName("signalTabs"); tabs.addTab(text("singleProfile"), content);
        route = host == null ? null : new SignalRoutePanel(this, host, outputs);
        if (route != null) tabs.addTab(text("routeTitle"), route);
        tabs.addChangeListener(e -> { if (route != null && tabs.getSelectedComponent() == route) route.activate(); });
        add(tabs, BorderLayout.CENTER); status.setName("status"); collapseWhenEmpty(status); add(status, BorderLayout.SOUTH);
        for (var entry : Map.of(profileText, "profile", status, "status", source, "source", timing, "timing", outcome, "result").entrySet())
            entry.getKey().getAccessibleContext().setAccessibleName(text(entry.getValue()));
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("control Z"), "undo");
        getActionMap().put("undo", new AbstractAction() { public void actionPerformed(ActionEvent e) { undo(); } });
        updateButtons();
    }

    private static JTextArea area(int lines) {
        var area = new JTextArea(lines, 1); area.setEditable(false); area.setLineWrap(true); area.setWrapStyleWord(true);
        area.setOpaque(false); area.setForeground(UIManager.getColor("Label.foreground")); area.setFont(UIManager.getFont("Label.font")); return area;
    }
    static void collapseWhenEmpty(JTextArea area) {
        area.setVisible(!area.getText().isEmpty());
        area.getDocument().addDocumentListener(new DocumentListener() {
            private void changed() { area.setVisible(!area.getText().isEmpty()); if (area.getParent() != null) area.getParent().revalidate(); }
            public void insertUpdate(DocumentEvent e) { changed(); } public void removeUpdate(DocumentEvent e) { changed(); } public void changedUpdate(DocumentEvent e) { changed(); }
        });
    }
    String text(String key) { return strings.getString(key); }
    Locale locale() { return locale; }
    public SignalRoutePanel route() { requireEdt(); return route; }
    private JButton button(String key, Runnable action) {
        var b = new JButton(text(key)); b.setName(key); b.addActionListener(e -> { if (!closed) action.run(); }); return b;
    }
    private void undo() {
        if (!closed) { if (route != null && tabs.getSelectedComponent() == route) route.undo(); else timingForm.undo(); }
    }
    private void updateButtons() {
        if (calculate == null) return;
        open.setEnabled(!closed && !busy); calculate.setEnabled(!closed && !busy && profile != null);
        undoButton.setEnabled(!closed && timingForm.canUndo());
        if (route != null) route.profileChanged();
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
    private void calculate() {
        if (closed || busy || profile == null) return;
        invalidateResult();
        try {
            signal = timingForm.readSignal(); Timing t = signal.timing();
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
        var help = area(20); help.setText(text("guideText") + (route == null ? "" : "\n\n" + text("routeGuideText"))); help.setCaretPosition(0);
        var scroll = new JScrollPane(help); scroll.setPreferredSize(new Dimension(630, 400));
        JOptionPane.showMessageDialog(this, scroll, text("guide"), JOptionPane.PLAIN_MESSAGE);
    }
    private static void requireEdt() { if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Swing EDT required"); }
    public void close() {
        closed = true; Thread running = worker; if (running != null) running.interrupt();
        Runnable clear = () -> { profile = null; invalidateResult(); timingForm.close(); if (route != null) route.close(); updateButtons(); };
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
