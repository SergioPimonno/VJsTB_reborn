package com.vjstb.ledscheme.equipment.ui;

import static com.vjstb.ledscheme.equipment.EquipmentValues.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.addon.AddonHost;
import com.vjstb.ledscheme.equipment.core.EquipmentService;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import javax.swing.JButton;
import javax.swing.SwingUtilities;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Exercises real window actions against an isolated persistent service. It catches
 * lost warehouse confirmation and stale-editor overwrites that a construction-only
 * Swing test cannot see. No native chooser, network or user's files are used.
 */
class EquipmentDialogTest {
    @TempDir Path temporary;

    @Test void workbookImportCreatesDemandWithoutInventingWarehouseOrResolvingMissingEvidence() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        Path file = temporary.resolve("synthetic-catalogue.xlsx");
        try (var workbook = new XSSFWorkbook()) {
            var sheet = workbook.createSheet("Справочник"); var header = sheet.createRow(0);
            String[] headings = {"Артикул", "Номенклатура", "Всего", "Ремонт", "На складе", "В работе", "Зарезервировано", "Свободный остаток"};
            for (int i = 0; i < headings.length; i++) header.createCell(i).setCellValue(headings[i]);
            var row = sheet.createRow(1); row.createCell(0).setCellValue("0007"); row.createCell(1).setCellValue("Тестовая модель"); row.createCell(7).setCellValue(-2);
            try (var out = Files.newOutputStream(file)) { workbook.write(out); }
        }
        EquipmentService service = new EquipmentService(temporary.resolve("data"));
        AddonHost host = new AddonHost() {
            public Path dataDirectory() { return temporary.resolve("data"); }
            public ProjectContext currentProject() { return null; }
            public List<DemandSource> demandSources() { return List.of(); }
            public DemandSnapshot readDemand(String sourceId) { throw new UnsupportedOperationException(); }
        };
        AtomicReference<EquipmentDialog> holder = new AtomicReference<>();
        onEdt(() -> { EquipmentDialog dialog = new EquipmentDialog(null, host, service); dialog.addNotify(); holder.set(dialog); });
        EquipmentDialog dialog = holder.get();
        try {
            await(dialog, () -> true);
            onEdt(() -> assertFalse(dialog.questionsForTest().getParent().getParent().getParent().isVisible()));
            click(dialog, "▸ Вопросы и нехватка (0)");
            onEdt(() -> assertTrue(dialog.questionsForTest().getParent().getParent().getParent().isVisible()));
            click(dialog, "▾ Вопросы и нехватка (0)");
            onEdt(() -> dialog.importCatalogue(file, "Тестовый профиль"));
            await(dialog, () -> dialog.statusForTest().contains("Справочник принят"));
            onEdt(() -> { assertFalse(dialog.warehousesForTest().isEnabled()); assertEquals(1, dialog.warehousesForTest().getItemCount()); });
            onEdt(() -> dialog.presetListNameForTest("")); click(dialog, "Новый список"); await(dialog, () -> !dialog.draftForTest().isEmpty());
            click(dialog, "Добавить строку");
            onEdt(() -> {
                if (dialog.demandForTest().isEditing()) dialog.demandForTest().getCellEditor().cancelCellEditing();
                dialog.demandForTest().setValueAt("Тестовая модель", 0, 0); dialog.demandForTest().setValueAt(3, 0, 1);
            });
            click(dialog, "Сохранить и проверить список");
            await(dialog, () -> !rows(dialog.checkForTest().get("lines")).isEmpty());
            onEdt(() -> {
                Map<String, Object> checked = dialog.checkForTest();
                assertEquals(false, checked.get("complete")); assertEquals(false, checked.get("availabilityVerified"));
                Map<String, Object> line = rows(checked.get("lines")).get(0);
                assertEquals(3, integer(line.get("requested"))); assertEquals(true, checked.get("approximate"));
                // The negative report balance (-2) is never turned into stock: nothing is picked, all 3 are short.
                assertEquals(0, integer(line.get("selectedQuantity"))); assertEquals(3, integer(line.get("shortageQuantity")));
                assertTrue(dialog.statusForTest().contains("ориентировочно"));
                assertFalse(dialog.warehousesForTest().isEnabled());
                List<Map<String, Object>> questions = rows(checked.get("questions"));
                assertTrue(questions.stream().anyMatch(q -> "shortage".equals(q.get("type")) && !Boolean.FALSE.equals(q.get("resolvable"))));
            });
            // Mimic an engineer-confirmed model choice through the shared API,
            // then edit that selected row in the real table. Clearing its old
            // selection must also carry confirmation, otherwise save is rejected.
            AtomicReference<Map<String, Object>> current = new AtomicReference<>();
            onEdt(() -> current.set(dialog.draftForTest()));
            Map<String, Object> draft = current.get();
            Map<String, Object> selectedLine = copy(rows(draft.get("lines")).get(0));
            Map<String, Object> item = rows(service.call("equipment.search", object("snapshotId", draft.get("snapshotId"), "query", "Тестовая модель")).get("items")).get(0);
            selectedLine.put("itemId", item.get("itemId"));
            Map<String, Object> selected = service.call("equipment.draft.update", object("draftId", draft.get("draftId"), "draftRevision", draft.get("draftRevision"),
                    "mutationId", UUID.randomUUID().toString(), "confirmedByEngineer", true, "lines", List.of(selectedLine)));
            click(dialog, "Перечитать список");
            await(dialog, () -> integer(dialog.draftForTest().get("draftRevision")) == integer(selected.get("draftRevision")));
            onEdt(() -> dialog.demandForTest().setValueAt("Несуществующая позиция", 0, 0));
            click(dialog, "Сохранить и проверить список");
            await(dialog, () -> integer(dialog.draftForTest().get("draftRevision")) > integer(selected.get("draftRevision")));
            onEdt(() -> {
                Map<String, Object> edited = rows(dialog.draftForTest().get("lines")).get(0);
                assertEquals("Несуществующая позиция", edited.get("text")); assertNull(edited.get("itemId"));
            });
        } finally { onEdt(dialog::dispose); }
    }

    @Test void explicitWarehouseChecksShortageAndConcurrentEditKeepsUnsavedInput() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        EquipmentService service = new EquipmentService(temporary);
        Map<String, Object> snapshot;
        try (var input = getClass().getResourceAsStream("/equipment/snapshot.json")) {
            snapshot = new ObjectMapper().readValue(input, new TypeReference<>() {});
        }
        service.call("equipment.snapshot.import", object("snapshot", snapshot, "mutationId", UUID.randomUUID().toString()));
        AddonHost host = new AddonHost() {
            public Path dataDirectory() { return temporary; }
            public ProjectContext currentProject() { return null; }
            public List<DemandSource> demandSources() { return List.of(); }
            public DemandSnapshot readDemand(String sourceId) { throw new UnsupportedOperationException(); }
        };
        AtomicReference<EquipmentDialog> holder = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            EquipmentDialog dialog = new EquipmentDialog(null, host, service); dialog.addNotify(); holder.set(dialog);
        });
        EquipmentDialog dialog = holder.get();
        try {
            await(dialog, () -> dialog.warehousesForTest().getItemCount() == 2);
            onEdt(() -> assertEquals(0, dialog.warehousesForTest().getSelectedIndex(), "The first warehouse must not be selected automatically"));
            onEdt(() -> dialog.presetListNameForTest("")); click(dialog, "Новый список");
            await(dialog, () -> !dialog.draftForTest().isEmpty());
            click(dialog, "Добавить строку");
            onEdt(() -> {
                if (dialog.demandForTest().isEditing()) dialog.demandForTest().getCellEditor().cancelCellEditing();
                dialog.demandForTest().setValueAt("NovaStar MCTRL4K", 0, 0);
                dialog.demandForTest().setValueAt(4, 0, 1);
            });
            click(dialog, "Сохранить и проверить список");
            await(dialog, () -> rows(dialog.checkForTest().get("questions")).stream().anyMatch(q -> "warehouse".equals(q.get("type"))));
            onEdt(() -> dialog.warehousesForTest().setSelectedIndex(1));
            click(dialog, "Сохранить и проверить список");
            await(dialog, () -> !rows(dialog.checkForTest().get("lines")).isEmpty()
                    && "shortage".equals(rows(dialog.checkForTest().get("lines")).get(0).get("status")));
            AtomicReference<Map<String, Object>> current = new AtomicReference<>();
            onEdt(() -> {
                Map<String, Object> line = rows(dialog.checkForTest().get("lines")).get(0);
                assertEquals(3, integer(line.get("selectedQuantity")));
                assertEquals(1, integer(line.get("shortageQuantity")));
                current.set(dialog.draftForTest());
            });
            Map<String, Object> draft = current.get();
            Map<String, Object> changedLine = copy(rows(draft.get("lines")).get(0)); changedLine.put("quantity", 1);
            service.call("equipment.draft.update", object("draftId", draft.get("draftId"), "draftRevision", draft.get("draftRevision"),
                    "mutationId", UUID.randomUUID().toString(), "lines", List.of(changedLine)));
            // Force the interleaving get(old draft) -> agent update -> check(new
            // draft): a mixed-revision UI bundle must never reach applyBundle.
            assertTrue(assertThrows(IllegalStateException.class, () -> dialog.bundle(draft)).getMessage().contains("Черновик изменился"));
            onEdt(() -> dialog.demandForTest().setValueAt(2, 0, 1));
            click(dialog, "Сохранить и проверить список");
            await(dialog, () -> dialog.statusForTest().contains("Черновик изменился"));
            onEdt(() -> assertEquals(2, dialog.demandForTest().getValueAt(0, 1), "Keep the engineer's unsaved input after a revision conflict"));
            Map<String, Object> actual = service.call("equipment.draft.get", object("draftId", draft.get("draftId")));
            assertEquals(1, integer(rows(actual.get("lines")).get(0).get("quantity")));
        } finally { onEdt(dialog::dispose); }
    }

    private static void click(EquipmentDialog dialog, String title) throws Exception { onEdt(() -> findButton(dialog, title).doClick()); }
    private static JButton findButton(Container container, String title) {
        for (Component child : container.getComponents()) {
            if (child instanceof JButton button && button.getText().equals(title)) return button;
            if (child instanceof Container nested) { JButton found = findButton(nested, title); if (found != null) return found; }
        }
        return null;
    }
    private static void await(EquipmentDialog dialog, BooleanSupplier ready) throws Exception {
        long deadline = System.nanoTime() + 10_000_000_000L;
        AtomicReference<Boolean> done = new AtomicReference<>(false);
        while (System.nanoTime() < deadline) {
            onEdt(() -> done.set(!dialog.busyForTest() && ready.getAsBoolean()));
            if (done.get()) return;
            Thread.sleep(20);
        }
        AtomicReference<String> status = new AtomicReference<>(); onEdt(() -> status.set(dialog.statusForTest()));
        fail("Window did not reach expected state: " + status.get());
    }
    private static void onEdt(Runnable task) throws Exception { SwingUtilities.invokeAndWait(task); }
}
