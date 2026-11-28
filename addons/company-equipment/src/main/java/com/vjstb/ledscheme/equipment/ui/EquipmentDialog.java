package com.vjstb.ledscheme.equipment.ui;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import static com.vjstb.ledscheme.equipment.EquipmentValues.*;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.AddonHost;
import com.vjstb.ledscheme.equipment.core.EquipmentService;
import com.vjstb.ledscheme.equipment.export.EquipmentReportWriter;
import com.vjstb.ledscheme.equipment.importer.EquipmentWorkbookReader;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/**
 * The engineer edits the same persistent draft as an API agent. Every mutation
 * submits draftRevision; a conflict retains unsaved UI input instead of silently
 * overwriting the other editor. File IO, checks and exports run outside the EDT.
 */
public final class EquipmentDialog extends JDialog {
    private final AddonHost host;
    private final EquipmentService service;
    private final JComboBox<Choice> snapshots = new JComboBox<>();
    private final JComboBox<Choice> drafts = new JComboBox<>();
    private final JComboBox<Choice> warehouses = new JComboBox<>();
    private final JLabel snapshotInfo = new JLabel(tr("ui.importPrompt"));
    private final JLabel draftInfo = new JLabel(tr("ui.draftPrompt"));
    private final JLabel status = new JLabel(" ");
    private final JTextArea notes = new JTextArea(3, 65);
    private final DemandTable demandModel = new DemandTable();
    private final JTable demand = new JTable(demandModel);
    private final javax.swing.DefaultListModel<Choice> questionModel = new javax.swing.DefaultListModel<>();
    private final JList<Choice> questions = new JList<>(questionModel);
    private final List<JButton> buttons = new ArrayList<>();
    private List<Map<String, Object>> snapshotMetadata = List.of();
    private Map<String, Object> draft = Map.of();
    private Map<String, Object> checked = Map.of();
    private final Map<String, Map<String, Object>> checkedLines = new LinkedHashMap<>();
    private JButton warehouseAction;
    private JButton findItemAction;
    private JButton removeLineAction;
    private JButton resolveAction;
    private boolean busy;
    private boolean refreshing;
    private boolean dirty;
    private final java.util.Deque<Map<String,Object>> listHistory=new java.util.ArrayDeque<>();
    private boolean restoringHistory;
    private boolean engineerSelections;
    private String rememberMappingLineId;
    private boolean replaceMapping;

    public EquipmentDialog(Window owner, AddonHost host, EquipmentService service) {
        super(owner, tr("addon.title"), ModalityType.MODELESS);
        this.host = host; this.service = service;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10)); setContentPane(root);
        JPanel top = new JPanel(); top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        JPanel source = new JPanel(new BorderLayout(6, 2));
        source.setBorder(BorderFactory.createTitledBorder(tr("ui.source")));
        JPanel snapshotRow = new JPanel(new BorderLayout(6, 0));
        snapshotRow.add(snapshots);
        JPanel snapshotActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        snapshotActions.add(button(tr("ui.importJson"), this::importSnapshot));
        snapshotActions.add(button(tr("ui.importExcel"), this::importCatalogue));
        snapshotActions.add(button("Настроить импорт", this::importMapped));
        snapshotActions.add(button(tr("ui.applyToList"), this::changeSnapshot));
        snapshotRow.add(snapshotActions, BorderLayout.EAST);
        source.add(snapshotRow); source.add(snapshotInfo, BorderLayout.SOUTH); top.add(source);
        JPanel lists = new JPanel(new BorderLayout(6, 2));
        lists.setBorder(BorderFactory.createTitledBorder(tr("ui.lists")));
        JPanel draftRow = new JPanel(new BorderLayout(6, 0));
        draftRow.add(new JLabel(tr("ui.savedList")), BorderLayout.WEST); draftRow.add(drafts);
        JPanel draftActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 2));
        draftActions.add(button(tr("ui.openSelected"), this::openDraft));
        draftActions.add(button(tr("ui.newList"), this::newDraft));
        draftActions.add(button(tr("ui.renameList"), this::renameDraft));
        draftRow.add(draftActions, BorderLayout.EAST);
        lists.add(draftRow); top.add(lists);
        JPanel warehouseRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 3));
        warehouseRow.add(new JLabel(tr("report.primaryWarehouse"))); warehouses.setPreferredSize(new Dimension(340, 27));
        warehouseRow.add(warehouses); warehouseRow.add(new JLabel(tr("ui.bookingManual")));
        root.add(top, BorderLayout.NORTH);

        demand.setSelectionMode(ListSelectionModel.SINGLE_SELECTION); demand.setRowHeight(28);
        demand.putClientProperty("terminateEditOnFocusLost", true);
        demand.setDefaultRenderer(Object.class, new StatusRenderer());
        demand.getColumnModel().getColumn(0).setPreferredWidth(260);
        demand.getColumnModel().getColumn(2).setPreferredWidth(260);
        demand.getColumnModel().getColumn(3).setPreferredWidth(150);
        JPanel listPanel = new JPanel(new BorderLayout(4, 4));
        listPanel.setBorder(BorderFactory.createTitledBorder(tr("ui.openList")));
        JPanel listHeader = new JPanel(new BorderLayout(4, 2));
        listHeader.add(draftInfo);
        listHeader.add(button(tr("ui.reload"), this::refresh), BorderLayout.EAST);
        listHeader.add(warehouseRow, BorderLayout.SOUTH);
        listPanel.add(listHeader, BorderLayout.NORTH);
        listPanel.add(new JScrollPane(demand));
        JPanel edit = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        edit.add(button(tr("ui.addLine"), this::addLine));
        edit.add(button(tr("ui.fromCatalogue"), this::addFromCatalogue));
        edit.add(button(tr("ui.fromDiagram"), this::takeFromScene));
        edit.add(javax.swing.Box.createHorizontalStrut(12));
        edit.add(new JLabel(tr("ui.forLine")));
        findItemAction = button(tr("ui.findItem"), this::chooseItem); edit.add(findItemAction);
        warehouseAction = button(tr("ui.chooseWarehouse"), this::chooseLineWarehouse); edit.add(warehouseAction);
        removeLineAction = button(tr("ui.deleteLine"), this::removeLine); edit.add(removeLineAction);
        demand.getSelectionModel().addListSelectionListener(event -> updateLineActions());
        JPanel edits = new JPanel(new java.awt.GridLayout(2, 1, 4, 4));
        edits.add(edit);
        JPanel extra = new JPanel(new FlowLayout(FlowLayout.LEFT));
        extra.add(button("Опросник площадки", this::questionnaire));
        extra.add(button("Свои типовые позиции", this::checklist));
        extra.add(button("Отменить изменения списка", this::undoList));
        edits.add(extra); listPanel.add(edits, BorderLayout.SOUTH);
        getRootPane().getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).put(javax.swing.KeyStroke.getKeyStroke("control Z"), "undoList");
        getRootPane().getActionMap().put("undoList", new javax.swing.AbstractAction(){public void actionPerformed(java.awt.event.ActionEvent e){undoList();}});
        demand.getColumnModel().getColumn(1).setCellEditor(com.vjstb.ledscheme.ui.MathFields.integerCellEditor());
        JPanel questionsPanel = new JPanel(new BorderLayout(4, 4));
        questionsPanel.setBorder(BorderFactory.createTitledBorder(tr("ui.questions")));
        questionsPanel.add(new JScrollPane(questions));
        resolveAction = button(tr("ui.answerQuestion"), this::resolveQuestion);
        JPanel questionActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        questionActions.add(resolveAction);
        questionsPanel.add(questionActions, BorderLayout.SOUTH);
        questions.addListSelectionListener(event -> updateQuestionAction());
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, listPanel, questionsPanel);
        split.setResizeWeight(.75);
        JButton questionsToggle = new JButton();
        questionsToggle.setHorizontalAlignment(javax.swing.SwingConstants.LEFT);
        int dividerSize=split.getDividerSize();
        double[] lastDivider={.75};
        Runnable updateToggle=()->questionsToggle.setText((questionsPanel.isVisible()?"▾ ":"▸ ")+tr("ui.questions")+" ("+questionModel.size()+")");
        questionsPanel.setVisible(false); split.setDividerSize(0);
        questionsToggle.addActionListener(e->{
            boolean show=!questionsPanel.isVisible();
            if(!show && split.getHeight()>0)lastDivider[0]=Math.max(.2,Math.min(.9,(double)split.getDividerLocation()/split.getHeight()));
            questionsPanel.setVisible(show);split.setDividerSize(show?dividerSize:0);
            split.setDividerLocation(show?lastDivider[0]:1.0);updateToggle.run();split.revalidate();
        });
        questionModel.addListDataListener(new javax.swing.event.ListDataListener(){
            public void intervalAdded(javax.swing.event.ListDataEvent e){updateToggle.run();}
            public void intervalRemoved(javax.swing.event.ListDataEvent e){updateToggle.run();}
            public void contentsChanged(javax.swing.event.ListDataEvent e){updateToggle.run();}
        });
        updateToggle.run();
        JPanel center=new JPanel(new BorderLayout(4,4));center.add(split);center.add(questionsToggle,BorderLayout.SOUTH);root.add(center);

        JPanel bottom = new JPanel(new BorderLayout(4, 4));
        notes.setEditable(false); notes.setLineWrap(true); notes.setWrapStyleWord(true);
        notes.setText(tr("ui.snapshotNote"));
        bottom.add(new JScrollPane(notes)); bottom.add(status, BorderLayout.NORTH);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        actions.add(button(tr("ui.saveAndCheck"), () -> saveAndCheck(tr("ui.savingAndChecking"))));
        actions.add(button(tr("ui.exportExcel"), this::export));
        actions.add(javax.swing.Box.createHorizontalStrut(12));
        JButton close = new JButton(tr("ui.close")); close.addActionListener(event -> closeWindow()); actions.add(close);
        bottom.add(actions, BorderLayout.SOUTH); root.add(bottom, BorderLayout.SOUTH);
        snapshots.addActionListener(event -> { if (!refreshing) showSnapshot(); });
        warehouses.addActionListener(event -> {
            if (!refreshing && !draft.isEmpty()) {
                if(catalogue(draft)){
                    String label=text(selected(warehouses),"reportedWarehouse");
                    if(label.isBlank())return;
                    if(JOptionPane.showConfirmDialog(this,"Назначить склад «"+label+"» всем строкам списка? Остатки другого склада потребуют проверки.","Склад списка",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
                    for(var line:demandModel.values)line.put("warehouseLabel",label);
                    demandModel.fireTableDataChanged();
                }
                engineerSelections = true; changed();
            }
        });
        setMinimumSize(new Dimension(1000, 660)); setSize(1280, 820); setLocationRelativeTo(owner);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent event) { closeWindow(); }
        });
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        refreshContext(null, null);
    }

    private JButton button(String text, Runnable action) {
        JButton button = new JButton(text); button.addActionListener(event -> action.run()); buttons.add(button); return button;
    }
    private void closeWindow() {
        if (dirty && JOptionPane.showConfirmDialog(this, tr("ui.confirmClose"),
                tr("ui.unsaved"), JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        dispose();
    }
    private void refreshContext(String snapshotId, String draftId) {
        run(tr("ui.readingData"), () -> service.call("equipment.context", Map.of()), result -> applyContext(result, snapshotId, draftId));
    }
    private void applyContext(Map<String, Object> context, String snapshotId, String draftId) {
        String wantedSnapshot = snapshotId == null ? id(snapshots, "snapshotId") : snapshotId;
        String wantedDraft = draftId == null ? id(drafts, "draftId") : draftId;
        refreshing = true;
        snapshotMetadata = rows(context.get("snapshots")); snapshots.removeAllItems();
        for (Map<String, Object> meta : snapshotMetadata) {
            Map<String, Object> project = map(meta.get("project"));
            snapshots.addItem(new Choice(meta, catalogue(meta)
                    ? tr("ui.profileChoice", text(meta, "profileId"), text(map(meta.get("source")), "name"), text(meta, "importedAt"))
                    : text(meta, "companyId") + " / " + text(project, "name") + " / " + text(meta, "snapshotAt")));
        }
        drafts.removeAllItems();
        for (Map<String, Object> meta : rows(context.get("drafts"))) {
            String name = catalogue(meta) ? tr("ui.profileName", text(meta, "profileId")) : text(map(meta.get("project")), "name");
            String own = text(meta, "name");
            drafts.addItem(new Choice(meta, tr("ui.draftChoice", own.isBlank() ? name : own, shortId(text(meta, "draftId")), text(meta, "draftRevision"))));
        }
        select(snapshots, "snapshotId", wantedSnapshot); select(drafts, "draftId", wantedDraft);
        refreshing = false; showSnapshot();
        if (draft.isEmpty()) populateWarehouses(selected(snapshots), null);
    }
    private void showSnapshot() {
        Map<String, Object> snapshot = selected(snapshots);
        Map<String, Object> project = map(snapshot.get("project"));
        Map<String, Object> period = map(snapshot.get("period"));
        if (catalogue(snapshot)) {
            Map<String, Object> source = map(snapshot.get("source"));
            snapshotInfo.setText(tr("ui.catalogueInfo", html(text(snapshot, "profileId")),
                    html(text(source, "name")), html(text(source, "sheet")), html(quantity(snapshot.get("snapshotAt")))));
            if (draft.isEmpty()) populateWarehouses(snapshot, null);
            return;
        }
        String availability = "project_period".equals(snapshot.get("availabilityBasis"))
                ? tr("ui.dateRange", html(text(period, "from")), html(text(period, "to"))) : tr("ui.asOfSnapshot");
        snapshotInfo.setText(tr("ui.snapshotInfo", html(text(project, "name")), html(text(snapshot, "snapshotAt")), availability));
        if (draft.isEmpty()) populateWarehouses(snapshot, null);
    }
    private void populateWarehouses(Map<String, Object> snapshot, String selectedId) {
        refreshing = true; warehouses.removeAllItems(); warehouses.addItem(new Choice(Map.of(), catalogue(snapshot)
                ? tr("ui.noSourceWarehouse") : tr("ui.selectPrimary")));
        for (Map<String, Object> value : rows(snapshot.get("warehouses"))) warehouses.addItem(new Choice(value, text(value, "name")));
        if(catalogue(snapshot)&&snapshot.get("reportedWarehouses") instanceof List<?> names)
            for(Object name:names)warehouses.addItem(new Choice(object("reportedWarehouse",name.toString()),name.toString()+" (из отчёта)"));
        select(warehouses, "warehouseId", selectedId); refreshing = false;
        warehouses.setEnabled(!busy && (!catalogue(snapshot)||warehouses.getItemCount()>1));
        updateLineActions();
    }
    private void undoList(){
        if(busy||draft.isEmpty())return;
        if(!dirty){
            if(listHistory.isEmpty()){message("Нет предыдущих изменений в этом окне");return;}
            Map<String,Object> before=listHistory.peekLast();Map<String,Object> params=updateParams();
            params.put("lines",before.get("lines"));params.put("primaryWarehouseId",before.get("primaryWarehouseId"));params.put("checklistAnswers",before.getOrDefault("checklistAnswers",Map.of()));params.put("confirmedByEngineer",true);
            run("Отмена изменения списка",()->bundle(service.call("equipment.draft.update",params)),result->{listHistory.removeLast();restoringHistory=true;try{applyBundle(result);}finally{restoringHistory=false;}});return;
        }
        demandModel.values.clear();for(var line:rows(draft.get("lines")))demandModel.values.add(copy(line));
        dirty=false;engineerSelections=false;rememberMappingLineId=null;replaceMapping=false;
        populateWarehouses(draft,text(draft,"primaryWarehouseId"));demandModel.fireTableDataChanged();
        status.setText("Восстановлена последняя сохранённая версия списка");
    }
    private String questionnaireConfig(){
        // API 1 hosts released before this optional default method still use the bundled example.
        try{return host.equipmentChecklistJson();}catch(NoSuchMethodError oldHost){return null;}
    }
    private void questionnaire(){
        if(!needDraft())return;finishEditing();
        try {
            QuestionnaireDialog dialog=new QuestionnaireDialog(this,questionnaireConfig(),object("lines",demandModel.values.stream().map(line -> copy(line)).toList(),"checklistAnswers",draft.get("checklistAnswers")));
            dialog.setVisible(true);if(!dialog.accepted())return;
            demandModel.values.removeIf(line->line.get("sourceIds") instanceof List<?> ids&&ids.stream().anyMatch(id->id.toString().startsWith("questionnaire:")));
            demandModel.values.addAll(dialog.result());engineerSelections=true;changed();demandModel.fireTableDataChanged();
            Map<String,Object> params=updateParams();params.put("checklistAnswers",dialog.answers());
            run(tr("ui.savingDemand"),()->bundle(service.call("equipment.draft.update",params)),this::applyBundle);
        }catch(Exception ex){message("Опросник не загружен: "+ex.getMessage());}
    }
    private void checklist(){
        if(!needDraft())return;finishEditing();
        ChecklistDialog dialog=new ChecklistDialog(this,host.dataDirectory().resolve("site-checklist.json"));dialog.setVisible(true);
        if(dialog.result().isEmpty())return;demandModel.values.addAll(dialog.result());changed();demandModel.fireTableDataChanged();saveAndCheck(tr("ui.savingDemand"));
    }
    private void importMapped(){
        JFileChooser chooser=chooser("Выберите выгрузку 1С","Excel","xlsx");if(chooser.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;
        String profile=JOptionPane.showInputDialog(this,tr("ui.profilePrompt"));if(profile==null||profile.isBlank())return;
        String key=UUID.nameUUIDFromBytes(profile.strip().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        ImportMappingDialog dialog=new ImportMappingDialog(this,chooser.getSelectedFile().toPath(),profile,host.dataDirectory().resolve("import-mappings").resolve(key+".json"),params->{
            run(tr("ui.readingCatalogue"),()->object("imported",service.call("equipment.catalog.import",params),"context",service.call("equipment.context",Map.of())),result->{
                applyContext(map(result.get("context")),text(map(result.get("imported")),"snapshotId"),null);notes.setText(tr("ui.catalogueNote"));
            });
        });dialog.setVisible(true);
    }
    private void importCatalogue() {
        JFileChooser chooser = chooser(tr("ui.importCatalogue"), "Excel", "xlsx");
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        String profile = JOptionPane.showInputDialog(this, tr("ui.profilePrompt"),
                tr("ui.catalogueProfile"), JOptionPane.QUESTION_MESSAGE);
        if (profile == null || profile.isBlank()) return;
        importCatalogue(chooser.getSelectedFile().toPath(), profile);
    }
    // Shared with the chooser-free workflow regression; all file work stays off EDT.
    void importCatalogue(Path path, String profile) {
        run(tr("ui.readingCatalogue"), () -> {
            Map<String, Object> imported = service.call("equipment.catalog.import", EquipmentWorkbookReader.read(path, profile));
            return object("imported", imported, "context", service.call("equipment.context", Map.of()));
        }, result -> {
            applyContext(map(result.get("context")), text(map(result.get("imported")), "snapshotId"), null);
            status.setText(tr("ui.catalogueAccepted"));
            notes.setText(tr("ui.catalogueNote"));
        });
    }
    private void importSnapshot() {
        JFileChooser chooser = chooser(tr("ui.import1c"), "JSON", "json");
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path file = chooser.getSelectedFile().toPath();
        run(tr("ui.importingSnapshot"), () -> {
            if (Files.size(file) > 64L * 1024 * 1024) throw new IllegalArgumentException(tr("ui.snapshotSize"));
            Map<String, Object> value = new ObjectMapper().readValue(file.toFile(), new TypeReference<>() {});
            Map<String, Object> imported = service.call("equipment.snapshot.import", object("snapshot", value, "mutationId", UUID.randomUUID().toString()));
            return object("imported", imported, "context", service.call("equipment.context", Map.of()));
        }, result -> {
            applyContext(map(result.get("context")), text(map(result.get("imported")), "snapshotId"), null);
            status.setText(tr("ui.snapshotAccepted"));
        });
    }
    private void newDraft() {
        if (!canDiscard()) return;
        String snapshotId = id(snapshots, "snapshotId");
        if (snapshotId.isBlank()) { message(tr("ui.selectSourceFirst")); return; }
        String warehouseId = draft.isEmpty() || snapshotId.equals(text(draft, "snapshotId")) ? id(warehouses, "warehouseId") : "";
        String listName = listNamePreset != null ? listNamePreset : JOptionPane.showInputDialog(this, tr("ui.listNamePrompt"), "");
        if (listName == null) return;
        run(tr("ui.creatingList"), () -> {
            AddonHost.ProjectContext project = host.currentProject();
            Map<String, Object> result = service.call("equipment.draft.create", object("snapshotId", snapshotId,
                    "aveProjectId", project == null ? null : project.projectId(), "primaryWarehouseId", emptyNull(warehouseId),
                    "name", listName.isBlank() ? null : listName, "mutationId", UUID.randomUUID().toString()));
            return bundle(result);
        }, this::applyBundle);
    }
    /** The engineer's own name for the open list, saved with it. */
    private void renameDraft() {
        if (!needDraft()) return;
        String current = text(draft, "name");
        String name = (String) JOptionPane.showInputDialog(this, tr("ui.renamePrompt"), tr("ui.renameList"),
                JOptionPane.QUESTION_MESSAGE, null, null, current);
        if (name == null) return;
        Map<String, Object> params = updateParams(); params.put("name", name.isBlank() ? null : name);
        run(tr("ui.renamingList"), () -> bundle(service.call("equipment.draft.update", params)), this::applyBundle);
    }
    /** A line chosen by hand from the catalogue of the loaded source, without a diagram line to start from. */
    private void addFromCatalogue() {
        if (!needDraft()) return;
        Map<String,Object> chosen = browseItems("", "");
        if(chosen.isEmpty())return;
        demandModel.values.add(object("lineId", UUID.randomUUID().toString(), "text", itemTitle(chosen), "quantity", 1,
                "unit", "pcs", "sourceIds", List.of(), "itemId", chosen.get("itemId"), "characteristicId", chosen.get("characteristicId")));
        engineerSelections=true; changed(); demandModel.fireTableDataChanged(); saveAndCheck(tr("ui.savingMapping"));
    }
    private void changeSnapshot() {
        if (!needDraft()) return;
        String snapshotId = id(snapshots, "snapshotId");
        if (snapshotId.isBlank()) return;
        if (JOptionPane.showConfirmDialog(this, tr("ui.confirmSnapshot"),
                tr("ui.updateSnapshot"), JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        Map<String, Object> params = updateParams(); params.put("snapshotId", snapshotId);
        run(tr("ui.updatingSnapshot"), () -> bundle(service.call("equipment.draft.update", params)), this::applyBundle);
    }
    private void openDraft() {
        if (!canDiscard()) return;
        String draftId = id(drafts, "draftId");
        if (draftId.isBlank()) return;
        run(tr("ui.openingList"), () -> bundle(service.call("equipment.draft.get", object("draftId", draftId))), this::applyBundle);
    }
    private void refresh() {
        if (!canDiscard()) return;
        String current = text(draft, "draftId");
        if (current.isBlank()) { refreshContext(null, null); return; }
        run(tr("ui.updatingList"), () -> bundle(service.call("equipment.draft.get", object("draftId", current))), this::applyBundle);
    }
    private boolean canDiscard() {
        return !dirty || JOptionPane.showConfirmDialog(this, tr("ui.confirmDiscard"),
                tr("ui.unsaved"), JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION;
    }
    private boolean needDraft() {
        if (!draft.isEmpty()) return true;
        message(tr("ui.openListFirst")); return false;
    }
    private void applyBundle(Map<String, Object> bundle) {
        Map<String, Object> value = map(bundle.get("draft"));
        applyContext(map(bundle.get("context")), text(value, "snapshotId"), text(value, "draftId"));
        applyDraft(value); applyCheck(map(bundle.get("check")));
    }
    Map<String, Object> bundle(Map<String, Object> value) {
        Map<String, Object> result = service.call("equipment.draft.check", object("draftId", value.get("draftId")));
        // The agent may edit between get/update and check. Never display a newer
        // calculation beside the older row inputs, or silently discard UI edits.
        if (integer(result.get("draftRevision")) != integer(value.get("draftRevision"))
                || !java.util.Objects.equals(result.get("snapshotId"), value.get("snapshotId"))) {
            throw new IllegalStateException(tr("ui.changedDuringCheck"));
        }
        return object("draft", value, "check", result, "context", service.call("equipment.context", Map.of()));
    }
    private void applyDraft(Map<String, Object> value) {
        if(!restoringHistory){
            if(!java.util.Objects.equals(value.get("draftId"),draft.get("draftId"))||!java.util.Objects.equals(value.get("snapshotId"),draft.get("snapshotId")))listHistory.clear();
            else if(!java.util.Objects.equals(value.get("draftRevision"),draft.get("draftRevision"))){listHistory.addLast(copy(draft));while(listHistory.size()>30)listHistory.removeFirst();}
        }
        draft = copy(value); demandModel.values.clear();
        for (Map<String, Object> line : rows(value.get("lines"))) demandModel.values.add(copy(line));
        checked = Map.of(); checkedLines.clear(); dirty = false; engineerSelections = false; rememberMappingLineId = null; replaceMapping = false;
        Map<String, Object> snapshot = snapshotMetadata.stream().filter(s -> text(s, "snapshotId").equals(text(value, "snapshotId")))
                .findFirst().orElse(Map.of());
        populateWarehouses(snapshot, text(value, "primaryWarehouseId"));
        String source = catalogue(value) ? tr("ui.profileDetails", text(value, "profileId"))
                : tr("ui.projectDetails", text(map(value.get("project")), "name"));
        draftInfo.setText(tr("ui.draftDetails", shortId(text(value, "draftId")), text(value, "draftRevision"), source));
        demandModel.fireTableDataChanged();
    }
    private void applyCheck(Map<String, Object> value) {
        checked = value; checkedLines.clear();
        for (Map<String, Object> line : rows(value.get("lines"))) checkedLines.put(text(line, "lineId"), line);
        questionModel.clear();
        for (Map<String, Object> question : rows(value.get("questions"))) questionModel.addElement(new Choice(question, text(question, "message")));
        if (!questionModel.isEmpty()) questions.setSelectedIndex(0);
        demandModel.fireTableDataChanged();
        Map<String, Object> totals = map(value.get("totals"));
        String outcome = catalogue(value) ? tr("ui.catalogueDemand")
                : Boolean.TRUE.equals(value.get("complete")) ? tr("ui.pickingComplete") : tr("ui.engineerNeeded");
        status.setText(tr("ui.checkTotals", outcome, quantity(totals.get("selectedQuantity")),
                quantity(totals.get("shortageQuantity")), questionModel.size()));
        updateQuestionAction();
    }
    private Map<String, Object> updateParams() {
        finishEditing();
        List<Map<String, Object>> values = demandModel.values.stream().map(EquipmentDialog::inputLine).toList();
        Map<String, Object> params = object("draftId", draft.get("draftId"), "draftRevision", draft.get("draftRevision"),
                "mutationId", UUID.randomUUID().toString(), "primaryWarehouseId", emptyNull(id(warehouses, "warehouseId")), "lines", values);
        if (engineerSelections) params.put("confirmedByEngineer", true);
        if (rememberMappingLineId != null) {
            params.put("rememberMapping", true); params.put("rememberMappingLineIds", List.of(rememberMappingLineId));
            params.put("replaceMapping", replaceMapping);
        }
        return params;
    }
    private static Map<String, Object> inputLine(Map<String, Object> line) {
        Map<String, Object> value = new LinkedHashMap<>();
        for (String key : List.of("lineId", "text", "quantity", "unit", "sourceKey", "sourceIds", "itemId", "characteristicId", "warehouseId", "warehouseLabel")) {
            if (line.containsKey(key)) value.put(key, line.get(key));
        }
        return value;
    }
    private void saveAndCheck(String label) {
        if (!needDraft()) return;
        Map<String, Object> params = updateParams();
        boolean save = dirty;
        String draftId = text(draft, "draftId");
        run(label, () -> bundle(save ? service.call("equipment.draft.update", params)
                : service.call("equipment.draft.get", object("draftId", draftId))), this::applyBundle);
    }
    private void addLine() {
        if (!needDraft()) return;
        demandModel.values.add(object("lineId", UUID.randomUUID().toString(), "text", tr("ui.newItem"), "quantity", null,
                "unit", "pcs", "sourceIds", List.of()));
        changed(); demandModel.fireTableDataChanged();
        int last = demandModel.values.size() - 1; demand.setRowSelectionInterval(last, last); demand.editCellAt(last, 0);
    }
    private void removeLine() {
        int index = selectedLine(); if (index < 0) return;
        demandModel.values.remove(index); changed(); demandModel.fireTableDataChanged();
    }
    private int selectedLine() {
        if (!needDraft()) return -1;
        int selected = demand.getSelectedRow();
        if (selected < 0) { message(tr("ui.selectLine")); return -1; }
        finishEditing(); return demand.convertRowIndexToModel(selected);
    }
    private void chooseItem() {
        int index = selectedLine(); if (index < 0) return;
        Map<String,Object> line=demandModel.values.get(index);
        Map<String,Object> chosen=browseItems(text(line,"text"),text(line,"sourceKey"));
        if(chosen.isEmpty())return;
        line.put("itemId",chosen.get("itemId"));line.put("characteristicId",chosen.get("characteristicId"));
        engineerSelections=true;
        rememberMappingLineId=Boolean.TRUE.equals(chosen.get("_rememberMapping"))?text(line,"lineId"):null;
        replaceMapping=Boolean.TRUE.equals(chosen.get("_replaceMapping"));
        changed();demandModel.fireTableRowsUpdated(index,index);saveAndCheck(tr("ui.savingMapping"));
    }
    private Map<String,Object> browseItems(String query,String key){
        ItemPickerDialog picker=new ItemPickerDialog(this,service,draft,query,key);picker.setVisible(true);return picker.result();
    }
    private Map<String, Object> pickItem(List<Map<String, Object>> candidates, String sourceKey) {
        if (candidates.isEmpty()) { message(tr("ui.noMatches")); return Map.of(); }
        Choice[] options = candidates.stream().map(item -> new Choice(item,
                itemTitle(item) + (text(item, "code").isBlank() ? "" : " [" + text(item, "code") + "]")
                        + (item.get("groupPath") instanceof List<?> path && !path.isEmpty()
                                ? " ‹" + path.stream().skip(Math.max(0, path.size() - 2)).map(Object::toString).collect(java.util.stream.Collectors.joining(" / ")) + "›" : "")
                        + (item.get("sourceRow") == null ? "" : tr("ui.sourceBalance", text(item, "sourceSheet"),
                                text(item, "sourceRow"), quantity(map(item.get("reportedQuantities")).get("free"))))))
                .toArray(Choice[]::new);
        JComboBox<Choice> selected = new JComboBox<>(options);
        JTextArea detail = new JTextArea(8, 60); detail.setEditable(false); detail.setLineWrap(true); detail.setWrapStyleWord(true);
        Runnable refreshDetails = () -> {
            Map<String, Object> item = ((Choice) selected.getSelectedItem()).value;
            StringBuilder description = new StringBuilder();
            if (item.get("groupPath") instanceof List<?> path && !path.isEmpty())
                description.append(tr("ui.groupPath", path.stream().map(Object::toString).collect(java.util.stream.Collectors.joining(" / ")))).append('\n');
            if (item.get("sourceRow") != null) {
                Map<String, Object> reported = map(item.get("reportedQuantities"));
                description.append(tr("ui.catalogueDetails", text(item, "sourceName"), text(item, "sourceSheet"),
                        text(item, "sourceRow"), quantity(reported.get("total")), quantity(reported.get("repair")),
                        quantity(reported.get("onHand")), quantity(reported.get("inUse")),
                        quantity(reported.get("reserved")), quantity(reported.get("free"))));
            }
            for (Map<String, Object> stock : rows(item.get("stocks"))) {
                description.append(tr("ui.stockDetails", warehouseName(text(stock, "warehouseId")),
                        quantity(stock.get("availableQuantity")), quantity(stock.get("repairQuantity")),
                        quantity(stock.get("busyQuantity"))));
            }
            detail.setText(description.toString());
        };
        selected.addActionListener(event -> refreshDetails.run()); refreshDetails.run();
        JPanel panel = new JPanel(new BorderLayout(5, 5)); panel.add(selected, BorderLayout.NORTH); panel.add(new JScrollPane(detail));
        JCheckBox remember = new JCheckBox(tr("ui.rememberMapping"));
        remember.setEnabled(!sourceKey.isBlank() && !catalogue(draft));
        remember.setToolTipText(tr("ui.mappingTip"));
        JCheckBox replace = new JCheckBox(tr("ui.allowReplace")); replace.setEnabled(false);
        remember.addActionListener(event -> { replace.setEnabled(remember.isSelected()); if (!remember.isSelected()) replace.setSelected(false); });
        JPanel mapping = new JPanel(); mapping.setLayout(new BoxLayout(mapping, BoxLayout.Y_AXIS));
        mapping.add(remember); mapping.add(replace); panel.add(mapping, BorderLayout.SOUTH);
        if (JOptionPane.showConfirmDialog(this, panel, tr("ui.chooseItem"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return Map.of();
        if (replace.isSelected() && JOptionPane.showConfirmDialog(this,
                tr("ui.confirmReplaceMapping"),
                tr("ui.replaceMapping"), JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return Map.of();
        Map<String, Object> answer = copy(((Choice) selected.getSelectedItem()).value);
        answer.put("_rememberMapping", remember.isSelected()); answer.put("_replaceMapping", replace.isSelected()); return answer;
    }
    private void chooseLineWarehouse() {
        if (catalogue(draft)) {
            int index=selectedLine();if(index<0)return;
            javax.swing.JComboBox<String> choices=new javax.swing.JComboBox<>();choices.setEditable(true);
            choices.addItem("");
            if(draft.get("reportedWarehouses") instanceof List<?> names)for(Object name:names)choices.addItem(name.toString());
            choices.setSelectedItem(text(demandModel.values.get(index),"warehouseLabel"));
            JPanel panel=new JPanel(new BorderLayout(4,4));panel.add(new JLabel("Склад для ручного ввода. Другой склад требует проверки остатка."),BorderLayout.NORTH);panel.add(choices);
            if(JOptionPane.showConfirmDialog(this,panel,"Склад из выгрузки",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
            String value=choices.getSelectedItem()==null?"":choices.getSelectedItem().toString();
            if(value==null)return;demandModel.values.get(index).put("warehouseLabel",emptyNull(value.strip()));
            changed();demandModel.fireTableRowsUpdated(index,index);saveAndCheck(tr("ui.savingLineWarehouse"));return;
        }
        int index = selectedLine(); if (index < 0) return;
        Map<String, Object> chosen = pickWarehouse(true);
        if (chosen == null) return;
        demandModel.values.get(index).put("warehouseId", chosen.get("warehouseId"));
        engineerSelections = true;
        changed(); demandModel.fireTableRowsUpdated(index, index); saveAndCheck(tr("ui.savingLineWarehouse"));
    }
    private Map<String, Object> pickWarehouse(boolean allowPrimary) {
        List<Choice> options = new ArrayList<>();
        if (allowPrimary) options.add(new Choice(Map.of(), tr("ui.listWarehouse")));
        for (int i = 0; i < warehouses.getItemCount(); i++) if (!warehouses.getItemAt(i).value.isEmpty()) options.add(warehouses.getItemAt(i));
        if (options.isEmpty()) { message(tr("ui.emptyWarehouses")); return null; }
        Object selected = JOptionPane.showInputDialog(this, tr("ui.warehousePrompt"), tr("ui.selectWarehouse"),
                JOptionPane.QUESTION_MESSAGE, null, options.toArray(), options.get(0));
        return selected instanceof Choice choice ? choice.value : null;
    }
    private String warehouseName(String id) {
        for (int i = 0; i < warehouses.getItemCount(); i++) if (text(warehouses.getItemAt(i).value, "warehouseId").equals(id)) return warehouses.getItemAt(i).label;
        return id;
    }
    private void takeFromScene() {
        if (!needDraft()) return;
        List<AddonHost.DemandSource> sources = host.demandSources();
        if (sources.isEmpty()) { message(tr("ui.noSheets")); return; }
        Choice[] options = sources.stream().map(source -> new Choice(object("id", source.id()), source.title())).toArray(Choice[]::new);
        Object selected = JOptionPane.showInputDialog(this, tr("ui.selectSheet"), tr("ui.aveDemand"),
                JOptionPane.QUESTION_MESSAGE, null, options, options[0]);
        if (!(selected instanceof Choice choice)) return;
        String sourceId=text(choice.value,"id"), marker="sheet:"+sourceId;
        if(JOptionPane.showConfirmDialog(this,"Обновить строки выбранного листа? Ручные строки, чеклист и другие листы сохранятся.\nОдин прибор на разных листах может повториться: проверьте итог.","Обновить из схемы",JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return;
        run(tr("ui.readingSheet"), () -> host.readDemand(sourceId), source -> {
            Map<String,Map<String,Object>> previous=new LinkedHashMap<>();
            for(var line:demandModel.values)if(line.get("sourceIds") instanceof List<?> ids&&ids.contains(marker))previous.put(text(line,"sourceKey"),line);
            demandModel.values.removeIf(line->line.get("sourceIds") instanceof List<?> ids&&ids.contains(marker));
            for(AddonHost.DemandLine line:source.lines()){
                Map<String,Object> value=previous.containsKey(line.sourceKey())?copy(previous.get(line.sourceKey())):object("lineId",UUID.randomUUID().toString());
                List<String> ids=new ArrayList<>(line.sourceIds());ids.add(marker);
                value.putAll(object("sourceKey",line.sourceKey(),"text",line.label(),"quantity",line.quantity(),"unit",line.unit(),"sourceIds",ids));
                demandModel.values.add(value);
            }
            notes.setText(source.scope()+"\n"+String.join("\n",source.warnings()));changed();demandModel.fireTableDataChanged();saveAndCheck(tr("ui.savingDemand"));
        });
    }
    private void resolveQuestion() {
        if (!needDraft()) return;
        if (dirty) { message(tr("ui.checkSavedFirst")); return; }
        Choice selected = questions.getSelectedValue();
        if (selected == null) { message(tr("ui.selectQuestion")); return; }
        Map<String, Object> question = selected.value;
        if (Boolean.FALSE.equals(question.get("resolvable"))) {
            message(tr("ui.missingEvidence", text(question, "message")));
            return;
        }
        Map<String, Object> answer = new LinkedHashMap<>();
        switch (text(question, "type")) {
            case "choose_item" -> {
                List<?> lineIds = question.get("lineIds") instanceof List<?> ids ? ids : List.of();
                String sourceKey = demandModel.values.stream().filter(line -> lineIds.contains(line.get("lineId")))
                        .map(line -> text(line, "sourceKey")).findFirst().orElse("");
                Map<String, Object> item = pickItem(rows(question.get("candidates")), sourceKey); if (item.isEmpty()) return;
                answer.put("itemId", item.get("itemId")); answer.put("characteristicId", item.get("characteristicId"));
                if (Boolean.TRUE.equals(item.get("_rememberMapping"))) {
                    answer.put("rememberMapping", true); answer.put("replaceMapping", Boolean.TRUE.equals(item.get("_replaceMapping")));
                }
            }
            case "quantity" -> {
                String raw = JOptionPane.showInputDialog(this, tr("ui.quantityPrompt")); if (raw == null) return;
                try { answer.put("quantity", Integer.parseInt(raw.trim())); }
                catch (NumberFormatException error) { message(tr("ui.positiveQuantity")); return; }
            }
            case "warehouse" -> {
                Map<String, Object> warehouse = pickWarehouse(false); if (warehouse == null) return;
                answer.put("warehouseId", warehouse.get("warehouseId"));
            }
            case "shortage" -> {
                int action = JOptionPane.showOptionDialog(this, tr("ui.keepFullDemand", text(question, "message")),
                        tr("ui.shortagePrompt"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null,
                        new String[]{tr("ui.keepShortage"), tr("ui.otherWarehouse"), tr("ui.cancel")}, tr("ui.keepShortage"));
                if (action == 0) answer.put("acceptShortage", true);
                else if (action == 1) { Map<String, Object> warehouse = pickWarehouse(false); if (warehouse == null) return; answer.put("warehouseId", warehouse.get("warehouseId")); }
                else return;
            }
            default -> { message(tr("ui.unconfirmedStock")); return; }
        }
        Map<String, Object> params = object("draftId", draft.get("draftId"), "draftRevision", draft.get("draftRevision"),
                "questionId", question.get("questionId"), "mutationId", UUID.randomUUID().toString(), "confirmedByEngineer", true, "answer", answer);
        run(tr("ui.applyingDecision"), () -> bundle(service.call("equipment.draft.resolve", params)), this::applyBundle);
    }
    private void export() {
        if (!needDraft()) return;
        JFileChooser chooser = chooser(tr("ui.manualList"), "Excel", "xlsx");
        chooser.setSelectedFile(new java.io.File("equipment-list.xlsx"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path selected = chooser.getSelectedFile().toPath();
        if (!selected.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".xlsx")) selected = selected.resolveSibling(selected.getFileName() + ".xlsx");
        Path target = selected;
        if (Files.exists(target) && JOptionPane.showConfirmDialog(this, tr("ui.confirmOverwrite"), tr("ui.export"),
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
        Map<String, Object> params = updateParams(); boolean save = dirty;
        String draftId = text(draft, "draftId"); long revision = integer(draft.get("draftRevision"));
        run(tr("ui.writingExcel"), () -> {
            Map<String, Object> value = save ? service.call("equipment.draft.update", params)
                    : service.call("equipment.draft.get", object("draftId", draftId));
            if (!save && integer(value.get("draftRevision")) != revision) throw new IllegalStateException(tr("ui.staleBeforeExport"));
            Map<String, Object> bundle = bundle(value);
            Map<String, Object> result = map(bundle.get("check"));
            if (integer(result.get("draftRevision")) != integer(value.get("draftRevision"))) throw new IllegalStateException(tr("ui.staleDuringExport"));
            EquipmentReportWriter.write(target, result); return bundle;
        }, result -> { applyBundle(result); status.setText(tr("ui.exported", target)); });
    }
    private JFileChooser chooser(String title, String description, String extension) {
        JFileChooser chooser = new JFileChooser(); chooser.setDialogTitle(title);
        chooser.setFileFilter(new FileNameExtensionFilter(description + " (*." + extension + ")", extension)); return chooser;
    }
    private void changed() {
        dirty = true; checked = Map.of(); checkedLines.clear(); questionModel.clear();
        status.setText(tr("ui.dirty"));
    }
    private void finishEditing() { if (demand.isEditing()) demand.getCellEditor().stopCellEditing(); }
    private void message(String message) { JOptionPane.showMessageDialog(this, message, tr("addon.title"), JOptionPane.INFORMATION_MESSAGE); }
    private <T> void run(String label, Work<T> work, Consumer<T> done) {
        if (busy) return;
        busy = true; controls(false); status.setText(label + "…");
        new SwingWorker<T, Void>() {
            @Override protected T doInBackground() throws Exception { return work.run(); }
            @Override protected void done() {
                busy = false; controls(true); if (!isDisplayable()) return;
                try { done.accept(get()); }
                catch (Exception error) {
                    Throwable cause = error.getCause() == null ? error : error.getCause();
                    status.setText(tr("ui.error", (cause.getMessage() == null ? cause.toString() : cause.getMessage())));
                }
            }
        }.execute();
    }
    private void controls(boolean enabled) {
        buttons.forEach(button -> button.setEnabled(enabled)); snapshots.setEnabled(enabled); drafts.setEnabled(enabled);
        boolean isCatalogue = catalogue(draft.isEmpty() ? selected(snapshots) : draft);
        warehouses.setEnabled(enabled && (!isCatalogue||warehouses.getItemCount()>1)); updateLineActions();
        demand.setEnabled(enabled); questions.setEnabled(enabled); updateQuestionAction();
    }
    private void updateLineActions() {
        boolean selected = !busy && !draft.isEmpty() && demand.getSelectedRow() >= 0;
        findItemAction.setEnabled(selected);
        warehouseAction.setEnabled(selected);
        removeLineAction.setEnabled(selected);
    }
    private void updateQuestionAction() {
        if (resolveAction == null) return;
        Choice selected = questions.getSelectedValue();
        boolean missingEvidence = selected != null && Boolean.FALSE.equals(selected.value.get("resolvable"));
        resolveAction.setEnabled(!busy && selected != null && !missingEvidence);
        resolveAction.setToolTipText(missingEvidence ? tr("ui.requireSnapshot") : null);
    }
    private static boolean catalogue(Map<String, Object> value) { return "catalogue".equals(value.get("mode")); }
    private static Map<String, Object> selected(JComboBox<Choice> box) { return box.getSelectedItem() instanceof Choice choice ? choice.value : Map.of(); }
    private static String id(JComboBox<Choice> box, String key) { return text(selected(box), key); }
    private static void select(JComboBox<Choice> box, String key, String id) {
        if (id == null) return;
        for (int i = 0; i < box.getItemCount(); i++) if (text(box.getItemAt(i).value, key).equals(id)) { box.setSelectedIndex(i); return; }
    }
    private static String emptyNull(String value) { return value == null || value.isBlank() ? null : value; }
    private static String shortId(String id) { return id.length() > 8 ? id.substring(0, 8) : id; }
    private static String html(String value) { return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }
    // Package-visible component access supports the real button/editor workflow
    // regression without opening a native file chooser or touching user data.
    JComboBox<?> warehousesForTest() { return warehouses; }
    JTable demandForTest() { return demand; }
    /** A name for the next new list, so a test does not wait for the prompt. */
    private String listNamePreset;
    void presetListNameForTest(String name) { listNamePreset = name; }
    JList<?> questionsForTest() { return questions; }
    Map<String, Object> draftForTest() { return copy(draft); }
    Map<String, Object> checkForTest() { return copy(checked); }
    boolean busyForTest() { return busy; }
    String statusForTest() { return status.getText(); }
    private record Choice(Map<String, Object> value, String label) { @Override public String toString() { return label; } }
    @FunctionalInterface private interface Work<T> { T run() throws Exception; }

    private final class DemandTable extends AbstractTableModel {
        private final List<Map<String, Object>> values = new ArrayList<>();
        private final String[] titles = {tr("report.demand"), tr("ui.requiredPcs"), tr("ui.selectedItem"), tr("report.warehouse"), tr("report.picked"), tr("status.shortage"), tr("ui.state")};
        @Override public int getRowCount() { return values.size(); }
        @Override public int getColumnCount() { return titles.length; }
        @Override public String getColumnName(int column) { return titles[column]; }
        @Override public boolean isCellEditable(int row, int column) { return !busy && column < 2; }
        private Map<String, Object> result(int row) {
            String lineId = text(values.get(row), "lineId");
            return checkedLines.getOrDefault(lineId, Map.of());
        }
        @Override public Object getValueAt(int row, int column) {
            Map<String, Object> line = values.get(row), result = result(row);
            return switch (column) {
                case 0 -> text(line, "text"); case 1 -> line.get("quantity");
                case 2 -> result.isEmpty() ? (line.get("itemId") == null ? "—" : tr("ui.selectionUnchecked")) : itemTitle(result)
                        + (result.get("sourceRow") == null ? "" : " — " + text(result, "sourceSheet") + ":" + text(result, "sourceRow"));
                case 3 -> result.isEmpty() ? (catalogue(draft)?text(line,"warehouseLabel"):warehouseName(text(line, "warehouseId"))) : text(result, "warehouseName");
                case 4 -> result.isEmpty() ? "—" : quantity(result.get("selectedQuantity"));
                case 5 -> result.isEmpty() ? "—" : quantity(result.get("shortageQuantity"));
                default -> result.isEmpty() ? tr("ui.checkRequired") : statusTitle(result.get("status"));
            };
        }
        @Override public void setValueAt(Object value, int row, int column) {
            Map<String, Object> line = values.get(row);
            if (column == 0) {
                String before = text(line, "text"); line.put("text", text(value));
                if (!before.equals(text(value))) {
                    // This direct engineer edit deliberately clears the old
                    // selection. The service requires the same confirmation for
                    // removing a selected model as it does for selecting one.
                    if (line.get("itemId") != null) engineerSelections = true;
                    line.remove("itemId"); line.remove("characteristicId"); line.remove("sourceKey");
                }
            } else if (column == 1) {
                String raw = text(value).trim();
                try { line.put("quantity", raw.isBlank() ? null : Integer.valueOf(raw)); }
                catch (NumberFormatException error) { message(tr("ui.quantityOrBlank")); return; }
            }
            changed(); fireTableDataChanged();
        }
    }
    private final class StatusRenderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
            Component cell = super.getTableCellRendererComponent(table, value, selected, focus, row, column);
            if (!selected) {
                Map<String, Object> result = demandModel.result(table.convertRowIndexToModel(row));
                String state = text(result, "status");
                cell.setForeground(state.startsWith("shortage") ? new Color(184, 103, 22)
                        : !state.isEmpty() && !state.equals("ready") ? new Color(185, 65, 65) : table.getForeground());
            }
            return cell;
        }
    }
}
