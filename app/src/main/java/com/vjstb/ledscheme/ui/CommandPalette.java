package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.formdev.flatlaf.FlatClientProperties;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Палитра команд Ctrl+K (ветка {@code avetb_visuals}): поле поиска и список команд из {@link AppCommands}. Каждое слово запроса
 * должно встретиться в названии или группе ({@link SettingsDialog#matches}). Enter или двойной клик запускает команду, стрелки
 * двигают выбор из поля, Esc закрывает. Пока введён запрос, первой строкой идёт «Искать в настройках»: окно настроек
 * открывается с тем же запросом. Правый клик по команде закрепляет её на быстрой панели ({@link QuickPanel}) или убирает.
 */
final class CommandPalette {

    private final JFrame owner;
    private final SettingsManager settings;
    private final Supplier<List<AppCommands.Command>> commands;
    private final JDialog dialog;
    private final JTextField field = new JTextField();
    private final DefaultListModel<Object> model = new DefaultListModel<>();
    private final JList<Object> list = new JList<>(model);

    /** Строка «Искать в настройках» (не команда реестра). */
    private record SettingsSearch(String query) {
    }

    CommandPalette(JFrame owner, SettingsManager settings, Supplier<List<AppCommands.Command>> commands) {
        this.owner = owner;
        this.settings = settings;
        this.commands = commands;
        dialog = new JDialog(owner, false);
        dialog.setUndecorated(true);
        dialog.getRootPane().setBorder(BorderFactory.createLineBorder(UIManager.getColor("Component.borderColor") != null
                ? UIManager.getColor("Component.borderColor") : java.awt.Color.GRAY));

        field.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, UiText.get("mainMenus", "palette.placeholder"));
        field.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                refill();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                refill();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                refill();
            }
        });
        field.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                int n = model.size();
                if (e.getKeyCode() == KeyEvent.VK_DOWN && n > 0) {
                    list.setSelectedIndex(Math.min(n - 1, list.getSelectedIndex() + 1));
                    e.consume();
                } else if (e.getKeyCode() == KeyEvent.VK_UP && n > 0) {
                    list.setSelectedIndex(Math.max(0, list.getSelectedIndex() - 1));
                    e.consume();
                } else if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    runSelected();
                    e.consume();
                } else if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    dialog.setVisible(false);
                    e.consume();
                }
            }
        });
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new Renderer());
        list.setFixedCellHeight(30);
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    runSelected();
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                popup(e);
            }
        });
        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Component.borderColor")));
        scroll.setPreferredSize(new Dimension(560, 300));
        JPanel root = new JPanel(new BorderLayout());
        root.add(field, BorderLayout.NORTH);
        root.add(scroll, BorderLayout.CENTER);
        dialog.setContentPane(root);
        dialog.pack();
        // закрывается, когда фокус уходит из окна палитры
        dialog.addWindowFocusListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowLostFocus(java.awt.event.WindowEvent e) {
                dialog.setVisible(false);
            }
        });
    }

    void open() {
        field.setText("");
        refill();
        dialog.setLocation(owner.getX() + (owner.getWidth() - dialog.getWidth()) / 2, owner.getY() + 90);
        dialog.setVisible(true);
        field.requestFocusInWindow();
    }

    private void refill() {
        String q = field.getText().trim();
        model.clear();
        List<Object> rows = new ArrayList<>();
        if (!q.isEmpty()) {
            rows.add(new SettingsSearch(q));
        }
        for (AppCommands.Command c : commands.get()) {
            if (q.isEmpty() || SettingsDialog.matches(c.title() + " " + c.group(), q)) {
                rows.add(c);
            }
        }
        rows.forEach(model::addElement);
        if (!rows.isEmpty()) {
            // при запросе выбрана первая подходящая команда, а не «Искать в настройках»
            list.setSelectedIndex(rows.size() > 1 && rows.get(0) instanceof SettingsSearch ? 1 : 0);
        }
    }

    private void runSelected() {
        Object sel = list.getSelectedValue();
        if (sel == null) {
            return;
        }
        dialog.setVisible(false);
        if (sel instanceof SettingsSearch s) {
            SettingsDialog.openSearch(owner, settings, s.query());
        } else if (sel instanceof AppCommands.Command c) {
            SwingUtilities.invokeLater(c.run());
        }
    }

    private void popup(MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        int i = list.locationToIndex(e.getPoint());
        if (i < 0 || !(model.get(i) instanceof AppCommands.Command c)) {
            return;
        }
        list.setSelectedIndex(i);
        boolean pinned = settings.activeProfile().getQuickCommands().contains(c.id());
        JPopupMenu m = new JPopupMenu();
        JMenuItem item = new JMenuItem(pinned ? UiText.get("mainMenus", "palette.unpin") : UiText.get("mainMenus", "palette.pin"));
        item.addActionListener(ev -> {
            List<String> ids = new ArrayList<>(settings.activeProfile().getQuickCommands());
            if (pinned) {
                ids.remove(c.id());
            } else {
                ids.add(c.id());
            }
            settings.setQuickCommands(ids);
            list.repaint();
        });
        m.add(item);
        m.show(list, e.getX(), e.getY());
    }

    private final class Renderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus) {
            String text;
            if (value instanceof SettingsSearch s) {
                text = UiText.get("mainMenus", "palette.searchSettings", s.query());
            } else {
                AppCommands.Command c = (AppCommands.Command) value;
                boolean pinned = settings.activeProfile().getQuickCommands().contains(c.id());
                text = "<html>" + (pinned ? "★ " : "") + c.title() + "  <font color='gray'>" + c.group() + "</font></html>";
            }
            super.getListCellRendererComponent(l, text, index, sel, false);
            setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));
            return this;
        }
    }
}
