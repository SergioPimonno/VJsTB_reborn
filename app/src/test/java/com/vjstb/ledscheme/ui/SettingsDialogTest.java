package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.vjstb.ledscheme.model.NodeOrientation;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import javax.swing.JComboBox;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Единое окно «Настройки» (ветка dev_settings): поиск находит настройки по подписи, подсказке и ключевым словам; пара
 * «Сигнал | Питание» пишет значения в РАЗНЫЕ поля профиля (раньше они лежали в разных столбцах матрицы, и легко было
 * перепутать); окно забирает те же элементы, что и старые диалоги, а не копии.
 */
@com.vjstb.ledscheme.support.UiLanguage("ru")
class SettingsDialogTest {

    private static SettingsManager newSettings(File dir) {
        return new SettingsManager(new SettingsStore(new File(dir, "settings.json")));
    }

    @Test
    void searchMatchesEveryWordInAnyOrder() {
        assertTrue(SettingsDialog.matches("Ориентация блоков по умолчанию поворот", "поворот ориент"));
        assertTrue(SettingsDialog.matches("Папка экспорта каталог", "ЭКСПОРТ"));
        assertFalse(SettingsDialog.matches("Папка экспорта", "экспорт питание"));
        assertTrue(SettingsDialog.matches("что угодно", "   "), "пустой запрос не отсекает ничего");
    }

    @Test
    void sectionsSearchAndWiringModeWork(@TempDir Path dir) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Нет дисплея — UI-тест пропущен");
        SettingsManager settings = newSettings(dir.toFile());
        SwingUtilities.invokeAndWait(() -> {
            SettingsDialog d = new SettingsDialog(null, settings);
            try {
                assertTrue(d.sectionCount() >= 6, "разделы показаны списком слева");
                assertTrue(d.visibleLabels().contains("Язык интерфейса"));
                d.search("English");
                assertTrue(d.visibleLabels().contains("Язык интерфейса"));
                JComboBox<?> language = (JComboBox<?>) d.controlFor("Язык интерфейса");
                language.setSelectedItem("English");
                assertEquals("en", newSettings(dir.toFile()).getSettings().getInterfaceLanguage());
                d.search("");

                d.showSection(SettingsDialog.WIRING);
                List<String> labels = d.visibleLabels();
                assertTrue(labels.contains("Ориентация блоков по умолчанию"), "раздел «Коммутация гнёзд» не пуст");
                assertFalse(labels.contains("Контроль нагрузки"), "настройки только питания не видны в режиме «Сигнал»");

                // сигнал и питание пишут в разные поля профиля
                @SuppressWarnings("unchecked")
                JComboBox<NodeOrientation> signal = (JComboBox<NodeOrientation>) d.controlFor("Ориентация блоков по умолчанию");
                NodeOrientation[] all = NodeOrientation.values();
                NodeOrientation pickedSignal = all[(signal.getSelectedIndex() + 1) % all.length];
                signal.setSelectedItem(pickedSignal);
                assertEquals(pickedSignal, settings.activeProfile().getSignalDefaultOrientation());

                d.showWiringMode(true);
                assertTrue(d.visibleLabels().contains("Контроль нагрузки"), "в режиме «Питание» появились настройки питания");
                @SuppressWarnings("unchecked")
                JComboBox<NodeOrientation> power = (JComboBox<NodeOrientation>) d.controlFor("Ориентация блоков по умолчанию");
                assertNotNull(power);
                NodeOrientation pickedPower = all[(power.getSelectedIndex() + 1) % all.length];
                power.setSelectedItem(pickedPower);
                assertEquals(pickedPower, settings.activeProfile().getPowerDefaultOrientation());
                assertEquals(pickedSignal, settings.activeProfile().getSignalDefaultOrientation(),
                        "правка питания не затронула сигнал");

                // поиск по всем разделам
                d.search("папка");
                assertTrue(d.visibleLabels().contains("Папка экспорта"));
                assertFalse(d.visibleLabels().contains("Ориентация блоков по умолчанию"));
                d.search("zzzz-нет-такого");
                assertEquals(1, d.visibleLabels().size(), "остаётся только сообщение «Ничего не найдено»");
                assertTrue(d.visibleLabels().get(0).startsWith("Ничего не найдено"));
            } finally {
                d.dispose();
            }
        });
    }
}
