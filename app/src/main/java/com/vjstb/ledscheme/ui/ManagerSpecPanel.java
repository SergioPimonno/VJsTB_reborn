package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.ui.stage.SceneSpecWorkbook;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import org.apache.poi.ss.usermodel.DataFormatter;

/** Read-only preview of the same specification that Output exports, including installation equipment. */
final class ManagerSpecPanel extends JPanel {
    private record SheetView(String title, String[] columns, Object[][] rows) {}
    private final JTabbedPane sheets = new JTabbedPane();
    private final JLabel status = new JLabel();
    private SwingWorker<List<SheetView>, Void> worker;
    private long revision;

    ManagerSpecPanel() {
        super(new BorderLayout(0, 8));
        setName("managerEquipment");
        add(status, BorderLayout.NORTH);
        add(sheets, BorderLayout.CENTER);
    }

    void refresh(AppModel model, SettingsManager settings) {
        cancel();
        long expected = revision;
        var scene = model.getCurrentScene();
        if (scene == null) {
            sheets.removeAll();
            status.setText(UiText.get("managerWorkplace", "scene.empty"));
            return;
        }
        // Capture on the model/EDT thread; export and POI formatting run on the private snapshot.
        AppModel snapshot = model.snapshotForScene(scene);
        String selected = sheets.getSelectedIndex() < 0 ? null : sheets.getTitleAt(sheets.getSelectedIndex());
        status.setText(UiText.get("managerWorkplace", "spec.loading"));
        worker = new SwingWorker<>() {
            @Override protected List<SheetView> doInBackground() throws Exception {
                var result = new ArrayList<SheetView>();
                var formatter = new DataFormatter(UiText.locale());
                try (var book = new SceneSpecWorkbook(snapshot, settings)
                        .build(snapshot.getCurrentProject(), snapshot.getCurrentScene())) {
                    for (var sheet : book) {
                        if (isCancelled()) return List.of();
                        int width = 0;
                        for (var row : sheet) width = Math.max(width, row.getLastCellNum());
                        if (width == 0) continue;
                        String[] columns = new String[width];
                        var header = sheet.getRow(sheet.getFirstRowNum());
                        for (int c = 0; c < width; c++) columns[c] = formatter.formatCellValue(header.getCell(c));
                        var rows = new ArrayList<Object[]>();
                        for (int r = sheet.getFirstRowNum() + 1; r <= sheet.getLastRowNum(); r++) {
                            var row = sheet.getRow(r);
                            if (row == null) continue;
                            Object[] values = new Object[width];
                            for (int c = 0; c < width; c++) values[c] = formatter.formatCellValue(row.getCell(c));
                            rows.add(values);
                        }
                        result.add(new SheetView(sheet.getSheetName(), columns, rows.toArray(Object[][]::new)));
                    }
                }
                return result;
            }
            @Override protected void done() {
                if (isCancelled() || expected != revision) return;
                try {
                    var views = get();
                    sheets.removeAll();
                    for (var view : views) {
                        var table = new JTable(new DefaultTableModel(view.rows(), view.columns()) {
                            @Override public boolean isCellEditable(int row, int col) { return false; }
                        });
                        table.setAutoCreateRowSorter(true);
                        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
                        for (int c = 0; c < table.getColumnCount(); c++)
                            table.getColumnModel().getColumn(c).setPreferredWidth(c == 0 ? 220 : 150);
                        sheets.addTab(view.title(), new JScrollPane(table));
                        if (view.title().equals(selected)) sheets.setSelectedIndex(sheets.getTabCount() - 1);
                    }
                    status.setText(UiText.get("managerWorkplace", "spec.current", scene.getName()));
                } catch (Exception failure) {
                    sheets.removeAll(); // Never leave a previous scene's quantities under a new heading.
                    status.setText(UiText.get("managerWorkplace", "spec.failed"));
                    status.setToolTipText(failure.getCause() == null ? failure.getMessage() : failure.getCause().getMessage());
                }
            }
        };
        worker.execute();
    }

    void cancel() {
        revision++;
        if (worker != null) worker.cancel(true);
        worker = null;
    }
}
