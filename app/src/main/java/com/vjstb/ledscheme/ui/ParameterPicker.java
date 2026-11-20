package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.theme.ParameterCatalog;
import com.vjstb.ledscheme.theme.ThemeParameter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.util.List;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import static com.vjstb.ledscheme.ui.ThemeStudioTools.t;

/**
 * "Choose a parameter": search over every value of the installed modules, however it is reached (a closed panel,
 * another stage). The same catalog serves drag-and-drop; the dialog also picks the view that fits the value.
 */
final class ParameterPicker extends JDialog {
    record Pick(ThemeParameter parameter, String kind) {}

    private final JTextField search = new JTextField();
    private final DefaultListModel<ThemeParameter> rows = new DefaultListModel<>();
    private final JList<ThemeParameter> list = new JList<>(rows);
    private final JComboBox<String> views = new JComboBox<>();
    private final JButton ok = new JButton(t("pick"));
    private final String preferred;
    private Pick result;

    private ParameterPicker(Component owner, String preferredKind) {
        super(SwingUtilities.getWindowAncestor(owner), t("parameterTitle"), ModalityType.APPLICATION_MODAL);
        this.preferred = preferredKind;
        setName("parameterPicker");
        JPanel content = new JPanel(new BorderLayout(6, 6));
        content.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        search.setName("parameterSearch");
        search.getAccessibleContext().setAccessibleName(t("parameterSearch"));
        search.setToolTipText(t("parameterSearch"));
        content.add(search, BorderLayout.NORTH);
        list.setName("parameterList");
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus) {
                var p = (ThemeParameter) value;
                String text = p.display(english()) + (p.writable() ? "" : "  · " + t("calculated"));
                return super.getListCellRendererComponent(l, text, index, sel, focus);
            }
        });
        content.add(new JScrollPane(list), BorderLayout.CENTER);
        JPanel south = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
        views.setName("parameterView");
        south.add(new JLabel(t("parameterView")));
        south.add(views);
        ok.setName("parameterOk");
        ok.addActionListener(e -> accept());
        south.add(ok);
        content.add(south, BorderLayout.SOUTH);
        setContentPane(content);
        search.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { fill(); }
            public void removeUpdate(DocumentEvent e) { fill(); }
            public void changedUpdate(DocumentEvent e) { fill(); }
        });
        list.addListSelectionListener(e -> showViews());
        list.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) { if (e.getClickCount() == 2) accept(); }
        });
        getRootPane().setDefaultButton(ok);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        fill();
        setSize(520, 420);
        setLocationRelativeTo(owner);
    }

    private static boolean english() { return "en".equals(UiText.locale().getLanguage()); }

    private void fill() {
        rows.clear();
        for (var p : ParameterCatalog.search(search.getText(), null)) rows.addElement(p);
        if (!rows.isEmpty()) list.setSelectedIndex(0);
        else showViews();
    }

    private void showViews() {
        views.removeAllItems();
        var p = list.getSelectedValue();
        ok.setEnabled(p != null);
        if (p == null) return;
        for (String kind : p.views()) views.addItem(t("widget." + kind));
        int at = p.views().indexOf(preferred);
        views.setSelectedIndex(Math.max(0, at));
    }

    private void accept() {
        var p = list.getSelectedValue();
        if (p == null || views.getSelectedIndex() < 0) return;
        result = new Pick(p, p.views().get(views.getSelectedIndex()));
        dispose();
    }

    /** Test hook: what the dialog would list for this query. */
    static List<ThemeParameter> candidates(String query) { return ParameterCatalog.search(query, null); }

    /** Shows the dialog; null when cancelled. {@code preferredKind} pre-selects the view when the value allows it. */
    static Pick choose(Component owner, String preferredKind) {
        var dialog = new ParameterPicker(owner, preferredKind);
        dialog.setVisible(true);
        return dialog.result;
    }
}
