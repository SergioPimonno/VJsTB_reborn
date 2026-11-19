package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.theme.VisualTheme.Control;
import com.vjstb.ledscheme.theme.VisualTheme.Label;
import java.awt.*;
import java.awt.event.ContainerEvent;
import java.awt.event.WindowEvent;
import java.util.*;
import java.util.regex.Pattern;
import javax.swing.*;

/** Startup-scoped presentation overrides. The catalog retains strings only, never components or actions. */
public final class ThemeControls {
    public static final String ID = "ave.theme.id";
    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:/-]{0,199}");
    private static final Map<String, String> CATALOG = new TreeMap<>();
    private record Face(String text,String tip,Color foreground, Object style) {}
    private static final Object STUDIO_FACE = new Object();
    static String keyOf(AbstractButton button) {
        // The first click can arrive before the deferred window-open scan has discovered this button.
        if (button.getClientProperty(APPLIED) == null && EventQueue.isDispatchThread()) {
            var theme = StartupTheme.active();
            discover(button, theme == null ? Map.of() : theme.controls());
        }
        return (String) button.getClientProperty(APPLIED);
    }

    static void previewFaces(Container root, Map<String,Control> controls) {
        for(Component child:root.getComponents()) {
            if(child instanceof AbstractButton b && b.getClientProperty(STUDIO_FACE) instanceof Face original){
                b.setText(original.text()); b.setToolTipText(original.tip()); b.setForeground(original.foreground()); b.putClientProperty("FlatLaf.style",original.style());
                Control control=controls.get(keyOf(b));
                if(control!=null) applyControl(b,control);
            }
            if(child instanceof Container container) previewFaces(container,controls);
        }
    }
    private static final Object APPLIED = new Object();
    private static boolean installed;

    private ThemeControls() {}

    public static Map<String, String> catalog() {
        synchronized (CATALOG) {
            return Collections.unmodifiableMap(new TreeMap<>(CATALOG));
        }
    }

    public static void install() {
        if (!EventQueue.isDispatchThread()) {
            EventQueue.invokeLater(ThemeControls::install);
            return;
        }
        if (installed) return;
        installed = true;
        var theme = StartupTheme.active();
        var discovery = new Discovery(theme == null ? Map.of() : theme.controls());
        Toolkit.getDefaultToolkit().addAWTEventListener(discovery,
                AWTEvent.CONTAINER_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK);
        for (Window window : Window.getWindows()) {
            if (window.isDisplayable()) scan(window, discovery.controls);
        }
    }

    static final class Discovery implements java.awt.event.AWTEventListener {
        final Map<String, Control> controls;
        private final Set<Container> pending = Collections.newSetFromMap(new IdentityHashMap<>());

        Discovery(Map<String, Control> controls) { this.controls = controls; }

        @Override public void eventDispatched(AWTEvent event) {
            Container root;
            if (event instanceof ContainerEvent e && e.getID() == ContainerEvent.COMPONENT_ADDED) {
                root = e.getContainer();
            } else if (event instanceof WindowEvent e && e.getID() == WindowEvent.WINDOW_OPENED) {
                root = e.getWindow();
            } else return;
            if (!EventQueue.isDispatchThread()) {
                EventQueue.invokeLater(() -> schedule(root));
            } else schedule(root);
        }

        private void schedule(Container root) {
            if (!pending.add(root) || pending.size() > 1) return;
            // Wait until the caller has finished configuring and attaching this row.
            EventQueue.invokeLater(() -> {
                var batch = new ArrayList<>(pending);
                pending.clear();
                for (Container parent : batch) {
                    if (parent.isDisplayable()) scan(parent, controls);
                }
            });
        }
    }

    static void scan(Component node, Map<String, Control> controls) {
        if (node instanceof AbstractButton button) discover(button, controls);
        if (node instanceof JMenu menu) {
            for (Component child : menu.getMenuComponents()) scan(child, controls);
        }
        if (node instanceof Container container) {
            for (Component child : container.getComponents()) scan(child, controls);
            if (!controls.isEmpty()) orderRow(container, controls);
        }
    }

    private static void discover(AbstractButton button, Map<String, Control> controls) {
        if (button.getClientProperty(APPLIED) != null) return;
        Object explicit = button.getClientProperty(ID);
        String caption = button.getText();
        String code = UiText.codeOf(caption);
        if (code == null && (caption == null || caption.isEmpty())) {
            caption = button.getToolTipText();
            code = UiText.codeOf(caption);
        }
        if ((explicit != null && !(explicit instanceof String)) || (explicit == null && code == null)) return;
        String id = explicit == null ? context(button) + "/" + code : explicit.toString();
        if (!VALID.matcher(id).matches()) return;
        if (code != null) button.putClientProperty("ave.theme.originalTextKey", code);
        synchronized (CATALOG) {
            if (CATALOG.size() < 4096 && !CATALOG.containsKey(id)) {
                if (code == null) caption = button.getToolTipText();
                CATALOG.put(id, UiText.codeOf(caption) == null ? id : caption + " (" + id + ")");
            }
        }
        button.putClientProperty(APPLIED, id);
        if(System.getProperty("ave.studio.session")!=null)
            button.putClientProperty(STUDIO_FACE,new Face(button.getText(),button.getToolTipText(),button.getForeground(),button.getClientProperty("FlatLaf.style")));
        Control control = controls.get(id);
        if (control != null) applyControl(button,control);
    }

    private static void applyControl(AbstractButton button,Control control) {
        if (control.label() != null) {
            // Swing falls back to the caption for action commands; keep the original command.
            if (button.getModel().getActionCommand() == null) {
                button.putClientProperty("ave.theme.captionCommand", Boolean.TRUE);
                button.setActionCommand(button.getActionCommand());
            }
            button.setText(localized(control.label()));
        }
        if (control.description() != null) button.setToolTipText(localized(control.description()));
        applyButtonStyle(button, control.style());
    }

    static void applyButtonStyle(AbstractButton button,String style) {
        if (style == null || "standard".equals(style)) return;
        String accent = String.format("#%06X", Palette.ACCENT.getRGB() & 0xffffff);
        String css = switch (style) {
            case "filled" -> "background: " + accent + "; foreground: " +
                    (Palette.ACCENT.getRed()*299 + Palette.ACCENT.getGreen()*587 + Palette.ACCENT.getBlue()*114 > 150000 ? "#111111" : "#ffffff");
            case "outline" -> "borderColor: " + accent + "; borderWidth: 2";
            case "pill" -> "arc: 999; margin: 4,16,4,16";
            default -> null;
        };
        if (css != null && (button instanceof JButton || button instanceof JToggleButton
                && !(button instanceof JCheckBox || button instanceof JRadioButton))) {
            Object base = button.getClientProperty("FlatLaf.style");
            if (base instanceof java.util.Map<?,?> props) {
                var combined = new java.util.LinkedHashMap<Object,Object>(props);
                combined.putAll(com.formdev.flatlaf.ui.FlatStylingSupport.parse(css));
                button.putClientProperty("FlatLaf.style", combined);
            } else button.putClientProperty("FlatLaf.style", base instanceof String text ? text + "; " + css : css);
        }
        if ("accent".equals(style)) button.setForeground(Palette.ACCENT);
        if ("quiet".equals(style)) button.setForeground(Palette.MUTED);
    }

    private static String localized(Label label) {
        return UiText.en() ? label.en() : label.ru();
    }

    private static String context(Component component) {
        for (Component c = component; c != null;
                c = c instanceof JPopupMenu popup ? popup.getInvoker() : c.getParent()) {
            if (c instanceof JComponent panel && Boolean.TRUE.equals(panel.getClientProperty(ThemeElementCatalog.PLAIN_ROW))) continue;
            String name = c.getClass().getName();
            if (name.startsWith("com.vjstb.ledscheme.")) {
                name = name.substring("com.vjstb.ledscheme.".length());
                int inner = name.indexOf('$');
                return inner < 0 ? name : name.substring(0, inner);
            }
            if (c instanceof Window) break;
        }
        return "swing";
    }

    private static void orderRow(Container row, Map<String, Control> controls) {
        if (row instanceof StageSwitcher) return; // Its navigation model owns stage order.
        LayoutManager layout = row.getLayout();
        boolean gridRow = layout instanceof GridLayout grid && (grid.getRows() == 1
                || grid.getRows() == 0 && grid.getColumns() >= row.getComponentCount());
        if (!(layout instanceof FlowLayout || gridRow || row instanceof JToolBar)) return;

        var slots = new ArrayList<Integer>();
        var buttons = new ArrayList<AbstractButton>();
        var orders = new IdentityHashMap<AbstractButton, Integer>();
        for (Component child : row.getComponents()) {
            if (child instanceof AbstractButton button) {
                slots.add(row.getComponentZOrder(button));
                buttons.add(button);
                Object id = button.getClientProperty(APPLIED);
                Control control = id instanceof String key ? controls.get(key) : null;
                if (control != null && control.order() != null) orders.put(button, control.order());
            } else if (!(row instanceof JToolBar || child instanceof JLabel || child instanceof JSeparator
                    || child instanceof Box.Filler || child instanceof QuickPanel)) {
                return; // An editor, nested panel or other form control makes this a managed form.
            }
        }
        if (orders.isEmpty()) return;
        buttons.sort(Comparator.comparingInt(b -> orders.getOrDefault(b, Integer.MAX_VALUE)));
        boolean changed = false;
        for (int i = 0; i < buttons.size(); i++) {
            int slot = slots.get(i);
            AbstractButton wanted = buttons.get(i);
            int from = row.getComponentZOrder(wanted);
            if (from == slot) continue;
            Component displaced = row.getComponent(slot);
            row.setComponentZOrder(wanted, slot);
            row.setComponentZOrder(displaced, from);
            changed = true;
        }
        if (changed) {
            row.revalidate();
            row.repaint();
        }
    }
}
