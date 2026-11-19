package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.util.prefs.Preferences;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/**
 * Окно правки подписи блока схемы (To-Do v3.0, п. 16: «редактор названия блока вечно всплывает хрен знает где»). Раньше
 * это был {@code JOptionPane.showInputDialog(холст, …)}: окно центрировалось по огромному холсту с прокруткой и вылетало за
 * край экрана. Теперь оно по умолчанию стоит по центру окна приложения, как остальные редакторы. Кнопка «Закрепить»
 * запоминает положение: если окно сдвинули и закрепили, оно появляется там же при каждом следующем открытии, пока
 * закрепление не снимут.
 */
final class LabelEditDialog {

    private static final String PREF_NODE = "labelEditor";
    private static final String KEY_PINNED = "pinned";
    private static final String KEY_X = "x";
    private static final String KEY_Y = "y";

    private LabelEditDialog() {
    }

    private static Preferences prefs() {
        return Preferences.userNodeForPackage(LabelEditDialog.class).node(PREF_NODE);
    }

    /** Показывает окно и возвращает введённый текст; {@code null} — отмена. */
    static String show(Component parent, String title, String prompt, String initial) {
        Window owner = parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent);
        JDialog dlg = new JDialog(owner, title, JDialog.ModalityType.APPLICATION_MODAL);
        JTextField field = new JTextField(initial == null ? "" : initial, 28);
        String[] result = {null};

        JPanel body = new JPanel(new BorderLayout(0, 6));
        body.setBorder(BorderFactory.createEmptyBorder(10, 12, 6, 12));
        body.add(new JLabel(prompt), BorderLayout.NORTH);
        body.add(field, BorderLayout.CENTER);

        JToggleButton pin = new JToggleButton(UiText.get("stageDetails", "pin"));
        pin.setToolTipText(UiText.get("stageDetails", "pin.tip"));
        boolean pinned = false;
        Point saved = null;
        try {
            pinned = prefs().getBoolean(KEY_PINNED, false);
            if (pinned) {
                saved = new Point(prefs().getInt(KEY_X, 0), prefs().getInt(KEY_Y, 0));
            }
        } catch (RuntimeException ignored) {
            // нет доступа к настройкам — окно просто по центру
        }
        pin.setSelected(pinned && saved != null);
        JButton ok = new JButton("OK");
        JButton cancel = new JButton(UiText.get("stageDetails", "cancel"));
        ok.addActionListener(e -> {
            result[0] = field.getText();
            dlg.dispose();
        });
        cancel.addActionListener(e -> dlg.dispose());
        JPanel buttons = new JPanel(new BorderLayout());
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        left.add(pin);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 4));
        right.add(ok);
        right.add(cancel);
        buttons.add(left, BorderLayout.WEST);
        buttons.add(right, BorderLayout.EAST);

        dlg.getContentPane().add(body, BorderLayout.CENTER);
        dlg.getContentPane().add(buttons, BorderLayout.SOUTH);
        dlg.getRootPane().setDefaultButton(ok);
        dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        dlg.pack();

        if (pin.isSelected() && saved != null) {
            dlg.setLocation(saved);
        } else {
            dlg.setLocationRelativeTo(owner); // по центру окна приложения, как остальные редакторы
        }
        // закреплённое окно запоминает новое положение, когда его сдвинули; снятие закрепления забывает положение
        dlg.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentMoved(ComponentEvent e) {
                if (pin.isSelected()) {
                    savePosition(dlg.getLocation());
                }
            }
        });
        // положение сохраняется и при закрытии (любым способом), а не только по событию перемещения
        dlg.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                if (pin.isSelected()) {
                    savePosition(dlg.getLocation());
                }
            }
        });
        pin.addActionListener(e -> {
            try {
                if (pin.isSelected()) {
                    savePosition(dlg.getLocation());
                } else {
                    prefs().putBoolean(KEY_PINNED, false);
                }
            } catch (RuntimeException ignored) {
                // настройки недоступны — закрепление просто не сохранится
            }
        });
        SwingUtilities.invokeLater(() -> {
            field.requestFocusInWindow();
            field.selectAll();
        });
        dlg.setVisible(true);
        return result[0];
    }

    private static void savePosition(Point p) {
        try {
            prefs().putBoolean(KEY_PINNED, true);
            prefs().putInt(KEY_X, p.x);
            prefs().putInt(KEY_Y, p.y);
        } catch (RuntimeException ignored) {
            // не критично
        }
    }
}
