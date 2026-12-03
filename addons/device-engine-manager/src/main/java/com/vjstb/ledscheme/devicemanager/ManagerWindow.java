package com.vjstb.ledscheme.devicemanager;

import com.vjstb.ledscheme.addon.*;
import java.awt.*;
import java.awt.event.*;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import static com.vjstb.ledscheme.devicemanager.DeviceBindings.*;

/** Local binding editor and cached telemetry view. No constructor calls show(),
 * enabling real hidden-window verification without taking the user's screen. */
public final class ManagerWindow extends JDialog {
    private final JLabel context = new JLabel("Проект"), status = new JLabel("Загрузка"), selection = new JLabel("Выберите устройство");
    private final JButton refresh = new JButton("Обновить"), bind = new JButton("Связать"), unbind = new JButton("Отвязать"), undo = new JButton("Отменить");
    private final JComboBox<ManagerSession.Target> monitorTarget = new JComboBox<>();
    private final JButton startMonitor = new JButton("Начать мониторинг"), stopMonitor = new JButton("Остановить");
    private final DefaultTableModel devices = table("Устройство проекта", "Источник", "Адрес", "Связь");
    private final DefaultTableModel ports = table("Группа", "Разъём", "Назначение", "Количество");
    private final DefaultTableModel metrics = table("Показатель", "Значение", "Состояние", "Возраст");
    private final JTable deviceTable = new JTable(devices), portTable = new JTable(ports), metricTable = new JTable(metrics);
    private final NetworkPreviewPanel network = new NetworkPreviewPanel();
    private final ManagerSession session;
    private final Timer timer;
    private ManagerSession.State state;
    private List<Row> rows = List.of();
    private boolean busy, writing, disposed, refreshAgain, forcePreview;
    private String actionError = "";
    private long request;

    public ManagerWindow(Window owner, AddonHost host) {
        super(owner, "Device Manager", ModalityType.MODELESS);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE); setMinimumSize(new Dimension(820, 500)); setSize(1100, 680); setLocationRelativeTo(owner);
        var root = new JPanel(new BorderLayout(12, 12)); root.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        var header = new JPanel(new BorderLayout(12, 4)); context.setFont(context.getFont().deriveFont(Font.BOLD, context.getFont().getSize2D() + 2));
        header.add(context, BorderLayout.CENTER); header.add(refresh, BorderLayout.EAST); root.add(header, BorderLayout.NORTH);
        deviceTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        for (var table : List.of(deviceTable, portTable, metricTable)) {
            table.setRowHeight(Math.max(28, table.getFontMetrics(table.getFont()).getHeight() + 10)); table.setFillsViewportHeight(true);
            table.getTableHeader().setReorderingAllowed(false);
        }
        deviceTable.getColumnModel().getColumn(0).setPreferredWidth(210);
        metricTable.getColumnModel().getColumn(0).setPreferredWidth(230);
        var tabs = new JTabbedPane(); tabs.addTab("Порты проекта", new JScrollPane(portTable)); tabs.addTab("Показатели устройства", new JScrollPane(metricTable));
        tabs.addTab("Сетевой план", network);
        var detail = new JPanel(new BorderLayout(0, 10)); detail.add(selection, BorderLayout.NORTH); detail.add(tabs, BorderLayout.CENTER);
        var split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(deviceTable), detail); split.setResizeWeight(.45); split.setDividerLocation(230);
        root.add(split, BorderLayout.CENTER);
        var footer = new JPanel(new BorderLayout(8, 8)); var actions = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 0));
        actions.add(bind); actions.add(unbind); actions.add(undo); footer.add(actions, BorderLayout.NORTH); footer.add(status, BorderLayout.SOUTH);
        var monitoring = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 0));
        monitorTarget.setPreferredSize(new Dimension(270, 30));
        monitoring.add(monitorTarget); monitoring.add(startMonitor); monitoring.add(stopMonitor); footer.add(monitoring, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH); setContentPane(root);
        bind.setToolTipText("Выберите устройство из Engine. Несколько записей проекта можно связать с одним устройством.");
        unbind.setToolTipText("Удалить связь этой записи проекта с устройством.");
        undo.setToolTipText("Отменить последнее изменение привязки — Ctrl+Z.");
        deviceTable.getAccessibleContext().setAccessibleName("Устройства проекта");
        portTable.getAccessibleContext().setAccessibleName("Назначения портов проекта");
        metricTable.getAccessibleContext().setAccessibleName("Показатели выбранного устройства");
        deviceTable.getSelectionModel().addListSelectionListener(event -> { if (!event.getValueIsAdjusting()) details(); });
        session = new ManagerSession(host, () -> SwingUtilities.invokeLater(this::requestRefresh));
        refresh.addActionListener(event -> { actionError = ""; forcePreview = true; requestRefresh(); }); bind.addActionListener(event -> chooseBinding());
        unbind.addActionListener(event -> { var row = selected(); if (row != null && row.binding() != null) perform(session.unbind(state, row.binding().reference())); });
        undo.addActionListener(event -> { if (state != null && state.canUndo()) perform(session.undo()); });
        monitorTarget.getAccessibleContext().setAccessibleName("Устройство для мониторинга");
        monitorTarget.addActionListener(event -> buttons());
        startMonitor.setToolTipText("Подключить это окно к общему сбору данных выбранного устройства.");
        stopMonitor.setToolTipText("Остановить мониторинг этого окна. Другие окна продолжат получать данные.");
        startMonitor.addActionListener(event -> { if (state != null && monitorTarget.getSelectedItem() instanceof ManagerSession.Target target)
            perform(session.startMonitoring(state, target)); });
        stopMonitor.addActionListener(event -> { if (monitorTarget.getSelectedItem() instanceof ManagerSession.Target target)
            perform(session.stopMonitoring(target.id())); });
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK), "binding-undo");
        getRootPane().getActionMap().put("binding-undo", new AbstractAction() { public void actionPerformed(ActionEvent event) { if (undo.isEnabled()) undo.doClick(); } });
        timer = new Timer(1000, event -> requestRefresh()); timer.start();
        requestRefresh();
    }
    private static DefaultTableModel table(String... columns) { return new DefaultTableModel(columns, 0) {
        public boolean isCellEditable(int row, int column) { return false; }
    }; }
    private void requestRefresh() {
        if (disposed) return; if (busy) { refreshAgain = true; return; }
        busy = true; buttons(); long serial = ++request;
        boolean force = forcePreview; forcePreview = false;
        session.refresh(force).whenComplete((value, failure) -> SwingUtilities.invokeLater(() -> {
            if (disposed || serial != request) return; busy = false;
            if (failure != null) { state = null; rows = List.of(); devices.setRowCount(0); network.update(null, "Нет данных проекта"); showError(failure); details(); }
            else apply(value);
            buttons(); if (refreshAgain) { refreshAgain = false; requestRefresh(); }
        }));
    }
    private void apply(ManagerSession.State value) {
        Reference selected = selected() == null ? null : key(selected()); state = value; rows = value.resolution().rows();
        var target = monitorTarget.getSelectedItem(); monitorTarget.removeAllItems();
        value.monitoring().targets().forEach(monitorTarget::addItem);
        if (target instanceof ManagerSession.Target previous) for (int i = 0; i < monitorTarget.getItemCount(); i++)
            if (monitorTarget.getItemAt(i).id().equals(previous.id())) { monitorTarget.setSelectedIndex(i); break; }
        network.update(value.networkImage(), value.networkError());
        String project = value.project().project().projectName(), scene = value.project().project().sceneName();
        context.setText(project == null ? "Выберите проект и сцену" : project + " / " + Objects.toString(scene, "—"));
        devices.setRowCount(0); var live = ManagerData.devices(value.telemetry());
        for (var row : rows) {
            String name = row.source().label(); if (name == null || name.isBlank()) name = row.source().sourceId();
            var actual = boundDevice(row, live);
            devices.addRow(new Object[]{name, row.source().sourceKind().equals("schemaNode") ? "Схема" : "Сеть", ManagerData.address(row.source()),
                    row.ambiguous() ? "Повтор ID" : row.binding() == null ? "Не связано" : ManagerData.connection(actual)});
        }
        int index = -1; for (int i = 0; i < rows.size(); i++) if (key(rows.get(i)).equals(selected)) { index = i; break; }
        if (index >= 0) deviceTable.setRowSelectionInterval(index, index);
        status.setText(!value.engineError().isEmpty() ? value.engineError() : rows.isEmpty() ? "В сцене нет устройств" : "Устройств в проекте: " + rows.size());
        if (!value.resolution().missingReferences().isEmpty()) status.setText(status.getText() + " · Удалённых источников: " + value.resolution().missingReferences().size());
        if (!value.monitoring().owned().isEmpty()) status.setText(status.getText() + " · Мониторинг окна: " + value.monitoring().owned().size());
        if (!value.monitoring().error().isEmpty()) status.setText(status.getText() + " · " + value.monitoring().error());
        if (!actionError.isEmpty()) status.setText(actionError);
        details();
    }
    private static Reference key(Row row) { return Reference.of(row.source()); }
    private Row selected() { int index = deviceTable.getSelectedRow(); return index >= 0 && index < rows.size() ? rows.get(index) : null; }
    private static ManagerData.Device boundDevice(Row row, List<ManagerData.Device> devices) {
        return row.binding() == null ? null : devices.stream().filter(d -> d.id().equals(row.binding().deviceId()) && d.adapterId().equals(row.binding().adapterId())).findFirst().orElse(null);
    }
    private void details() {
        ports.setRowCount(0); metrics.setRowCount(0); Row row = selected();
        if (row == null) { selection.setText("Выберите устройство"); buttons(); return; }
        var actual = state == null ? null : boundDevice(row, ManagerData.devices(state.telemetry()));
        selection.setText(row.binding() == null ? "Устройство не связано" : row.binding().deviceId() + " · " + ManagerData.connection(actual)
                + (actual != null && actual.source().equals("simulation") ? " · Симуляция" : ""));
        for (var port : row.source().ports()) ports.addRow(new Object[]{port.label() == null || port.label().isBlank() ? port.sourceId() : port.label(),
                port.connector(), ManagerData.role(port.role()), port.count() == null ? "Нет данных" : port.count()});
        for (var metric : ManagerData.metrics(actual)) metrics.addRow(new Object[]{metric.name(), metric.value(), metric.quality(), metric.age()});
        buttons();
    }
    private void buttons() {
        Row row = selected(); refresh.setEnabled(!busy && !disposed);
        // Cached state remains actionable during a background read. Every write
        // validates its context/revision again; blocking shortcuts for each poll
        // would intermittently drop user actions, including Ctrl+Z.
        bind.setEnabled(!writing && !disposed && row != null && !row.ambiguous() && state != null && !ManagerData.devices(state.telemetry()).isEmpty());
        unbind.setEnabled(!writing && !disposed && row != null && row.binding() != null);
        undo.setEnabled(!writing && !disposed && state != null && state.canUndo());
        var target = monitorTarget.getSelectedItem();
        boolean available = !writing && !disposed && state != null && target instanceof ManagerSession.Target;
        boolean owned = available && state.monitoring().owned().contains(((ManagerSession.Target) target).id());
        startMonitor.setEnabled(available && !owned && state.project().project().sceneId() != null);
        stopMonitor.setEnabled(available && owned); monitorTarget.setEnabled(!writing && !disposed);
    }
    private void chooseBinding() {
        var current = state; var row = selected(); if (current == null || row == null) return;
        var choices = ManagerData.devices(current.telemetry()); if (choices.isEmpty()) return;
        var combo = new JComboBox<>(choices.toArray(ManagerData.Device[]::new)); combo.setPrototypeDisplayValue(choices.getFirst());
        combo.setPreferredSize(new Dimension(520, Math.max(28, combo.getPreferredSize().height)));
        var panel = new JPanel(new BorderLayout(0, 8)); panel.add(new JLabel("Устройство Engine"), BorderLayout.NORTH); panel.add(combo, BorderLayout.CENTER);
        if (JOptionPane.showConfirmDialog(this, panel, "Связать устройство", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION
                && combo.getSelectedItem() instanceof ManagerData.Device selected) perform(session.bind(current, key(row), selected));
    }
    private void perform(CompletionStage<Void> operation) {
        if (disposed) return; busy = true; writing = true; actionError = ""; ++request; buttons(); status.setText("Выполнение");
        operation.whenComplete((ignored, failure) -> SwingUtilities.invokeLater(() -> {
            if (disposed) return; busy = false; writing = false;
            if (failure != null) { showError(failure); actionError = status.getText(); buttons(); refreshAgain = false; }
            else requestRefresh();
        }));
    }
    private void showError(Throwable failure) {
        while ((failure instanceof java.util.concurrent.CompletionException || failure instanceof java.util.concurrent.ExecutionException)
                && failure.getCause() != null) failure = failure.getCause();
        status.setText(failure instanceof AddonException || failure instanceof java.io.IOException ? failure.getMessage() : "Не удалось обновить данные");
    }
    @Override public void dispose() {
        if (!disposed) { disposed = true; ++request; if (timer != null) timer.stop(); if (session != null) session.close(); }
        super.dispose();
    }
}
