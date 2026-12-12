package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.SignalFiberLegend;
import com.vjstb.ledscheme.service.SignalPortLegend;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;

/** Local draft: Cancel does not touch the model; Apply is one undo step. */
final class SignalPortLegendPanel extends JPanel {
    private final AppModel model;
    private final Scene scene;
    private final SchemaSheet sheet;
    final JCheckBox converters = new JCheckBox(text("useConverters"));
    private final List<SignalPortLegend.Input> inputs;
    private final List<SignalPortMapping> draft;
    private java.util.Map<SignalPortLegend.Source, String> draftLabels;
    private long labelRevision;
    final JTable table;
    final JTable cardTable;
    final JTable fiberTable;
    private final java.util.Map<SignalPortLegend.Source, List<String>> screens;
    private final java.util.Map<SignalFiberLegend.Row, String> usage = new java.util.HashMap<>();
    final JTabbedPane tabs = new JTabbedPane();
    private final List<SignalCardMapping> cards;
    private SignalPortLegend.CardPlan plan;
    private final java.util.Map<SignalPortLegend.CardKey, String> status = new java.util.HashMap<>();
    private final String directCard = text("directCard");
    private final String inherit = text("inherit");
    final JButton opticalBlock = new JButton(text("blockAction"));
    private final String direct = text("direct");

    SignalPortLegendPanel(AppModel model, SchemaSheet sheet) {
        super(new BorderLayout(8, 8));
        this.model = model;
        this.scene = model.getCurrentScene();
        this.sheet = sheet;
        this.inputs = new ArrayList<>(SignalPortLegend.inputs(model, scene));
        this.cards = new ArrayList<>(sheet.getSignalCardMappings());
        this.draft = new ArrayList<>(sheet.getSignalPortMappings());
        this.screens = SignalFiberLegend.screens(model, scene);
        // Deleted/reconfigured sources remain visible and removable, rather than disappearing from the draft.
        for (SignalPortMapping mapping : draft) {
            if (mapping != null && inputs.stream().noneMatch(i -> i.source().equals(SignalPortLegend.source(mapping))))
                inputs.add(new SignalPortLegend.Input(SignalPortLegend.source(mapping), text("missingSource")));
        }
        updateDraftLabels();
        converters.setSelected(sheet.isConverterPortLegend());
        converters.setToolTipText(text("help"));
        JPanel top = new JPanel(new BorderLayout(0, 6));
        top.add(converters, BorderLayout.NORTH);
        top.add(new JLabel(text("scope", sheet.getName())), BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);
        table = new JTable(new AbstractTableModel() {
            @Override public int getRowCount() { return inputs.size(); }
            @Override public int getColumnCount() { return 3; }
            @Override public String getColumnName(int col) { return text(new String[]{"path", "source", "output"}[col]); }
            @Override public Object getValueAt(int row, int col) {
                var input = inputs.get(row);
                if (col == 0) return input.source().backup() ? "Backup" : "Main";
                if (col == 1) return input.label();
                if (labelRevision != model.signalLegendRevision()) updateDraftLabels();
                return draftLabels.getOrDefault(input.source(), direct);
            }
            @Override public boolean isCellEditable(int row, int col) { return col == 2 && converters.isSelected(); }
            @Override public void setValueAt(Object value, int row, int col) {
                if (col != 2 || !(value instanceof SignalPortLegend.Output)
                        && !direct.equals(value) && !inherit.equals(value)) return;
                var source = inputs.get(row).source();
                draft.removeIf(m -> m != null && SignalPortLegend.source(m).equals(source));
                if (value instanceof SignalPortLegend.Output output) draft.add(output.mapping(source));
                var mapping = rule(plan.owners().get(source));
                if (mapping != null) {
                    int i = cards.indexOf(mapping);
                    cards.set(i, mapping.withDirect(SignalPortLegend.direct(source), direct.equals(value)));
                }
                refreshDraft();
            }
        }) {
            @Override public String getToolTipText(java.awt.event.MouseEvent event) {
                int row = rowAtPoint(event.getPoint()), col = columnAtPoint(event.getPoint());
                return row >= 0 && col >= 0 ? getValueAt(row, col).toString() : text("help");
            }
            @Override public TableCellEditor getCellEditor(int row, int col) {
                if (col != 2) return super.getCellEditor(row, col);
                JComboBox<Object> combo = new JComboBox<>();
                var source = inputs.get(row).source();
                String value = getValueAt(row, col).toString();
                var mapping = rule(plan.owners().get(source));
                if (mapping != null) {
                    boolean inherited = mappings(source).isEmpty() && !mapping.direct().contains(SignalPortLegend.direct(source));
                    combo.addItem(inherited && !value.equals(direct) ? value : inherit);
                }
                combo.addItem(direct);
                for (var output : choices(row)) combo.addItem(output);
                if (value.equals(text("unavailable")) && !value.equals(combo.getSelectedItem())) combo.addItem(value);
                return editor(combo);
            }
        };
        table.setRowHeight(Math.max(table.getRowHeight(), Math.max(28, table.getFont().getSize() * 2)));
        table.getColumnModel().getColumn(0).setPreferredWidth(60);
        table.getColumnModel().getColumn(1).setPreferredWidth(280);
        table.getColumnModel().getColumn(2).setPreferredWidth(450);
        int width = Math.min(1150, Math.max(840, table.getFont().getSize() * 64));
        table.setPreferredScrollableViewportSize(new Dimension(width, 320));
        table.getAccessibleContext().setAccessibleName(text("settings"));
        table.setToolTipText(text("help"));
        table.getTableHeader().setReorderingAllowed(false);
        cardTable = createCardTable();
        fiberTable = createFiberTable();
        converters.addActionListener(e -> {
            stopEditing();
            table.repaint();
            cardTable.repaint();
            fiberTable.repaint();
        });
        JScrollPane byCard = new JScrollPane(cardTable);
        byCard.setColumnHeaderView(cardTable.getTableHeader());
        JScrollPane byPort = new JScrollPane(table);
        byPort.setColumnHeaderView(table.getTableHeader());
        tabs.addTab(text("byCard"), byCard);
        JScrollPane byFiber = new JScrollPane(fiberTable);
        byFiber.setColumnHeaderView(fiberTable.getTableHeader());
        if (!plan.fibers().isEmpty()) tabs.addTab(text("byFiber"), byFiber);
        tabs.addTab(text("byPort"), byPort);
        add(tabs, BorderLayout.CENTER);
        JButton reset = new JButton(text("reset"));
        reset.addActionListener(e -> {
            if (table.isEditing()) table.getCellEditor().cancelCellEditing();
            if (cardTable.isEditing()) cardTable.getCellEditor().cancelCellEditing();
            if (fiberTable.isEditing()) fiberTable.getCellEditor().cancelCellEditing();
            draft.clear();
            cards.clear();
            refreshDraft();
        });
        JPanel footer = new JPanel(new BorderLayout(0, 5));
        JLabel hint = new JLabel(text(plan.rows().isEmpty() ? "emptyCards" : "cardHint"));
        footer.add(hint, BorderLayout.CENTER);
        opticalBlock.setVisible(false);
        tabs.addChangeListener(e -> {
            stopEditing();
            boolean ports = tabs.getSelectedComponent() == byPort;
            hint.setText(text(tabs.getSelectedComponent() == byFiber ? "fiberHint" : ports ? inputs.isEmpty() ? "empty" : "hint"
                    : plan.rows().isEmpty() ? "emptyCards" : "cardHint"));
            opticalBlock.setVisible(ports);
        });
        JPanel actions = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 8, 0));
        opticalBlock.setToolTipText(text("blockHelp"));
        opticalBlock.setEnabled(false);
        table.getSelectionModel().addListSelectionListener(e ->
                opticalBlock.setEnabled(converters.isSelected() && table.getSelectedRow() >= 0));
        converters.addActionListener(e ->
                opticalBlock.setEnabled(converters.isSelected() && table.getSelectedRow() >= 0));
        opticalBlock.addActionListener(e -> {
            try {
                var block = prepareOpticalBlock();
                if (JOptionPane.showConfirmDialog(this,
                        text("blockConfirm", block.from(), block.to(), block.assigned()), text("blockAction"),
                        JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.OK_OPTION)
                    acceptOpticalBlock(block);
            } catch (IllegalArgumentException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), text("blockAction"), JOptionPane.ERROR_MESSAGE);
            }
        });
        actions.add(opticalBlock); actions.add(reset);
        footer.add(actions, BorderLayout.SOUTH);
        add(footer, BorderLayout.SOUTH);
    }

    SignalPortLegend.BlockAssignment prepareOpticalBlock() {
        if (table.isEditing() && !table.getCellEditor().stopCellEditing())
            throw new IllegalArgumentException(text("blockSelection"));
        int row = table.getSelectedRow();
        if (!converters.isSelected() || row < 0) throw new IllegalArgumentException(text("blockSelection"));
        var selected = plan.effective().stream().filter(java.util.Objects::nonNull)
                .filter(m -> SignalPortLegend.source(m).equals(inputs.get(row).source())).toList();
        if (selected.size() != 1) throw new IllegalArgumentException(text("blockSelection"));
        return SignalPortLegend.opticalBlock(model, scene, sheet.getId(), selected.get(0), draft);
    }

    void acceptOpticalBlock(SignalPortLegend.BlockAssignment block) {
        draft.clear(); draft.addAll(block.mappings());
        refreshDraft();
    }

    private JTable createCardTable() {
        JTable result = new JTable(new AbstractTableModel() {
            @Override public int getRowCount() { return plan.rows().size(); }
            @Override public int getColumnCount() { return 3; }
            @Override public String getColumnName(int col) {
                return text(new String[]{"controllerCard", "converterCard", "exceptions"}[col]);
            }
            @Override public Object getValueAt(int row, int col) {
                var item = plan.rows().get(row);
                if (col == 0) return item.label();
                if (col == 2) return status.getOrDefault(item.key(), "—");
                var mapping = rule(item.key());
                if (mapping == null || mapping.upstreamEdgeId() == null) return directCard;
                return item.choices().stream().filter(c -> c.matches(mapping)).map(Object::toString)
                        .findFirst().orElse(text("unavailable"));
            }
            @Override public boolean isCellEditable(int row, int col) { return col == 1 && converters.isSelected(); }
            @Override public void setValueAt(Object value, int row, int col) {
                if (col != 1 || !(value instanceof SignalPortLegend.CardTarget) && !directCard.equals(value)) return;
                var key = plan.rows().get(row).key();
                var old = rule(key);
                if (value instanceof SignalPortLegend.CardTarget t && old != null && t.matches(old)) return;
                cards.removeIf(key::matches);
                if (value instanceof SignalPortLegend.CardTarget t) {
                    cards.add(t.mapping(key, old == null ? List.of() : old.direct())
                            .withFibers(old == null ? List.of() : old.fibers()));
                } else if (old != null && !old.fibers().isEmpty() && !plan.rows().get(row).choices().isEmpty()) {
                    cards.add(new SignalCardMapping(key.controllerId(), key.sourceCardId(), null, null, null,
                            old.direct(), old.fibers()));
                }
                refreshDraft();
            }
        }) {
            @Override public String getToolTipText(java.awt.event.MouseEvent e) {
                int row = rowAtPoint(e.getPoint()), col = columnAtPoint(e.getPoint());
                if (row < 0 || col < 0) return text("cardHint");
                if (col == 1 && plan.rows().get(row).choices().isEmpty()) return text("noLinks");
                return getValueAt(row, col).toString();
            }
            @Override public TableCellEditor getCellEditor(int row, int col) {
                if (col != 1) return super.getCellEditor(row, col);
                var item = plan.rows().get(row);
                var combo = new JComboBox<Object>();
                combo.addItem(directCard);
                for (var c : item.choices()) combo.addItem(c);
                String current = getValueAt(row, col).toString();
                if (current.equals(text("unavailable"))) combo.addItem(current);
                return editor(combo);
            }
        };
        result.getTableHeader().setReorderingAllowed(false);
        result.setRowHeight(Math.max(result.getRowHeight(), Math.max(30, result.getFont().getSize() * 2)));
        result.getColumnModel().getColumn(0).setPreferredWidth(295);
        result.getColumnModel().getColumn(1).setPreferredWidth(385);
        result.getColumnModel().getColumn(2).setPreferredWidth(160);
        result.setPreferredScrollableViewportSize(table.getPreferredScrollableViewportSize());
        result.getAccessibleContext().setAccessibleName(text("byCard"));
        result.setToolTipText(text("cardHint"));
        return result;
    }

    private String fiberDefault(SignalFiberLegend.Row item) {
        return item.inherited() == null ? text("useCard") : text("fiberDefault", item.inherited().label());
    }

    private String fiberValue(SignalFiberLegend.Row item) {
        if (item.missing()) return text("unavailable");
        if (item.selected() != null) {
            if (item.selected().direct()) return directCard;
            return item.choice() == null ? text("unavailable") : item.choice().label();
        }
        var card = rule(item.key());
        if (card == null || card.upstreamEdgeId() == null) return directCard;
        return plan.invalidCards().contains(item.key()) ? text("unavailable") : fiberDefault(item);
    }

    private String fiberProblem(SignalFiberLegend.Row item) {
        return item.choice() == null ? text("fiberMissing", item.label())
                : text("fiberConflict", item.choice().label());
    }

    private JTable createFiberTable() {
        JTable result = new JTable(new AbstractTableModel() {
            @Override public int getRowCount() { return plan.fibers().size(); }
            @Override public int getColumnCount() { return 3; }
            @Override public String getColumnName(int col) {
                return text(new String[]{"fiberSource","fiberUsage","fiberTarget"}[col]);
            }
            @Override public Object getValueAt(int row, int col) {
                var item = plan.fibers().get(row);
                if (col == 0) return item.label();
                if (col == 1) return usage.getOrDefault(item, "—");
                return fiberValue(item);
            }
            @Override public boolean isCellEditable(int r, int c) { return c == 2 && converters.isSelected(); }
            @Override public void setValueAt(Object value, int row, int col) {
                var item = plan.fibers().get(row);
                if (col != 2 || !(value instanceof SignalFiberLegend.Choice)
                        && !directCard.equals(value) && !fiberDefault(item).equals(value)) return;
                if (value.toString().equals(fiberValue(item))) return;
                var key = item.key();
                var old = rule(key);
                if (old == null) old = new SignalCardMapping(key.controllerId(), key.sourceCardId(), null, null, null, List.of());
                var next = new ArrayList<>(old.fibers());
                if (item.selected() != null) next.remove(item.selected());
                if (value instanceof SignalFiberLegend.Choice choice) next.add(choice.mapping());
                else if (directCard.equals(value) && !item.missing()) next.add(SignalCardMapping.Fiber.controller(item.block()));
                cards.removeIf(key::matches);
                if (!next.isEmpty() || old.upstreamEdgeId() != null || !old.direct().isEmpty()) cards.add(old.withFibers(next));
                refreshDraft();
            }
        }) {
            @Override public String getToolTipText(java.awt.event.MouseEvent e) {
                int r = rowAtPoint(e.getPoint()), c = columnAtPoint(e.getPoint());
                if (r < 0 || c < 0) return text("fiberHint");
                var item = plan.fibers().get(r);
                if (plan.conflicts().contains(item)) return fiberProblem(item);
                if (c == 2 && item.choices().isEmpty()) return text("noLinks");
                if (c == 0) return plan.rows().stream().filter(card -> card.key().equals(item.key()))
                        .findFirst().orElseThrow().label();
                return getValueAt(r,c).toString();
            }
            @Override public TableCellEditor getCellEditor(int row, int col) {
                if (col != 2) return super.getCellEditor(row, col);
                var item = plan.fibers().get(row);
                var combo = new JComboBox<Object>();
                combo.addItem(fiberDefault(item));
                if (!item.missing()) combo.addItem(directCard);
                item.choices().forEach(combo::addItem);
                String current = fiberValue(item);
                if (current.equals(text("unavailable"))) combo.addItem(current);
                return editor(combo);
            }
        };
        result.getTableHeader().setReorderingAllowed(false);
        result.setRowHeight(cardTable.getRowHeight());
        result.getColumnModel().getColumn(0).setPreferredWidth(276);
        result.getColumnModel().getColumn(1).setPreferredWidth(235);
        result.getColumnModel().getColumn(2).setPreferredWidth(389);
        result.setPreferredScrollableViewportSize(table.getPreferredScrollableViewportSize());
        result.getAccessibleContext().setAccessibleName(text("byFiber"));
        result.setToolTipText(text("fiberHint"));
        return result;
    }

    private static TableCellEditor editor(JComboBox<Object> combo) {
        return new DefaultCellEditor(combo) {
            @Override public Component getTableCellEditorComponent(JTable t, Object v, boolean selected, int r, int c) {
                super.getTableCellEditorComponent(t, v, selected, r, c);
                for (int i = 0; i < combo.getItemCount(); i++) {
                    if (combo.getItemAt(i).toString().equals(v.toString())) { combo.setSelectedIndex(i); break; }
                }
                return combo;
            }
        };
    }

    private boolean stopEditing() {
        return (!table.isEditing() || table.getCellEditor().stopCellEditing())
                && (!fiberTable.isEditing() || fiberTable.getCellEditor().stopCellEditing())
                && (!cardTable.isEditing() || cardTable.getCellEditor().stopCellEditing());
    }

    private SignalCardMapping rule(SignalPortLegend.CardKey key) {
        return key == null ? null : cards.stream().filter(key::matches).findFirst().orElse(null);
    }

    private void refreshDraft() {
        int count = plan.rows().size();
        int fiberCount = plan.fibers().size();
        updateDraftLabels();
        var fiberModel = (AbstractTableModel) fiberTable.getModel();
        if (fiberCount != plan.fibers().size()) fiberModel.fireTableDataChanged();
        else if (fiberCount > 0) fiberModel.fireTableRowsUpdated(0, fiberCount - 1);
        var model = (AbstractTableModel) cardTable.getModel();
        if (count != plan.rows().size()) model.fireTableDataChanged();
        else if (count > 0) model.fireTableRowsUpdated(0, count - 1);
        if (!inputs.isEmpty()) ((AbstractTableModel) table.getModel()).fireTableRowsUpdated(0, inputs.size() - 1);
    }

    private void updateDraftLabels() {
        plan = SignalPortLegend.cardPlan(model, scene, sheet.getId(), cards, draft);
        var labels = SignalPortLegend.draftLabels(model, scene, sheet.getId(), plan.effective());
        draftLabels = new java.util.HashMap<>(labels);
        String missing = text("unavailable");
        for (var source : plan.unavailable()) draftLabels.put(source, missing);
        status.clear();
        var counts = new java.util.HashMap<SignalPortLegend.CardKey, Integer>();
        var conflicts = new java.util.HashSet<>(plan.invalidCards());
        usage.clear();
        var names = new java.util.HashMap<SignalFiberLegend.Row, java.util.Set<String>>();
        var roles = new java.util.HashMap<SignalFiberLegend.Row, Integer>();
        for (var input : inputs) {
            var source = input.source();
            var key = plan.owners().get(source);
            if (key == null) continue;
            var mapping = rule(key);
            var fiber = plan.bySource().get(source);
            if (fiber != null) {
                names.computeIfAbsent(fiber, k -> new java.util.LinkedHashSet<>()).addAll(screens.getOrDefault(source,List.of()));
                roles.merge(fiber, source.backup() ? 2 : 1, (a,b) -> a | b);
            }
            String label = draftLabels.get(source);
            if (missing.equals(label)) conflicts.add(key);
            if (!mappings(source).isEmpty() || mapping != null && mapping.direct().contains(SignalPortLegend.direct(source)))
                counts.merge(key, 1, Integer::sum);
            else if (label != null && !missing.equals(label)) draftLabels.put(source,
                    text(fiber != null && fiber.selected() != null ? "fiberOverride" : "inherited", label));
        }
        counts.forEach((key, count) -> status.put(key, count.toString()));
        roles.forEach((row, role) -> usage.put(row, String.join(", ", names.get(row)) + " · "
                + (role == 1 ? "Main" : role == 2 ? "Backup" : "Main + Backup")));
        for (var card : cards) if (!card.fibers().isEmpty()) {
            var key = new SignalPortLegend.CardKey(card.controllerId(), card.sourceCardId());
            status.put(key, text("fiberCount", card.fibers().size())
                    + (counts.containsKey(key) ? " · " + counts.get(key) : ""));
        }
        for (var key : conflicts) status.put(key, text("checkPorts"));
        for (var row : plan.conflicts()) {
            usage.compute(row, (r,s) -> s == null ? text("checkFiber") : "⚠ " + s);
            status.put(row.key(), text("checkFiber"));
        }
        for (var row : plan.rows()) if (row.choices().isEmpty()) status.putIfAbsent(row.key(), text("noLinksShort"));
        labelRevision = model.signalLegendRevision();
    }

    List<SignalPortLegend.Output> choices(int row) {
        return SignalPortLegend.outputs(model, scene, sheet.getId(), inputs.get(row).source());
    }
    private List<SignalPortMapping> mappings(SignalPortLegend.Source source) {
        return draft.stream().filter(java.util.Objects::nonNull).filter(m -> SignalPortLegend.source(m).equals(source)).toList();
    }
    void apply() {
        if (!stopEditing()) throw new IllegalArgumentException(text("invalid"));
        if (converters.isSelected()) {
            for (var row : plan.rows()) if (plan.invalidCards().contains(row.key())) {
                tabs.setSelectedIndex(0);
                int index = plan.rows().indexOf(row);
                cardTable.changeSelection(index, 1, false, false);
                throw new IllegalArgumentException(text("cardConflict", row.label()));
            }
            for (int i = 0; i < plan.fibers().size(); i++) {
                var row = plan.fibers().get(i);
                if (!plan.conflicts().contains(row)) continue;
                tabs.setSelectedIndex(tabs.indexOfTab(text("byFiber")));
                fiberTable.changeSelection(i, 2, false, false);
                throw new IllegalArgumentException(fiberProblem(row));
            }
        }
        model.setSignalPortLegend(sheet, converters.isSelected(), draft, cards);
    }
    static void show(Component parent, AppModel model) {
        SchemaSheet sheet = model.currentSchemaSheet(SchemaMode.SIGNAL);
        if (sheet == null) return;
        SignalPortLegendPanel panel = new SignalPortLegendPanel(model, sheet);
        while (JOptionPane.showConfirmDialog(parent, panel, text("settings"),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try { panel.apply(); return; }
            catch (IllegalArgumentException ex) { JOptionPane.showMessageDialog(parent, ex.getMessage(),
                    text("settings"), JOptionPane.ERROR_MESSAGE); }
        }
    }
    private static String text(String key, Object... args) { return UiText.get("portLegend", key, args); }
}
