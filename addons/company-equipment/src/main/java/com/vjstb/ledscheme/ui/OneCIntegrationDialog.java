package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.OneCReportWriter;
import com.vjstb.ledscheme.service.OneCSceneDemand;
import com.vjstb.ledscheme.service.SceneSpecCalc;
import com.vjstb.ledscheme.service.onec.OneCClient;
import com.vjstb.ledscheme.service.onec.OneCDemand;
import com.vjstb.ledscheme.service.onec.OneCMappingStore;
import com.vjstb.ledscheme.service.onec.OneCProtocol;
import com.vjstb.ledscheme.service.onec.OneCProtocol.*;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.io.File;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableModel;

/**
 * Инженерская сверка выбранного листа с отдельной базой 1С: карта соответствий,
 * доступность и два списка. Запросы выполняются вне EDT. Окно не меняет проект
 * и никогда не создаёт бронь; результат сбрасывается при изменении потребности.
 */
public final class OneCIntegrationDialog extends JDialog {
    private static final String DEFAULT_ENDPOINT = "http://127.0.0.1:8766";
    private final AppModel model;
    private final OneCMappingStore mappingStore;
    private final JTextField endpoint = new JTextField(DEFAULT_ENDPOINT, 35);
    private final JComboBox<SheetChoice> sheet = new JComboBox<>();
    private final JComboBox<WarehouseChoice> warehouse = new JComboBox<>();
    private final JSpinner from = dateSpinner(Instant.now().plus(1, ChronoUnit.DAYS));
    private final JSpinner to = dateSpinner(Instant.now().plus(2, ChronoUnit.DAYS));
    private final JLabel baseLabel = new JLabel(tr("legacy.noCatalogue"));
    private final JLabel status = new JLabel(" ");
    private final JTextArea notes = new JTextArea(4, 60);
    private final DemandTable demandModel = new DemandTable();
    private final JTable demand = new JTable(demandModel);
    private final DefaultTableModel resultModel = new DefaultTableModel(
            new String[]{tr("report.item"), tr("report.required"), tr("report.picking"), tr("status.shortage"), tr("ui.state")}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final JTable results = new JTable(resultModel);
    private final JButton loadCatalog = new JButton(tr("legacy.loadCatalogue"));
    private final JButton refreshDemand = new JButton(tr("ui.fromDiagram"));
    private final JButton demo = new JButton(tr("legacy.demoList"));
    private final JButton saveMapping = new JButton(tr("legacy.saveMappings"));
    private final JButton check = new JButton(tr("legacy.checkAvailability"));
    private final JButton export = new JButton(tr("legacy.saveLists"));
    private final JTabbedPane tabs = new JTabbedPane();
    private final Map<String, ItemRef> mappings = new LinkedHashMap<>();
    private List<String> extractionWarnings = List.of();
    private List<String> reportIssues = List.of();
    private Catalog catalog;
    private AvailabilityResponse lastResponse;
    private String scope = tr("legacy.noSheet");
    private String loadedEndpoint;
    private boolean busy;

    private record SheetChoice(String id, String name) { @Override public String toString() { return name; } }
    private record WarehouseChoice(Warehouse value) { @Override public String toString() { return value.name(); } }
    private record ItemChoice(ItemRef ref, String text) { @Override public String toString() { return text; } }
    private static final ItemChoice NO_MAPPING = new ItemChoice(null, tr("legacy.unmapped"));

    private static final class DemandRow {
        final OneCDemand.Line original;
        boolean included = true;
        int quantity;
        DemandRow(OneCDemand.Line line) { original = line; quantity = line.quantity(); }
    }

    public OneCIntegrationDialog(Component owner, AppModel model) {
        this(owner, model, OneCMappingStore.defaultPath());
    }

    /** Изолированное хранилище для GUI-теста, не затрагивающее настройки пользователя. */
    OneCIntegrationDialog(Component owner, AppModel model, Path mappingPath) {
        super(owner instanceof Window w ? w : owner == null ? null : SwingUtilities.getWindowAncestor(owner),
                tr("legacy.title"), ModalityType.APPLICATION_MODAL);
        this.model = model;
        this.mappingStore = new OneCMappingStore(mappingPath);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        setContentPane(root);

        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        JPanel connection = new JPanel(new BorderLayout(8, 0));
        connection.add(new JLabel(tr("legacy.endpoint")), BorderLayout.WEST);
        connection.add(endpoint, BorderLayout.CENTER);
        connection.add(loadCatalog, BorderLayout.EAST);
        top.add(connection);
        top.add(Box.createVerticalStrut(5));
        top.add(baseLabel);
        JPanel context = new JPanel(new BorderLayout(8, 0));
        context.add(new JLabel(tr("legacy.sheetScope")), BorderLayout.WEST);
        context.add(sheet, BorderLayout.CENTER);
        context.add(refreshDemand, BorderLayout.EAST);
        top.add(Box.createVerticalStrut(8));
        top.add(context);
        JPanel time = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 3));
        time.add(new JLabel(tr("report.warehouse"))); time.add(warehouse);
        warehouse.setPreferredSize(new Dimension(215, 28));
        time.add(new JLabel(tr("legacy.from"))); time.add(from); time.add(new JLabel(tr("legacy.to"))); time.add(to);
        top.add(time);
        top.add(new JLabel(tr("legacy.timeZone", ZoneId.systemDefault())));
        root.add(top, BorderLayout.NORTH);

        demand.setRowHeight(Math.max(26, demand.getRowHeight()));
        demand.setDefaultEditor(Integer.class, MathFields.integerCellEditor());
        demand.getColumnModel().getColumn(0).setMaxWidth(60);
        demand.getColumnModel().getColumn(2).setMaxWidth(95);
        demand.getColumnModel().getColumn(1).setPreferredWidth(320);
        demand.getColumnModel().getColumn(3).setPreferredWidth(330);
        demand.putClientProperty("terminateEditOnFocusLost", true);
        results.setRowHeight(Math.max(26, results.getRowHeight()));
        results.getColumnModel().getColumn(0).setPreferredWidth(320);
        JPanel demandPage = new JPanel(new BorderLayout(5, 5));
        demandPage.add(new JScrollPane(demand), BorderLayout.CENTER);
        JPanel demandActions = new JPanel(new FlowLayout(FlowLayout.LEFT));
        demandActions.add(demo); demandActions.add(saveMapping);
        demandPage.add(demandActions, BorderLayout.SOUTH);
        tabs.addTab(tr("legacy.demandTab"), demandPage);
        tabs.addTab(tr("legacy.pickingTab"), new JScrollPane(results));
        root.add(tabs, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(4, 4));
        notes.setEditable(false); notes.setLineWrap(true); notes.setWrapStyleWord(true);
        notes.setBackground(UIManager.getColor("Panel.background"));
        bottom.add(new JScrollPane(notes), BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        actions.add(check); actions.add(export);
        JButton close = new JButton(tr("ui.close")); close.addActionListener(e -> dispose()); actions.add(close);
        bottom.add(actions, BorderLayout.SOUTH);
        bottom.add(status, BorderLayout.NORTH);
        root.add(bottom, BorderLayout.SOUTH);

        loadCatalog.addActionListener(e -> loadCatalog());
        refreshDemand.addActionListener(e -> loadDemand());
        demo.addActionListener(e -> loadDemo());
        saveMapping.addActionListener(e -> saveMappings());
        check.addActionListener(e -> checkAvailability());
        export.addActionListener(e -> export());
        from.addChangeListener(e -> invalidateResult());
        to.addChangeListener(e -> invalidateResult());
        warehouse.addActionListener(e -> invalidateResult());
        sheet.addActionListener(e -> loadDemand());
        endpoint.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { changed(); }
            public void removeUpdate(DocumentEvent e) { changed(); }
            public void changedUpdate(DocumentEvent e) { changed(); }
            private void changed() {
                catalog = null; loadedEndpoint = null; warehouse.removeAllItems(); mappings.clear();
                baseLabel.setText(tr("legacy.reloadCatalogue"));
                updateItemEditor(); invalidateResult(); updateActions();
            }
        });
        fillSheets();
        updateActions();
        setMinimumSize(new Dimension(850, 570));
        setSize(1080, 740);
        setLocationRelativeTo(owner);
    }

    private static JSpinner dateSpinner(Instant time) {
        JSpinner spinner = new JSpinner(new SpinnerDateModel(Date.from(time.truncatedTo(ChronoUnit.MINUTES)), null, null, java.util.Calendar.MINUTE));
        spinner.setEditor(new JSpinner.DateEditor(spinner, "dd.MM.yyyy HH:mm"));
        spinner.setPreferredSize(new Dimension(145, 28));
        return spinner;
    }

    private void fillSheets() {
        Scene scene = model.getCurrentScene();
        if (scene != null) {
            for (SceneSpecCalc.SheetData s : SceneSpecCalc.sheetsOf(model, scene)) {
                sheet.addItem(new SheetChoice(s.sheetId(), s.mode() == SchemaMode.POWER
                        ? tr("sheet.power", s.name()) : tr("sheet.signal", s.name())));
            }
        }
        if (sheet.getItemCount() == 0) {
            notes.setText(tr("legacy.noSheets"));
        } else loadDemand();
    }

    private void loadDemand() {
        if (busy) return;
        SheetChoice selected = (SheetChoice) sheet.getSelectedItem();
        Scene scene = model.getCurrentScene();
        if (selected == null || scene == null) return;
        try {
            OneCSceneDemand.Snapshot snapshot = OneCSceneDemand.extract(model, scene, selected.id());
            scope = scene.getName() + " / " + selected.name();
            setDemand(snapshot.lines().stream().map(line -> new OneCDemand.Line(line.sourceKey(),
                    line.label(), line.quantity(), line.unit(), line.sourceIds())).toList(), snapshot.warnings());
        } catch (RuntimeException ex) { showError(tr("legacy.demandError", ex.getMessage())); }
    }

    private void loadDemo() {
        from.setValue(Date.from(Instant.parse("2026-12-01T06:00:00Z")));
        to.setValue(Date.from(Instant.parse("2026-12-03T15:00:00Z")));
        scope = tr("legacy.demoScope");
        setDemand(List.of(
                new OneCDemand.Line("demo:controller", "NovaStar MCTRL4K", 4, "pcs", List.of("demo:controller")),
                new OneCDemand.Line("demo:ethercon:20000", tr("legacy.demoCable"), 24, "pcs", List.of("demo:ethercon:20000")),
                new OneCDemand.Line("demo:display:75", tr("legacy.demoDisplay"), 2, "pcs", List.of("demo:display:75"))), List.of());
        notes.setText(tr("legacy.demoInstructions"));
    }

    private void setDemand(List<OneCDemand.Line> lines, List<String> warnings) {
        demandModel.rows.clear(); lines.forEach(l -> demandModel.rows.add(new DemandRow(l)));
        extractionWarnings = List.copyOf(warnings);
        demandModel.fireTableDataChanged(); invalidateResult();
        notes.setText(tr("legacy.scopeDescription", scope, String.join("\n", warnings)));
        setStatus(tr("legacy.mappingPrompt", lines.size()));
        updateActions();
    }

    private void loadCatalog() {
        if (!commitTable()) return;
        String address = endpoint.getText().trim();
        runWorker(() -> {
            Catalog value = new OneCClient(address).catalog();
            return new CatalogAndMapping(value, mappingStore.load(value.baseId()));
        }, result -> {
            catalog = result.catalog(); loadedEndpoint = address;
            mappings.clear(); mappings.putAll(result.mapping());
            warehouse.removeAllItems();
            catalog.warehouses().stream().filter(Warehouse::active).forEach(w -> warehouse.addItem(new WarehouseChoice(w)));
            baseLabel.setText("<html>" + escape(catalog.baseName()) + (catalog.demoData() ? tr("legacy.testData") : "") + "</html>");
            updateItemEditor(); demandModel.fireTableDataChanged(); invalidateResult();
            setStatus(tr("legacy.catalogueLoaded", catalog.items().size()));
        });
    }

    private record CatalogAndMapping(Catalog catalog, Map<String, ItemRef> mapping) {}

    private void updateItemEditor() {
        JComboBox<ItemChoice> choices = new JComboBox<>(); choices.addItem(NO_MAPPING);
        if (catalog != null) catalog.items().stream().filter(i -> i.active() && "pcs".equals(i.unit()))
                .forEach(i -> choices.addItem(new ItemChoice(i.ref(), i.displayName())));
        demand.getColumnModel().getColumn(3).setCellEditor(new DefaultCellEditor(choices));
        demandModel.fireTableDataChanged();
    }

    private void saveMappings() {
        if (catalog == null || !commitTable()) return;
        try { mappingStore.save(catalog.baseId(), mappings); setStatus(tr("legacy.mappingsSaved", catalog.baseName())); }
        catch (Exception ex) { showError(tr("legacy.saveMappingFailed", ex.getMessage())); }
    }

    private void checkAvailability() {
        if (catalog == null || !commitTable()) return;
        try {
            from.commitEdit(); to.commitEdit();
            WarehouseChoice selected = (WarehouseChoice) warehouse.getSelectedItem();
            if (selected == null) throw new IllegalArgumentException(tr("legacy.selectWarehouse"));
            List<OneCDemand.Line> lines = demandModel.rows.stream().filter(r -> r.included)
                    .map(r -> new OneCDemand.Line(r.original.sourceKey(), r.original.label(), r.quantity,
                            r.original.unit(), r.original.sourceIds())).toList();
            if (lines.isEmpty()) throw new IllegalArgumentException(tr("legacy.selectItems"));
            com.vjstb.ledscheme.model.Project project = model.getCurrentProject();
            OneCProtocol.Project projectRef = project == null
                    ? new OneCProtocol.Project("5e17f701-7cb3-451c-b291-b5602ef6b101", tr("legacy.demoProject"))
                    : new OneCProtocol.Project(project.getId(), project.getName());
            Period period = selectedPeriod();
            OneCDemand.Prepared prepared = OneCDemand.prepare(catalog, mappings, projectRef,
                    selected.value().warehouseId(), period, lines);
            List<String> issues = new ArrayList<>(extractionWarnings);
            prepared.issues().forEach(i -> issues.add(i.label() + ": " + i.message()));
            if (prepared.request() == null) {
                notes.setText(String.join("\n", issues));
                throw new IllegalArgumentException(tr("legacy.noMappedItems"));
            }
            mappingStore.save(catalog.baseId(), mappings);
            String address = loadedEndpoint;
            runWorker(() -> new OneCClient(address).availability(prepared.request()), response -> {
                lastResponse = response; reportIssues = List.copyOf(issues);
                resultModel.setRowCount(0);
                for (LineResult line : response.lines()) {
                    String name = line.itemName() == null ? line.itemId() : line.itemName();
                    if (line.variantName() != null && !line.variantName().isBlank()) name += " — " + line.variantName();
                    resultModel.addRow(new Object[]{name, line.requested(), line.toPickQuantity(), line.shortageQuantity(),
                            line.calculated() ? (line.shortageQuantity() > 0 ? tr("report.shortBy") : tr("legacy.sufficient"))
                                    : line.errors().stream().map(LineError::message).collect(java.util.stream.Collectors.joining("; "))});
                }
                notes.setText(tr("legacy.checkedResult", scope, response.snapshotAt(), String.join("\n", issues)));
                setStatus(issues.isEmpty() && "complete".equals(response.resultStatus())
                        ? tr("legacy.complete")
                        : tr("legacy.incomplete"));
                tabs.setSelectedIndex(1);
            });
        } catch (Exception ex) { invalidateResult(); showError(ex.getMessage()); }
    }

    private void export() {
        if (lastResponse == null) return;
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(tr("legacy.exportTitle"));
        chooser.setFileFilter(new FileNameExtensionFilter("Excel (*.xlsx)", "xlsx"));
        chooser.setSelectedFile(new File("AVE_TB_1C_lists.xlsx"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File file = chooser.getSelectedFile();
        if (!file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".xlsx")) file = new File(file + ".xlsx");
        if (file.exists() && JOptionPane.showConfirmDialog(this, tr("ui.confirmOverwrite"), tr("legacy.saving"),
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        try { OneCReportWriter.write(file, scope, lastResponse, reportIssues); setStatus(tr("legacy.saved", file.getName())); }
        catch (Exception ex) { showError(tr("legacy.saveFailed", ex.getMessage())); }
    }

    private boolean commitTable() { return !demand.isEditing() || demand.getCellEditor().stopCellEditing(); }

    private Period selectedPeriod() {
        return new Period(((Date) from.getValue()).toInstant().truncatedTo(ChronoUnit.SECONDS).toString(),
                ((Date) to.getValue()).toInstant().truncatedTo(ChronoUnit.SECONDS).toString());
    }

    private void invalidateResult() {
        if (lastResponse != null) notes.append(tr("legacy.stale"));
        lastResponse = null; resultModel.setRowCount(0); export.setEnabled(false);
    }

    private void updateActions() {
        loadCatalog.setEnabled(!busy); endpoint.setEnabled(!busy); sheet.setEnabled(!busy);
        refreshDemand.setEnabled(!busy && sheet.getSelectedItem() != null); demo.setEnabled(!busy);
        warehouse.setEnabled(!busy); from.setEnabled(!busy); to.setEnabled(!busy); demand.setEnabled(!busy);
        check.setEnabled(!busy && catalog != null && !demandModel.rows.isEmpty());
        saveMapping.setEnabled(!busy && catalog != null); export.setEnabled(!busy && lastResponse != null);
    }

    @FunctionalInterface private interface Work<T> { T run() throws Exception; }
    private <T> void runWorker(Work<T> work, java.util.function.Consumer<T> done) {
        busy = true; invalidateResult(); updateActions(); setStatus(tr("legacy.requesting"));
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return work.run(); }
            @Override protected void done() {
                busy = false;
                if (!isDisplayable()) return;
                try { done.accept(get()); }
                catch (Exception ex) { Throwable cause = ex.getCause() == null ? ex : ex.getCause(); showError(cause.getMessage()); }
                finally { updateActions(); }
            }
        }.execute();
    }

    private void setStatus(String text) { status.setText("<html><body style='width:760px'>" + escape(text) + "</body></html>"); }
    private void showError(String text) { setStatus(text == null ? tr("legacy.exchangeError") : text); }
    private static String escape(String text) { return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

    private final class DemandTable extends AbstractTableModel {
        final List<DemandRow> rows = new ArrayList<>();
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return 4; }
        @Override public String getColumnName(int c) { return new String[]{tr("legacy.include"), tr("legacy.aveItem"), tr("legacy.quantity"), tr("legacy.mapping")}[c]; }
        @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : c == 2 ? Integer.class : Object.class; }
        @Override public boolean isCellEditable(int row, int c) { return !busy && (c == 0 || c == 2 || c == 3 && catalog != null); }
        @Override public Object getValueAt(int r, int c) {
            DemandRow row = rows.get(r);
            if (c == 0) return row.included;
            if (c == 1) return row.original.label();
            if (c == 2) return row.quantity;
            ItemRef ref = mappings.get(row.original.sourceKey());
            if (ref == null) return NO_MAPPING;
            if (catalog != null) return catalog.items().stream().filter(i -> i.ref().equals(ref)).findFirst()
                    .map(i -> new ItemChoice(ref, i.displayName() + (i.active() ? "" : tr("legacy.inactive"))))
                    .orElse(new ItemChoice(ref, tr("legacy.absent")));
            return NO_MAPPING;
        }
        @Override public void setValueAt(Object value, int r, int c) {
            DemandRow row = rows.get(r);
            if (c == 0) row.included = Boolean.TRUE.equals(value);
            if (c == 2 && value instanceof Number n) row.quantity = n.intValue();
            if (c == 3 && value instanceof ItemChoice option) {
                if (option.ref() == null) mappings.remove(row.original.sourceKey());
                else mappings.put(row.original.sourceKey(), option.ref());
            }
            invalidateResult(); fireTableRowsUpdated(r, r);
        }
    }

    int demandCountForTest() { return demandModel.getRowCount(); }
    boolean checkingEnabledForTest() { return check.isEnabled(); }
    void loadDemoForTest() { loadDemo(); }
    Period selectedPeriodForTest() { return selectedPeriod(); }
}
