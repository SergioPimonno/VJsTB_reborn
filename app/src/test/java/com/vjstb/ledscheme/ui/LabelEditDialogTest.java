package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.UUID;
import java.util.prefs.Preferences;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JToggleButton;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** To-Do v3.0, п. 16: окно названия блока стоит по центру окна приложения, а «Закрепить» запоминает его положение. */
class LabelEditDialogTest {

    private static JDialog dialog() {
        for (Window w : Window.getWindows()) {
            if (w instanceof JDialog d && d.isShowing() && "Название блока".equals(d.getTitle())) {
                return d;
            }
        }
        return null;
    }

    private static <T extends Component> T find(Container c, Class<T> type, String text) {
        for (Component ch : c.getComponents()) {
            if (type.isInstance(ch)) {
                String t = ch instanceof JButton b ? b.getText() : ch instanceof JToggleButton tb ? tb.getText() : null;
                if (text == null || text.equals(t)) {
                    return type.cast(ch);
                }
            }
            if (ch instanceof Container cc) {
                T r = find(cc, type, text);
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    /** Диалог модальный и блокирует EDT вложенным циклом: проверку запускаем таймером, пока он открыт. */
    private static void runWhenShown(Runnable r) {
        javax.swing.Timer t = new javax.swing.Timer(400, e -> r.run());
        t.setRepeats(false);
        t.start();
    }

    private static String showOnEdt(JFrame frame, String initial) throws Exception {
        String[] out = new String[1];
        javax.swing.SwingUtilities.invokeAndWait(() -> out[0] = LabelEditDialog.show(frame, "Название блока", "Подпись:", initial));
        return out[0];
    }

    /**
     * Это интеграционная проверка реального хранилища настроек. WindowsPreferences
     * может только записать предупреждение об отказе доступа к реестру и вернуть
     * default вместо сохранённого значения, поэтому отсутствия исключения мало.
     */
    private static Preferences writablePreferences() {
        String probeKey = "label-dialog-test-" + UUID.randomUUID();
        String probeValue = UUID.randomUUID().toString();
        Preferences node = null;
        boolean writable = false;
        String reason = "записанное пробное значение не прочитано обратно";
        try {
            node = Preferences.userNodeForPackage(LabelEditDialog.class).node("labelEditor");
            node.put(probeKey, probeValue);
            writable = probeValue.equals(node.get(probeKey, null));
        } catch (RuntimeException error) {
            reason = error.toString();
        } finally {
            if (node != null) {
                try { node.remove(probeKey); }
                catch (RuntimeException error) { writable = false; reason = error.toString(); }
            }
        }
        Assumptions.assumeTrue(writable, "Хранилище Preferences недоступно для проверки закрепления окна: " + reason);
        return node;
    }

    @Test
    @Timeout(15)
    void opensCenteredOnTheAppWindowAndPinRemembersTheMovedPosition() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        Preferences node = writablePreferences();
        node.putBoolean("pinned", false);
        JFrame frame = new JFrame("owner");
        try {
            frame.setBounds(300, 200, 800, 500);
            frame.setVisible(true);
            // 1) без закрепления — по центру окна приложения
            runWhenShown(() -> {
                JDialog d = dialog();
                assertNotNull(d);
                Point c = new Point(d.getX() + d.getWidth() / 2, d.getY() + d.getHeight() / 2);
                assertEquals(700, c.x, 6, "по центру окна приложения по X");
                assertEquals(450, c.y, 6, "и по Y");
                // 2) закрепляем, сдвигаем
                find(d, JToggleButton.class, "Закрепить").doClick();
                // setLocation ставит componentMoved в очередь EDT. Закрываем
                // окно только после доставки перемещения, иначе проверяем
                // гонку dispose с сохранением координат, а не закрепление.
                d.addComponentListener(new ComponentAdapter() {
                    @Override
                    public void componentMoved(ComponentEvent e) {
                        if (d.getLocation().equals(new Point(120, 90))) {
                            d.removeComponentListener(this);
                            javax.swing.SwingUtilities.invokeLater(() -> find(d, JButton.class, "Отмена").doClick());
                        }
                    }
                });
                d.setLocation(120, 90);
            });
            assertNull(showOnEdt(frame, "A"));
            // 3) закреплено — следующее окно на том же месте
            Point[] seen = new Point[1];
            runWhenShown(() -> {
                JDialog d = dialog();
                assertNotNull(d);
                seen[0] = d.getLocation();
                find(d, JButton.class, "OK").doClick();
            });
            String result = showOnEdt(frame, "B");
            assertEquals("B", result, "OK возвращает введённый текст");
            assertTrue(Math.abs(seen[0].x - 120) <= 2 && Math.abs(seen[0].y - 90) <= 2, "закреплённое положение " + seen[0]);
        } finally {
            node.putBoolean("pinned", false);
            frame.dispose();
        }
    }
}
