package com.vjstb.ledscheme.signalui;

import com.vjstb.ledscheme.addon.AddonHost;
import com.vjstb.ledscheme.addon.ProjectReadView.*;
import com.vjstb.ledscheme.devicesignal.SignalInspector.*;
import com.vjstb.ledscheme.devicesignal.SignalRoute;
import com.vjstb.ledscheme.devicesignal.SignalRoute.*;
import com.vjstb.ledscheme.ui.MathExpr;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.*;
import java.util.List;
import java.util.function.Function;
import javax.swing.*;
import javax.swing.table.*;
import javax.swing.undo.UndoManager;

/** Explicit local route analysis; project changes discard the draft rather than rebinding profiles by name. */
public final class SignalRoutePanel extends JPanel implements AutoCloseable {
    public interface OutputDialog { Signal choose(Component owner, Signal initial, Locale locale, Function<String,String> text); }
    private record Choice<T>(T value, String label) { public String toString() { return label; } }
    private record Draft(List<Hop> hops, List<Selection> selections) {
        Draft { hops = List.copyOf(hops); selections = List.copyOf(selections); }
    }
    private final SignalPanel parent;
    private final OutputDialog outputs;
    private final SignalProjectSession session;
    private final SignalTimingForm sourceForm;
    private final JComboBox<Choice<Sheet>> sheets = new JComboBox<>();
    private final JComboBox<Choice<SignalEdge>> edges = new JComboBox<>();
    private final JCheckBox reversed;
    private final JTextField startOrdinal = new JTextField("1", 4), endOrdinal = new JTextField("1", 4);
    private final JTextArea status = area(2), detail = area(3), outcome = area(2), findingDetail = area(3);
    private final DefaultTableModel hopRows, endpointRows, resultRows;
    private final JTable hopTable, endpoints, results;
    private final JTabbedPane tabs = new JTabbedPane();
    private final Map<String,JButton> buttons = new LinkedHashMap<>();
    private final Deque<Draft> undo = new ArrayDeque<>();
    private final List<UndoManager> socketUndo = new ArrayList<>();
    private SignalTopology topology;
    private List<Hop> hops = List.of();
    private List<Selection> selections = List.of();
    private List<Finding> shownFindings = List.of();
    private Result result;
    private boolean started, closed, updating;

    SignalRoutePanel(SignalPanel parent, AddonHost host, OutputDialog outputs) {
        super(new BorderLayout(12, 8)); this.parent = parent; this.outputs = outputs == null ? SignalRoutePanel::outputDialog : outputs;
        setName("route"); tabs.setName("routePlanTabs"); session = new SignalProjectSession(host, this::projectChanged);
        sourceForm = new SignalTimingForm(parent.locale(), parent::text, () -> { invalidateResult(); updateButtons(); }); sourceForm.setName("routeSource");
        sourceForm.setBorder(BorderFactory.createTitledBorder(text("routeSourceSignal")));
        var left = new JPanel(new BorderLayout(0, 8)); left.setPreferredSize(new Dimension(320, 420)); left.add(sourceForm, BorderLayout.NORTH);
        var calculate = new JPanel(new GridLayout(1, 2, 8, 0)); calculate.add(button("routeCalculate", this::calculate));
        calculate.add(button("routeUndoInput", sourceForm::undo)); left.add(calculate, BorderLayout.SOUTH); add(left, BorderLayout.WEST);
        reversed = new JCheckBox(text("routeReverse")); reversed.setName("routeReverse");
        plainCombo(sheets); plainCombo(edges); label(sheets, "routeSheet"); label(edges, "routeEdge");
        label(startOrdinal, "routeStart"); label(endOrdinal, "routeEnd"); startOrdinal.setToolTipText(text("expressionHint")); endOrdinal.setToolTipText(text("expressionHint"));
        for (JTextField field : List.of(startOrdinal, endOrdinal)) {
            var history = new UndoManager(); history.setLimit(100); socketUndo.add(history); field.getDocument().addUndoableEditListener(history);
            field.getInputMap().put(KeyStroke.getKeyStroke("control Z"), "undoSocket");
            field.getActionMap().put("undoSocket", new AbstractAction() { public void actionPerformed(ActionEvent e) { if (!closed && history.canUndo()) history.undo(); } });
        }
        var builder = new JPanel(new GridBagLayout());
        row(builder, 0, label(sheets, "routeSheet"), sheets, button("routeRefresh", session::refresh));
        row(builder, 1, label(edges, "routeEdge"), edges, reversed);
        var sockets = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        sockets.add(label(startOrdinal, "routeStart")); sockets.add(startOrdinal); sockets.add(label(endOrdinal, "routeEnd")); sockets.add(endOrdinal);
        row(builder, 2, new JLabel(text("routeSockets")), sockets, button("routeAdd", this::addHop));
        var edits = new JPanel(new GridLayout(1, 3, 6, 0)); edits.add(button("routeRemove", this::removeHop)); edits.add(button("routeClear", this::clear)); edits.add(button("routeUndo", this::undo));
        var planTop = new JPanel(new BorderLayout(0, 8)); planTop.add(builder, BorderLayout.NORTH);
        hopRows = rows("routeFrom", "routeTo"); hopTable = table(hopRows, "routeHops");
        var hopScroll = scroll(hopTable); hopScroll.setPreferredSize(new Dimension(500, 65)); planTop.add(hopScroll, BorderLayout.CENTER); planTop.add(edits, BorderLayout.SOUTH);
        endpointRows = rows("routeEndpoint", "routeProfile", "routeTransfer"); endpoints = table(endpointRows, "routeEndpoints");
        endpoints.getSelectionModel().addListSelectionListener(e -> { showEndpoint(); updateButtons(); });
        var bindingButtons = new JPanel(new GridLayout(2, 3, 6, 6));
        for (String key : List.of("routeBind", "routeUnbind", "routeUnknown", "routePass", "routeOutput")) {
            Runnable action = switch (key) {
                case "routeBind" -> () -> bind(true); case "routeUnbind" -> () -> bind(false);
                case "routeUnknown" -> () -> transfer(Transfer.unknown());
                case "routePass" -> () -> transfer(new Transfer(Forwarding.PASSTHROUGH, null, association()));
                default -> this::output;
            }; bindingButtons.add(button(key, action));
        }
        var endpointPanel = new JPanel(new BorderLayout(0, 6)); endpointPanel.add(scroll(endpoints), BorderLayout.CENTER);
        var endpointBottom = new JPanel(new BorderLayout(0, 6)); endpointBottom.add(bindingButtons, BorderLayout.NORTH); endpointBottom.add(new JScrollPane(detail), BorderLayout.CENTER);
        endpointPanel.add(endpointBottom, BorderLayout.SOUTH);
        planTop.setMinimumSize(new Dimension(0, 170)); endpointPanel.setMinimumSize(new Dimension(0, 210));
        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, planTop, endpointPanel); split.setResizeWeight(0.3); split.setDividerLocation(185);
        tabs.addTab(text("routePlan"), split);
        resultRows = rows("routeEndpoint", "parameter", "result"); results = table(resultRows, "routeResults");
        results.getSelectionModel().addListSelectionListener(e -> showFinding());
        var resultPanel = new JPanel(new BorderLayout(0, 8)); resultPanel.add(outcome, BorderLayout.NORTH); resultPanel.add(scroll(results), BorderLayout.CENTER);
        resultPanel.add(new JScrollPane(findingDetail), BorderLayout.SOUTH); tabs.addTab(text("results"), resultPanel);
        add(tabs, BorderLayout.CENTER); status.setName("routeStatus"); SignalPanel.collapseWhenEmpty(status); add(status, BorderLayout.SOUTH);
        sheets.addActionListener(e -> { if (!updating) sheetChanged(); });
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("control Z"), "undoRoute");
        getActionMap().put("undoRoute", new AbstractAction() { public void actionPerformed(ActionEvent e) { undo(); } });
        for (var entry : Map.of(status, "status", detail, "routeEndpoint", outcome, "result", findingDetail, "source").entrySet()) entry.getKey().getAccessibleContext().setAccessibleName(text(entry.getValue()));
        updateButtons();
    }
    private String text(String key) { return parent.text(key); }
    private static JTextArea area(int lines) {
        var a = new JTextArea(lines, 1); a.setEditable(false); a.setLineWrap(true); a.setWrapStyleWord(true); a.setOpaque(false);
        a.setFont(UIManager.getFont("Label.font")); a.setForeground(UIManager.getColor("Label.foreground")); return a;
    }
    private JLabel label(JComponent c, String key) { c.setName(key); var l = new JLabel(text(key)); l.setLabelFor(c); c.getAccessibleContext().setAccessibleName(l.getText()); return l; }
    private static void plainCombo(JComboBox<?> c) { var renderer = new DefaultListCellRenderer(); renderer.putClientProperty("html.disable", true); c.setRenderer(renderer); }
    private static void row(JPanel panel, int y, JComponent a, JComponent b, JComponent c) {
        int x = 0; for (JComponent component : new JComponent[]{a, b, c}) {
            var g = new GridBagConstraints(); g.gridx = x; g.gridy = y; g.insets = new Insets(3, 3, 3, 3); g.anchor = GridBagConstraints.LINE_START;
            g.weightx = x == 1 ? 1 : 0; g.fill = x == 1 ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE; panel.add(component, g); x++;
        }
    }
    private DefaultTableModel rows(String... keys) { return new DefaultTableModel(Arrays.stream(keys).map(this::text).toArray(), 0) { public boolean isCellEditable(int r, int c) { return false; } }; }
    private JTable table(DefaultTableModel model, String name) {
        var t = new JTable(model); t.setName(name); t.getAccessibleContext().setAccessibleName(text(name)); t.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        t.setRowHeight(t.getRowHeight() + 8); t.getTableHeader().setReorderingAllowed(false);
        var renderer = new DefaultTableCellRenderer(); renderer.putClientProperty("html.disable", true); t.setDefaultRenderer(Object.class, renderer); return t;
    }
    private static JScrollPane scroll(JTable table) { var s = new JScrollPane(table); s.setColumnHeaderView(table.getTableHeader()); return s; }
    private JButton button(String key, Runnable action) {
        var b = new JButton(text(key)); b.setName(key); buttons.put(key, b); b.addActionListener(e -> {
            if (closed) return;
            try { action.run(); } catch (SignalRoute.RouteException ex) { status.setText(text("routeError." + ex.code())); }
            catch (IllegalArgumentException ex) { status.setText(ex.getMessage()); }
        }); return b;
    }
    public void activate() { if (!started && !closed) { started = true; session.refresh(); } }
    public Result result() { return result; }
    public SignalTopology topology() { return topology; }
    public List<Selection> selections() { return selections; }
    void profileChanged() { updateButtons(); }
    private void projectChanged(SignalProjectSession.State state) {
        if (closed) return;
        topology = state.phase() == SignalProjectSession.Phase.READY ? state.topology() : null;
        hops = List.of(); selections = List.of(); undo.clear(); invalidateResult();
        updating = true; sheets.removeAllItems(); edges.removeAllItems();
        if (topology != null) for (Sheet sheet : topology.sheets()) sheets.addItem(new Choice<>(sheet, sheet.name() == null ? sheet.id() : sheet.name()));
        updating = false; sheetChanged();
        status.setText(switch (state.phase()) {
            case READING -> text("routeReading"); case FAILED -> text("routeHostError." + state.errorCode());
            case READY -> topology.project().sceneId() == null ? text("routeChooseProject") : topology.sheets().isEmpty() ? text("routeNoSheets") : topology.project().projectName() + " · " + topology.project().sceneName();
            default -> "";
        });
        updateButtons();
    }
    @SuppressWarnings("unchecked") private Sheet sheet() { var c = (Choice<Sheet>) sheets.getSelectedItem(); return c == null ? null : c.value(); }
    @SuppressWarnings("unchecked") private SignalEdge edge() { var c = (Choice<SignalEdge>) edges.getSelectedItem(); return c == null ? null : c.value(); }
    private void sheetChanged() {
        hops = List.of(); selections = List.of(); undo.clear(); edges.removeAllItems();
        Sheet sheet = sheet();
        if (topology != null && sheet != null) for (SignalEdge edge : topology.edges()) if (Objects.equals(edge.sheetId(), sheet.id()))
            edges.addItem(new Choice<>(edge, nodeName(edge.fromNodeId()) + " → " + nodeName(edge.toNodeId()) + " · " + Objects.toString(edge.label(), "")));
        redraw();
    }
    private Plan plan(List<Hop> selected) { return new Plan(topology.context(), topology.revision(), sheet().id(), selected); }
    private Route route() { return SignalRoute.resolve(topology, plan(hops)); }
    private String nodeName(String id) {
        if (topology == null) return Objects.toString(id, "—");
        var matches = topology.nodes().stream().filter(n -> Objects.equals(n.reference().sourceId(), id)).toList();
        return matches.size() == 1 && matches.getFirst().reference().label() != null ? matches.getFirst().reference().label() : Objects.toString(id, "—");
    }
    private String endpointName(Endpoint endpoint) {
        String port = Objects.toString(endpoint.groupId(), "—");
        if (topology != null) {
            var groups = topology.nodes().stream().filter(n -> Objects.equals(n.reference().sourceId(), endpoint.nodeId()))
                    .flatMap(n -> n.reference().ports().stream()).filter(g -> Objects.equals(g.sourceId(), endpoint.groupId())).toList();
            if (groups.size() == 1) { var g = groups.getFirst(); port = Objects.toString(g.label(), "") + " " + Objects.toString(g.connector(), "")
                    + (Set.of("IN", "OUT").contains(Objects.toString(g.direction(), "")) ? " " + text("routeDirection." + g.direction()) : ""); }
        }
        return nodeName(endpoint.nodeId()) + " / " + (endpoint.cabinetId() != null ? text("routeCabinet") + " " + endpoint.cabinetId()
                : port.strip() + " #" + Objects.toString(endpoint.ordinal(), "—"));
    }
    private int ordinal(JTextField field) {
        String raw = field.getText(); Double value = raw.length() <= 128 ? MathExpr.tryEval(raw) : null;
        if (value == null || !Double.isFinite(value) || value != Math.rint(value) || value < 1 || value > Integer.MAX_VALUE)
            throw new IllegalArgumentException(text("routeOrdinalError"));
        return value.intValue();
    }
    private void remember() { undo.push(new Draft(hops, selections)); while (undo.size() > 100) undo.removeLast(); }
    private void addHop() {
        if (topology == null || sheet() == null || edge() == null) return;
        var candidate = new ArrayList<>(hops); candidate.add(new Hop(edge().id(), reversed.isSelected(), ordinal(startOrdinal), ordinal(endOrdinal)));
        Route route = SignalRoute.resolve(topology, plan(candidate)); remember();
        var next = new ArrayList<Selection>();
        for (int i = 0; i < route.endpoints().size(); i++) {
            Endpoint endpoint = route.endpoints().get(i);
            if (i < selections.size() && selections.get(i).endpoint().equals(endpoint)) {
                Selection old = selections.get(i);
                next.add(i == selections.size() - 1 ? new Selection(endpoint, old.scope(), old.profile(), old.association(), Transfer.unknown()) : old);
            } else next.add(new Selection(endpoint, null, null, null, Transfer.unknown()));
        }
        hops = List.copyOf(candidate); selections = List.copyOf(next); redraw(); endpoints.setRowSelectionInterval(selections.size() - 2, selections.size() - 2);
    }
    private void removeHop() {
        if (hops.isEmpty()) return; remember(); hops = List.copyOf(hops.subList(0, hops.size() - 1));
        var next = new ArrayList<>(selections.subList(0, selections.size() - 2));
        if (!next.isEmpty()) { var old = next.getLast(); next.set(next.size() - 1, new Selection(old.endpoint(), old.scope(), old.profile(), old.association(), Transfer.unknown())); }
        selections = List.copyOf(next); redraw();
    }
    private void clear() { if (hops.isEmpty()) return; remember(); hops = List.of(); selections = List.of(); redraw(); }
    void undo() { if (closed || topology == null || undo.isEmpty()) return; var old = undo.pop(); hops = old.hops(); selections = old.selections(); redraw(); }
    private Evidence association() { return new Evidence("project://" + topology.project().projectId() + "/" + topology.project().sceneId() + "/signal-route", Long.toString(topology.revision()), Provenance.CALCULATED); }
    private void bind(boolean apply) {
        int i = endpoints.getSelectedRow(); if (i < 0 || i >= selections.size() || apply && parent.profile() == null) return;
        var old = selections.get(i); Profile profile = apply ? parent.profile() : null; remember();
        replace(i, new Selection(old.endpoint(), profile == null ? null : profile.scope(), profile, profile == null ? null : association(), old.transfer()));
    }
    private void transfer(Transfer value) {
        int i = endpoints.getSelectedRow(); if (i < 0 || i >= selections.size() - 1) return;
        var old = selections.get(i); remember(); replace(i, new Selection(old.endpoint(), old.scope(), old.profile(), old.association(), value));
    }
    private void output() {
        int i = endpoints.getSelectedRow(); if (i < 0 || i >= selections.size() - 1 || route().links().get(i).kind() != LinkKind.PROCESSOR) return;
        SignalTopology expected = topology; Selection endpoint = selections.get(i);
        Signal initial = endpoint.transfer().output(); if (initial == null) initial = sourceForm.readSignal();
        Signal chosen = outputs.choose(this, initial, parent.locale(), parent::text);
        // A modal editor runs a nested EDT loop: the host may invalidate the project while it is open.
        if (chosen != null && !closed && topology == expected && i < selections.size() && selections.get(i) == endpoint
                && endpoints.getSelectedRow() == i) transfer(new Transfer(Forwarding.EXPLICIT_OUTPUT, chosen, association()));
    }
    private void replace(int index, Selection value) {
        var next = new ArrayList<>(selections); next.set(index, value); selections = List.copyOf(next); redraw(); endpoints.setRowSelectionInterval(index, index);
    }
    private void redraw() {
        endpoints.clearSelection(); status.setText(""); invalidateResult(); hopRows.setRowCount(0); endpointRows.setRowCount(0);
        for (int i = 0; i < selections.size(); i += 2) hopRows.addRow(new Object[]{endpointName(selections.get(i).endpoint()), endpointName(selections.get(i + 1).endpoint())});
        for (Selection selected : selections) endpointRows.addRow(new Object[]{endpointName(selected.endpoint()), selected.profile() == null ? text("noData")
                : selected.scope().model() + " / " + selected.scope().port(), selected == selections.getLast() ? text("routeSink") : text("routeForward." + selected.transfer().forwarding())});
        detail.setText(""); updateButtons();
    }
    private void showEndpoint() {
        int i = endpoints.getSelectedRow(); if (i < 0 || i >= selections.size()) { detail.setText(""); return; }
        var selected = selections.get(i); var scope = selected.scope();
        detail.setText(endpointName(selected.endpoint()) + "\n" + (scope == null ? text("noData") : scope.manufacturer() + " · " + scope.model() + " · " + scope.card()
                + " · " + scope.port() + " · " + scope.firmware()) + "\n" + (i == selections.size() - 1 ? text("routeSink") : text("routeLink." + route().links().get(i).kind())));
        Signal output = selected.transfer().output();
        if (output != null) detail.append(" · " + output.timing().hActive() + " × " + output.timing().vActive() + " · "
                + output.timing().vFreqHz() + " Hz · " + text("color." + output.format().color().name()) + " / " + output.format().bitsPerComponent() + " bit");
        detail.setCaretPosition(0);
    }
    private void invalidateResult() { result = null; shownFindings = List.of(); if (resultRows != null) resultRows.setRowCount(0); outcome.setText(""); findingDetail.setText(""); }
    private void calculate() {
        if (topology == null || hops.isEmpty()) return; invalidateResult();
        result = SignalRoute.check(topology, plan(hops), sourceForm.readSignal(), selections);
        shownFindings = result.findings().stream().filter(f -> !f.field().endsWith("/association")).toList();
        for (Finding f : shownFindings) resultRows.addRow(new Object[]{findingEndpoint(f), fieldText(f), text("state." + f.outcome())});
        outcome.setText(text("outcome." + result.outcome())); status.setText(""); tabs.setSelectedIndex(1);
        if (!shownFindings.isEmpty()) results.setRowSelectionInterval(0, 0);
    }
    private String field(Finding finding) { String key = finding.field(); return key.substring(key.lastIndexOf('/') + 1); }
    private String fieldText(Finding f) { String key = field(f); return text(Set.of("port", "socket", "wire_count", "transfer").contains(key) ? "routeField." + key : "field." + key); }
    private String findingEndpoint(Finding f) {
        String key = f.field(); int start = key.indexOf("endpoint:");
        if (start >= 0) try { int index = Integer.parseInt(key.substring(start + 9, key.indexOf('/', start)));
            return endpointName(selections.get(index).endpoint()); } catch (RuntimeException ignored) { }
        return text("routeCable");
    }
    private void showFinding() {
        int i = results.getSelectedRow(); if (i < 0 || i >= shownFindings.size()) { findingDetail.setText(""); return; }
        Finding f = shownFindings.get(i); String key = field(f); String value = text("noData");
        if (f.detail().contains(" in [")) value = f.detail().replace(" in [", " ∈ [");
        else if (key.equals("payload") && f.detail().startsWith("Continuous component payload ")) value = f.detail().substring("Continuous component payload ".length()) + " bit/s";
        else if (key.equals("mode_policy") && (f.detail().equals("LISTED_ONLY") || f.detail().equals("CONTINUOUS_WITHIN_LIMITS"))) value = text("policy." + f.detail());
        else if (key.equals("transfer")) value = text(f.outcome() == Outcome.INSUFFICIENT_DATA ? "routeForward.UNKNOWN" : f.detail().equals("Explicit passthrough") ? "routeForward.PASSTHROUGH" : "routeForward.EXPLICIT_OUTPUT");
        else if (key.equals("format")) value = text(f.outcome() == Outcome.WITHIN_KNOWN_LIMITS ? "formatPresent" : f.outcome() == Outcome.NOT_SUPPORTED ? "formatAbsent" : "noData");
        Evidence evidence = f.evidence(); findingDetail.setText(findingEndpoint(f) + " · " + fieldText(f) + "\n" + value + "\n"
                + (evidence == null ? "" : text("provenance." + evidence.provenance()) + " · " + evidence.revision() + "\n" + evidence.reference())); findingDetail.setCaretPosition(0);
    }
    private void updateButtons() {
        boolean ready = !closed && topology != null; int i = endpoints == null ? -1 : endpoints.getSelectedRow();
        for (JButton b : buttons.values()) b.setEnabled(ready);
        buttons.get("routeRefresh").setEnabled(!closed); buttons.get("routeCalculate").setEnabled(ready && !hops.isEmpty());
        buttons.get("routeAdd").setEnabled(ready && edge() != null); buttons.get("routeRemove").setEnabled(ready && !hops.isEmpty());
        buttons.get("routeClear").setEnabled(ready && !hops.isEmpty()); buttons.get("routeUndo").setEnabled(ready && !undo.isEmpty());
        buttons.get("routeUndoInput").setEnabled(!closed && sourceForm.canUndo());
        boolean selected = ready && i >= 0 && i < selections.size();
        buttons.get("routeBind").setEnabled(selected && parent.profile() != null && !parent.busy());
        buttons.get("routeUnbind").setEnabled(selected && selections.get(i).profile() != null);
        boolean link = ready && i >= 0 && i < selections.size() - 1;
        buttons.get("routePass").setEnabled(link); buttons.get("routeUnknown").setEnabled(link);
        buttons.get("routeOutput").setEnabled(link && route().links().get(i).kind() == LinkKind.PROCESSOR);
        sheets.setEnabled(ready); edges.setEnabled(ready); reversed.setEnabled(ready); startOrdinal.setEnabled(ready); endOrdinal.setEnabled(ready);
    }
    private static Signal outputDialog(Component owner, Signal initial, Locale locale, Function<String,String> text) {
        var form = new SignalTimingForm(locale, text, () -> {}); form.setSignal(initial); var error = area(2);
        var content = new JPanel(new BorderLayout(0, 8)); content.add(form, BorderLayout.CENTER); content.add(error, BorderLayout.SOUTH);
        try {
            while (JOptionPane.showOptionDialog(owner, content, text.apply("routeOutput"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE,
                    null, new Object[]{text.apply("routeApply"), text.apply("routeCancel")}, text.apply("routeApply")) == 0) {
                try { return form.readSignal(); } catch (IllegalArgumentException invalid) { error.setText(invalid.getMessage()); }
            }
            return null;
        } finally { form.close(); }
    }
    public void close() {
        if (!SwingUtilities.isEventDispatchThread()) { SwingUtilities.invokeLater(this::close); return; }
        if (closed) return;
        closed = true; session.close(); sourceForm.close(); socketUndo.forEach(UndoManager::discardAllEdits);
        topology = null; hops = List.of(); selections = List.of(); undo.clear(); redraw();
    }
}
