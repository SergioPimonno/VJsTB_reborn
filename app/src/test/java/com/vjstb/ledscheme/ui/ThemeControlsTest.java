package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.theme.VisualTheme.Control;
import com.vjstb.ledscheme.theme.VisualTheme.Label;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ThemeControlsTest {
    private static JButton button(String id) {
        JButton button = new JButton(id);
        button.putClientProperty(ThemeControls.ID, id);
        return button;
    }

    @Test void resourceKeysAreStableAcrossLanguagesAndDoNotMatchUserData() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String original = UiText.locale().getLanguage();
            try {
                String id = "swing/stageNavigation.guide";
                Control override = new Control(new Label("Помощь", "Help"), new Label("Описание", "Description"), "accent", null);
                for (String lang : new String[]{"ru", "en"}) {
                    UiText.initialize(lang);
                    String caption = UiText.get("stageNavigation", "guide");
                    JPanel row = new JPanel();
                    JButton user = new JButton(new String(caption));
                    JButton app = new JButton(caption);
                    AtomicReference<String> command = new AtomicReference<>();
                    app.addActionListener(e -> command.set(e.getActionCommand()));
                    app.setMnemonic('G');
                    row.add(app);
                    row.add(user);
                    ThemeControls.scan(row, Map.of(id, override));
                    assertEquals(lang.equals("en") ? "Help" : "Помощь", app.getText());
                    assertEquals(lang.equals("en") ? "Description" : "Описание", app.getToolTipText());
                    assertEquals(Palette.ACCENT, app.getForeground());
                    assertEquals('G', app.getMnemonic());
                    app.doClick(0);
                    assertEquals(caption, command.get());
                    assertEquals(caption, user.getText());
                    assertNull(user.getToolTipText());
                    assertTrue(ThemeControls.catalog().containsKey(id));
                }
            } finally { UiText.initialize(original); }
        });
    }

    @Test void explicitIdsWinAndInvalidIdsLeaveControlsUntouched() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JPanel row = new JPanel();
            String label = UiText.get("stageNavigation", "guide");
            JButton explicit = new JButton(label);
            explicit.putClientProperty(ThemeControls.ID, "tools:guide/primary-1");
            explicit.setActionCommand("help");
            JButton invalid = new JButton(label);
            invalid.putClientProperty(ThemeControls.ID, "../invalid key");
            JButton icon = new JButton();
            icon.setToolTipText(UiText.get("stageNavigation", "guide.tip"));
            row.add(explicit); row.add(invalid); row.add(icon);
            var control = new Control(new Label("title", "title"), null, "standard", null);
            ThemeControls.scan(row, Map.of("tools:guide/primary-1", control, "swing/stageNavigation.guide.tip", control));
            assertEquals("title", explicit.getText());
            assertEquals("help", explicit.getActionCommand());
            assertEquals("title", icon.getText());
            assertEquals(label, invalid.getText());
            assertFalse(ThemeControls.catalog().containsKey("../invalid key"));
            assertThrows(UnsupportedOperationException.class, () -> ThemeControls.catalog().clear());
        });
    }

    @Test void scopedTranslationsKeepOneResourceCodeAndRestoreTheUiLanguage() {
        String before = UiText.locale().getLanguage();
        String other = before.equals("ru") ? "en" : "ru";
        String code = UiText.codeOf(UiText.get("stageNavigation", "guide"));
        UiText.withExportLanguage(other, () -> {
            assertEquals(other, UiText.locale().getLanguage());
            assertEquals(code, UiText.codeOf(UiText.get("stageNavigation", "guide")));
            return null;
        });
        assertEquals(before, UiText.locale().getLanguage());
    }

    @Test void ordersOnlyButtonSlotsWithoutReplacingActionsOrTouchingForms() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            var overrides = Map.of("b", new Control(null, null, "quiet", 0),
                    "c", new Control(null, null, null, 0));
            for (JComponent row : new JComponent[]{new JPanel(new FlowLayout()), new JPanel(new GridLayout(1, 0)), new JToolBar()}) {
                JButton a = button("a"), b = button("b"), c = button("c");
                JLabel x = new JLabel("X"), y = new JLabel("Y");
                var action = new AbstractAction("B") {
                    @Override public void actionPerformed(ActionEvent e) { fail("Discovery dispatched an action"); }
                };
                b.setAction(action);
                b.setEnabled(false);
                row.add(a); row.add(x); row.add(b); row.add(y); row.add(c);
                ThemeControls.scan(row, overrides);
                ThemeControls.scan(row, overrides);
                assertArrayEquals(new Component[]{b, x, c, y, a}, row.getComponents());
                assertSame(action, b.getAction());
                assertFalse(b.isEnabled());
                assertEquals(Palette.MUTED, b.getForeground());
                assertEquals(1, b.getActionListeners().length);
            }
            for (LayoutManager layout : new LayoutManager[]{new FlowLayout(), new GridBagLayout(), new GridLayout(2, 2)}) {
                JPanel form = new JPanel(layout);
                form.add(button("a")); form.add(new JTextField()); form.add(button("b"));
                Component[] before = form.getComponents();
                ThemeControls.scan(form, overrides);
                assertArrayEquals(before, form.getComponents());
            }
        });
    }

    @Test void discoversNewDialogsAndButtonsAddedAfterOpening() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
        var listener = new ThemeControls.Discovery(Map.of("dynamic.control",
                new Control(null, new Label("tip", "tip"), null, null)));
        var dialog = new AtomicReference<JDialog>();
        var late = button("dynamic.control");
        try {
            SwingUtilities.invokeAndWait(() -> {
                Toolkit.getDefaultToolkit().addAWTEventListener(listener, AWTEvent.CONTAINER_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK);
                dialog.set(new JDialog());
                dialog.get().setContentPane(new JPanel());
                dialog.get().pack();
                dialog.get().setVisible(true);
            });
            SwingUtilities.invokeAndWait(() -> dialog.get().getContentPane().add(late));
            SwingUtilities.invokeAndWait(() -> assertEquals("tip", late.getToolTipText()));
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                Toolkit.getDefaultToolkit().removeAWTEventListener(listener);
                if (dialog.get() != null) dialog.get().dispose();
            });
        }
    }
}
