package com.vjstb.ledscheme.deviceengine;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/** Read-only diagnostic view. Its refresh timer exists only while the window exists. */
final class EngineWindow extends JDialog {
    private final DeviceEngineAddon addon;
    private final JLabel state = new JLabel("Готов к запуску");
    private final JLabel revision = new JLabel("Нет данных");
    private final JButton start = new JButton("Запустить симуляцию"), stop = new JButton("Остановить");
    private final DefaultTableModel rows = new DefaultTableModel(new Object[]{"Параметр", "Значение", "Качество", "Возраст, мс"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final Timer refreshTimer;
    private final AutoCloseable subscription;
    private final Object windowControl = new Object();
    private volatile boolean disposed;
    private volatile DeviceRegistry.Lease lease;
    private boolean working;

    EngineWindow(Window owner, DeviceEngineAddon addon) {
        super(owner, "Device Engine — симуляция", ModalityType.MODELESS); this.addon = addon;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE); setMinimumSize(new Dimension(690, 360)); setSize(790, 440); setLocationRelativeTo(owner);
        JPanel content = new JPanel(new BorderLayout(12, 12)); content.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        JPanel header = new JPanel(new BorderLayout(0, 8));
        header.add(new JLabel("Симуляция"), BorderLayout.NORTH);
        header.add(state, BorderLayout.CENTER); header.add(revision, BorderLayout.SOUTH); content.add(header, BorderLayout.NORTH);
        JTable table = new JTable(rows); table.setFillsViewportHeight(true); table.setRowHeight(26);
        table.getColumnModel().getColumn(0).setPreferredWidth(260); content.add(new JScrollPane(table), BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 0)); buttons.add(start); buttons.add(stop); content.add(buttons, BorderLayout.SOUTH);
        setContentPane(content); start.addActionListener(e -> run(true)); stop.addActionListener(e -> run(false));
        subscription = addon.registry().subscribe(() -> SwingUtilities.invokeLater(() -> { if (isDisplayable()) refresh(); }));
        refreshTimer = new Timer(250, e -> refresh()); refreshTimer.start();
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) {
                disposed = true;
                refreshTimer.stop(); try { subscription.close(); } catch (Exception ignored) { }
                new SwingWorker<Void, Void>() {
                    protected Void doInBackground() {
                        synchronized (windowControl) { releaseLease(); } return null;
                    }
                    protected void done() {
                        try { get(); } catch (Exception failure) {
                            java.util.logging.Logger.getLogger(EngineWindow.class.getName())
                                    .log(java.util.logging.Level.WARNING, "Engine window stop failed; restart is required", failure);
                        }
                    }
                }.execute();
            }
        });
        refresh();
    }
    private void run(boolean begin) {
        working = true; refresh();
        new SwingWorker<Void, Void>() {
            protected Void doInBackground() throws Exception {
                synchronized (windowControl) {
                    if (disposed) return null;
                    if (begin && lease == null) lease = addon.startSimulation(); else if (!begin) releaseLease();
                }
                return null;
            }
            protected void done() {
                working = false;
                try { get(); } catch (Exception failure) {
                    Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                    if (isDisplayable()) JOptionPane.showMessageDialog(EngineWindow.this, cause.getMessage(), "Device Engine", JOptionPane.ERROR_MESSAGE);
                }
                if (isDisplayable()) refresh();
            }
        }.execute();
    }
    private void releaseLease() {
        var old = lease; lease = null;
        if (old != null) old.close();
    }
    @SuppressWarnings("unchecked") private void refresh() {
        var status = addon.registry().status(); String phase = String.valueOf(status.get("state"));
        String text = switch (phase) {
            case "MONITORING" -> "Симуляция работает";
            case "STOPPING" -> "Остановка";
            case "ERROR" -> "Ошибка адаптера: нужен перезапуск";
            case "CLOSED" -> "Модуль закрыт";
            default -> addon.hasFixture() ? "Готов к запуску" : "Не установлен пакет симулятора fixture-adapter";
        };
        var snapshot = addon.registry().snapshot();
        // This window is deliberately the simulator; real targets use Monitor/Manager.
        var devices = ((List<Map<String, Object>>) snapshot.get("devices")).stream()
                .filter(d -> "sim:fixture:controller-1".equals(d.get("deviceId"))).toList();
        if (phase.equals("MONITORING") && devices.isEmpty()) text = addon.hasFixture() ? "Готов к запуску" : "Не установлен пакет симулятора fixture-adapter";
        if (!devices.isEmpty() && "offline".equals(devices.getFirst().get("connection"))) text += " · имитация потери связи";
        state.setText(text); revision.setText("Снимок " + snapshot.get("revision") + " · источник: симуляция");
        start.setEnabled(!working && lease == null && addon.hasFixture() && !phase.equals("ERROR") && !phase.equals("CLOSED") && !phase.equals("STOPPING"));
        stop.setEnabled(!working && lease != null);
        rows.setRowCount(0);
        for (var device : devices) {
            var fields = (Map<String, Map<String, Object>>) device.get("fields");
            fields.forEach((name, value) -> rows.addRow(new Object[]{name, value.get("value") == null ? "Нет данных" : value.get("value"), quality(String.valueOf(value.get("quality"))), value.get("ageMs")}));
        }
    }
    private static String quality(String quality) { return switch (quality) {
        case "observed" -> "Получено в симуляции"; case "stale" -> "Устарело";
        case "unsupported" -> "Не поддерживается"; default -> "Неизвестно";
    }; }
}
