package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.border.CompoundBorder;
import javax.swing.border.TitledBorder;
import javax.swing.plaf.UIResource;
import javax.swing.table.JTableHeader;
import javax.swing.text.JTextComponent;

/** Snapshot of selectable components in the main window. Call on the Swing event thread.
 * IDs describe native ownership and roles. Never use displayed text, coordinates or sibling indices as keys. */
public final class ThemeElementCatalog {
    /** Optional stable local role for controls and repeated model-backed rows. */
    public static final String ROLE = "ave.theme.elementRole";
    static final String PLAIN_ROW = "ave.theme.plainRow";
    static final String ORIGINAL_CONTENT = "ave.theme.originalContent";
    static final String STAGE_INSTANCE = "ave.theme.stageInstance";
    static final String ELEMENT_BOUNDS = "ave.theme.elementBounds";
    static final String ELEMENT_HIDDEN = "ave.theme.elementHidden";

    public record Item(String id, String label, JComponent component, Rectangle bounds, int depth) {
        public Item { bounds = new Rectangle(bounds); }
        @Override public Rectangle bounds() { return new Rectangle(bounds); }
    }

    private ThemeElementCatalog() {}

    public static List<Item> scan(JFrame frame) {
        Object shell = frame.getRootPane().getClientProperty("ave.theme.shell");
        return scan(frame.getContentPane(), shell instanceof String id ? id : "native");
    }

    static List<Item> scan(Container content, String shell) {
        Walker walker = new Walker(shell);
        Rectangle frame = new Rectangle(0, 0, content.getWidth(), content.getHeight());
        walker.children(content, walker.prefix, frame, frame, frame, 1, false, true);
        return walker.items.stream().filter(item -> !walker.conflicts.contains(item.id())).toList();
    }

    /** Check explicit visibility overrides, including inactive stage cards without activating them. */
    static Map<String,Boolean> capabilityAccess(JFrame frame, List<StagePanel> stages, Set<String> hidden,
                                                 Set<String> alternateButtons) {
        Walker w = reviewWalker(frame);
        w.hiddenIds = hidden;
        w.alternates = alternateButtons;
        visitStages(frame, stages, w);
        return w.access;
    }

    static List<String> attachmentNotes(MainFrame frame, com.fasterxml.jackson.databind.node.ObjectNode draft) {
        var links = new java.util.LinkedHashMap<String,String>();
        Walker w = reviewWalker(frame);
        w.hiddenIds = new HashSet<>();
        w.dependencyLabels = new HashMap<>();
        w.hiddenDependencies = new HashSet<>();
        draft.path("elements").fields().forEachRemaining(e -> {
            if (e.getValue().path("hidden").asBoolean()) w.hiddenIds.add(e.getKey());
            else if (e.getValue().has("anchor")) {
                String panel = e.getValue().path("anchor").path("panel").asText();
                links.put(e.getKey(), panel);
                w.dependencyLabels.put(e.getKey(), null);
                w.dependencyLabels.put(panel, null);
            }
        });
        if (links.isEmpty() || w.hiddenIds.isEmpty()) return List.of();
        visitStages(frame, frame.studioPanels(), w);
        var notes = new ArrayList<String>();
        links.forEach((button,panel) -> {
            if (w.hiddenDependencies.contains(panel) && w.dependencyLabels.get(button) != null)
                notes.add(ThemeStudioTools.t("hiddenAnchor", w.dependencyLabels.get(button), w.dependencyLabels.get(panel)));
        });
        return notes;
    }

    static List<Item> commandComponents(MainFrame frame, boolean allStages) {
        Walker w = reviewWalker(frame);
        w.collectCommands = true;
        visitStages(frame, allStages ? frame.studioPanels() : List.of(), w);
        return w.items.stream().filter(item -> allStages || item.component().isShowing()).filter(item -> !w.conflicts.contains(item.id())).toList();
    }

    private static Walker reviewWalker(JFrame frame) {
        Walker w = new Walker(Objects.toString(frame.getRootPane().getClientProperty("ave.theme.shell"), "native"));
        w.access = new HashMap<>();
        w.hiddenIds = Set.of();
        w.alternates = Set.of();
        return w;
    }

    private static void visitStages(JFrame frame, List<StagePanel> stages, Walker w) {
        Rectangle r = new Rectangle();
        w.children(frame.getContentPane(),w.prefix,r,r,r,1,false,true);
        for (StagePanel stage : stages) {
            JComponent panel = stage.component();
            if (SwingUtilities.isDescendingFrom(panel,frame.getContentPane())) continue;
            String id = w.idFor("stage\0" + stage.stageId() + "\0" + Objects.toString(panel.getClientProperty(STAGE_INSTANCE),"0"));
            w.children(panel,id,r,r,r,1,false,!w.hiddenIds.contains(id));
        }
    }

    public static final String CAPABILITY = "ave.theme.capability";
    private static final class Walker {
        boolean collectCommands;
        Map<String,Boolean> access;
        Set<String> hiddenIds, alternates;
        Map<String,String> dependencyLabels;
        Set<String> hiddenDependencies;
        String idFor(String path) {
            return prefix + "/" + HexFormat.of().formatHex(hash.digest(path.getBytes(StandardCharsets.UTF_8)), 0, 16);
        }
        final Map<JComponent,String> originalPaths = new java.util.IdentityHashMap<>();
        final String prefix;
        final List<Item> items = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        final Set<String> conflicts = new HashSet<>();
        final MessageDigest hash;

        Walker(String shell) {
            prefix = "live/" + (shell.matches("[A-Za-z0-9_-]{1,40}") ? shell : "native");
            try {
                hash = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException impossible) {
                throw new AssertionError(impossible);
            }
        }

        void children(Container parent, String path, Rectangle parentBounds, Rectangle clip, Rectangle frame,
                      int depth, boolean sharedPath, boolean active) {
            // Reserve roles even for hidden siblings so switching cards or selecting a tab cannot steal an ID.
            Map<String, Integer> counts = new HashMap<>();
            var children = new ArrayList<Child>();
            for (Component child : nativeChildren(parent)) {
                if (!(child instanceof JComponent c) || excluded(c)) continue;
                String key = segment(parent, c);
                children.add(new Child(c, key));
                counts.merge(key, 1, Integer::sum);
            }
            for (Child child : children) {
                JComponent c = child.component;
                boolean shared = sharedPath || counts.get(child.key) != 1;
                boolean selected = !(parent instanceof JTabbedPane tabs) || c == tabs.getSelectedComponent();
                boolean live = active && selected && c.isVisible();
                // Identical wrappers can still contain independent named controls. Traverse both branches;
                // even a hidden branch reserves its descendants' keys when they share a path.
                if (access == null && !live && !shared) continue;
                boolean hidden = Boolean.TRUE.equals(c.getClientProperty(ELEMENT_HIDDEN));
                Rectangle applied = c.getClientProperty(ELEMENT_BOUNDS) instanceof Rectangle r ? r : null;
                Rectangle bounds = new Rectangle(c.getBounds());
                bounds.translate(parentBounds.x, parentBounds.y);
                if (applied != null) bounds = new Rectangle(applied);
                Rectangle visible = bounds.intersection(applied == null ? clip : frame);
                String nativePath = originalPaths.getOrDefault(c, path + "\0" + child.key);
                if (c.getClientProperty(ORIGINAL_CONTENT) instanceof JComponent original) {
                    originalPaths.put(original, path + "\0" + segment(original, slot(parent, c)));
                }
                if (c instanceof StagePanel stage) {
                    nativePath = "stage\0" + stage.stageId() + "\0" + Objects.toString(c.getClientProperty(STAGE_INSTANCE), "0");
                } else if (property(c, ThemeControls.ID) != null) {
                    String owner = shellControlOwner(c);
                    if (owner != null) nativePath = "shellControl\0" + owner + "\0" + property(c, ThemeControls.ID);
                }
                String id = idFor(nativePath);
                if (access != null) {
                    if (collectCommands && (c instanceof AbstractButton button && selectable(c) && (button.getActionListeners().length > 0 || button.getItemListeners().length > 0)
                            || !c.getInheritsPopupMenu() && c.getComponentPopupMenu() != null
                            || c.getClass().getName().startsWith("com.vjstb.") && c.getActionMap().keys() != null)) {
                        if (!seen.add(id)) conflicts.add(id);
                        items.add(new Item(id, label(c), c, bounds, depth));
                    }
                    boolean reachable = active && !hiddenIds.contains(id);
                    if (dependencyLabels != null && dependencyLabels.containsKey(id)) {
                        dependencyLabels.put(id, label(c));
                        if (!reachable) hiddenDependencies.add(id);
                    }
                    String role = property(c,CAPABILITY);
                    if (role != null) access.merge(role, reachable || (active && alternates.contains(id)), Boolean::logicalOr);
                    children(c,id,bounds,clip,frame,depth+1,shared,reachable);
                    continue;
                }
                if (!seen.add(id)) conflicts.add(id);
                boolean placedView = parent instanceof JViewport viewport && viewport.getView() == c
                        && viewport.getClientProperty(ELEMENT_BOUNDS) instanceof Rectangle;
                if (live && !visible.isEmpty() && !(c instanceof JViewport) && selectable(c)) {
                    items.add(new Item(id, label(c), c, placedView ? clip : bounds, depth));
                }
                // A child placed in the frame overlay can be visible outside its native parent's clip.
                boolean hiddenView = placedView && Boolean.TRUE.equals(((JViewport) parent).getClientProperty(ELEMENT_HIDDEN));
                if ((!hidden || c instanceof JViewport) && !hiddenView) {
                    children(c, id, bounds, visible, frame, depth + 1, shared, live);
                }
            }
        }
    }

    private record Child(JComponent component, String key) {}

    private static String shellControlOwner(JComponent c) {
        String role = property(c, ThemeControls.ID);
        if (role.startsWith("stage.") && c.getParent() instanceof StageSwitcher) return "stageSwitcher";
        if (role.startsWith("stage.") && c.getClass().getEnclosingClass() == GuideShell.class) return "guide";
        if (role.startsWith("quick.") && c.getParent() instanceof QuickPanel) return "quickPanel";
        if (role.startsWith("toolbar.") && SwingUtilities.getAncestorOfClass(DesksTopBar.class, c) != null) return "desks";
        return null;
    }

    private static Component[] nativeChildren(Container parent) {
        if (parent instanceof JScrollPane scroll) {
            return new Component[] {scroll.getViewport(), scroll.getRowHeader(), scroll.getColumnHeader()};
        }
        if (parent instanceof JViewport view) return new Component[] {view.getView()};
        if (parent instanceof JSplitPane split) return new Component[] {split.getLeftComponent(), split.getRightComponent()};
        if (parent instanceof JTabbedPane tabs) {
            Component[] pages = new Component[tabs.getTabCount()];
            for (int i = 0; i < pages.length; i++) pages[i] = tabs.getComponentAt(i);
            return pages;
        }
        if (parent instanceof AbstractButton || parent instanceof JLabel || parent instanceof JComboBox<?>
                || parent instanceof JSpinner || parent instanceof JTextComponent || parent instanceof JTable
                || parent instanceof JList<?> || parent instanceof JTree || parent instanceof JSlider
                || parent instanceof JProgressBar) return new Component[0];
        return parent.getComponents();
    }

    private static boolean excluded(JComponent c) {
        String pkg = c.getClass().getPackageName();
        return c instanceof UIResource || c instanceof JMenuBar || c instanceof JMenuItem || c instanceof JPopupMenu
                || c instanceof JScrollBar || c instanceof JTableHeader || c instanceof JSeparator
                || c instanceof Box.Filler || c instanceof JToolTip
                || pkg.startsWith("javax.swing.plaf.") || pkg.startsWith("com.formdev.flatlaf.ui")
                || Boolean.TRUE.equals(c.getClientProperty("ave.theme.overlay"))
                || Boolean.TRUE.equals(c.getClientProperty("ave.theme.placeholder"));
    }

    /** Length prefixes preserve punctuation and arbitrary model IDs without exposing them in the serialized theme. */
    private static String segment(Container parent, JComponent c) {
        return segment(c, slot(parent, c));
    }

    private static String segment(JComponent c, String slot) {
        String role = property(c, ROLE);
        if (role == null) role = property(c, ThemeControls.ID);
        String name = c.getName();
        String command = command(c);
        String code = role == null && command == null && (name == null || c instanceof AbstractButton) ? resource(c) : null;
        String group = null;
        if (role == null && name == null && code == null && slot == null && c instanceof JPanel) {
            // Common form rows use a translated label next to their editor. Keys survive RU/EN and reordering.
            for (Component child : c.getComponents()) {
                if (child instanceof JLabel l && UiText.codeOf(l.getText()) != null) {
                    group = UiText.codeOf(l.getText());
                    break;
                }
            }
        }
        String stage = c instanceof StagePanel p ? p.stageId() : null;
        String type = Boolean.TRUE.equals(c.getClientProperty(PLAIN_ROW)) ? JPanel.class.getName() : c.getClass().getName();
        StringBuilder key = new StringBuilder(type);
        for (String value : new String[] {stage, role, name, command, code, slot, group}) {
            String part = Objects.toString(value, "");
            key.append(':').append(part.length()).append(':').append(part);
        }
        return key.toString();
    }

    private static String slot(Container parent, JComponent c) {
        if (parent instanceof JTabbedPane tabs) return UiText.codeOf(tabs.getTitleAt(tabs.indexOfComponent(c)));
        if (parent instanceof JScrollPane scroll) {
            if (c == scroll.getRowHeader()) return "rowHeader";
            return c == scroll.getColumnHeader() ? "columnHeader" : "viewport";
        }
        if (parent instanceof JViewport) return "view";
        if (parent instanceof JSplitPane split) return c == split.getLeftComponent() ? "first" : "second";
        if (parent.getLayout() instanceof BorderLayout border) return (String) border.getConstraints(c);
        return null;
    }

    private static boolean selectable(JComponent c) {
        // For a data button the fallback Swing action command is just its displayed value. Without
        // an explicit role or resource, a different project object could inherit its override on refresh.
        if (c instanceof AbstractButton b) {
            return c.getName() != null || property(c, ROLE) != null || property(c, ThemeControls.ID) != null
                    || command(b) != null || resource(c) != null;
        }
        return true;
    }

    private static String property(JComponent c, String key) {
        return c.getClientProperty(key) instanceof String s && !s.isBlank() ? s : null;
    }

    private static String command(JComponent c) {
        return c instanceof AbstractButton b && !Boolean.TRUE.equals(b.getClientProperty("ave.theme.captionCommand"))
                ? b.getModel().getActionCommand() : null;
    }

    private static String title(Border b) {
        if (b instanceof TitledBorder titled) return titled.getTitle();
        if (b instanceof CompoundBorder compound) {
            String outer = title(compound.getOutsideBorder());
            return outer != null ? outer : title(compound.getInsideBorder());
        }
        return null;
    }

    private static String caption(JComponent c) {
        if (c instanceof AbstractButton b) return b.getText();
        if (c instanceof JLabel label) return label.getText();
        return title(c.getBorder());
    }

    private static String resource(JComponent c) {
        String original = property(c, "ave.theme.originalTextKey");
        if (c instanceof AbstractButton && original != null) return original;
        String code = UiText.codeOf(caption(c));
        return code != null ? code : UiText.codeOf(c.getToolTipText());
    }

    private static String label(JComponent c) {
        if (c instanceof StagePanel p) return StageSwitcher.displayName(p.stageId());
        String text = readable(caption(c));
        if (text != null) return text;
        if (c.getParent() instanceof JTabbedPane tabs) {
            text = readable(tabs.getTitleAt(tabs.indexOfComponent(c)));
            if (text != null) return text;
        }
        text = readable(c.getToolTipText());
        if (text != null) return text;
        String kind = UiText.get("themeElementCatalog", kind(c));
        for (Component sibling : c.getParent().getComponents()) {
            if (sibling instanceof JLabel l && l.getLabelFor() == c) {
                text = readable(l.getText());
                if (text != null) return kind + " · " + text;
            }
        }
        if (c instanceof JSplitPane split) {
            String first = heading(split.getLeftComponent(), 2);
            String second = heading(split.getRightComponent(), 2);
            if (first != null && second != null && !first.equals(second)) return kind + " · " + first + " / " + second;
        }
        text = heading(c, 2);
        return text == null ? kind : kind + " · " + text;
    }

    /** Display hints only. None of these captions or nearby controls participate in a persisted ID. */
    private static String heading(Component node, int levels) {
        if (!(node instanceof JComponent c) || !c.isVisible() || excluded(c)) return null;
        String text = readable(caption(c));
        if (text != null) return text;
        if (c instanceof JTabbedPane tabs) {
            return tabs.getSelectedIndex() < 0 ? null : readable(tabs.getTitleAt(tabs.getSelectedIndex()));
        }
        if (levels > 0) {
            for (Component child : nativeChildren(c)) {
                text = heading(child, levels - 1);
                if (text != null) return text;
            }
        }
        return null;
    }

    private static String readable(String value) {
        if (value == null || value.isBlank()) return null;
        String text = value.strip();
        if (text.regionMatches(true, 0, "<html", 0, 5)) {
            text = text.replaceAll("<[^>]*>", " ").replace("&nbsp;", " ").replaceAll("\\s+", " ").strip();
        }
        if (text.isEmpty()) return null;
        return text.length() <= 90 ? text : text.substring(0, 89) + "…";
    }

    private static String kind(JComponent c) {
        if (c instanceof JCheckBox) return "check";
        if (c instanceof AbstractButton) return "button";
        if (c instanceof JLabel) return "label";
        if (c instanceof JTextComponent) return "editor";
        if (c instanceof JComboBox<?>) return "combo";
        if (c instanceof JSpinner) return "spinner";
        if (c instanceof JSlider) return "slider";
        if (c instanceof JTable) return "table";
        if (c instanceof JTree) return "tree";
        if (c instanceof JList<?>) return "list";
        if (c instanceof JToolBar) return "toolbar";
        if (c instanceof JSplitPane) return "split";
        if (c instanceof JScrollPane) return "scroll";
        if (c instanceof JTabbedPane) return "tabs";
        if (c instanceof CanvasPanel || c instanceof SceneCanvasPanel || c instanceof CanvasEditorPanel
                || c instanceof SchemaCanvasPanel || c instanceof StageViz3DPanel) return "canvas";
        return "panel";
    }
}
