package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import java.awt.Component;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.swing.*;

/** Resolve sectors against this window each time it opens. The theme only stores IDs. */
final class ThemeRadialCommands {
    record Entry(String group, String label, BooleanSupplier enabled, Runnable run) {}
    private ThemeRadialCommands() {}

    static Map<String, Entry> catalog(MainFrame frame) {
        return catalog(frame, false);
    }

    static Map<String, Entry> catalog(MainFrame frame, boolean allStages) {
        Map<String, Entry> result = new LinkedHashMap<>();
        var stages = allStages ? frame.studioPanels().stream().map(StagePanel::stageId).distinct().toList() : frame.designerStages();
        for (String stage : stages) {
            String key = StageNavigation.controlId(stage);
            if (key == null && !StageSwitcher.LIBRARIES.equals(stage)) continue;
            String id = key == null ? "libraries" : key.substring("stage.".length());
            result.put("stage:" + id, new Entry(ThemeStudioTools.t("stageGroup"),
                    StageSwitcher.displayName(stage), () -> frame.designerStages().contains(stage), () -> frame.gotoStage(stage)));
        }
        JMenuBar menuBar = frame.getJMenuBar();
        if (menuBar != null) for (Component child : menuBar.getComponents()) {
            if (child instanceof JMenu menu && menu.isVisible()) collect(menu, menu.getText(), result);
        }
        for (var app : frame.themeCommands()) {
            if (app.id().startsWith("stage:")) continue;
            result.put("app:" + app.id(), new Entry(app.group(), app.title(), app::available, app.run()));
        }
        var items = ThemeElementCatalog.commandComponents(frame,allStages);
        for (var item : items) {
            JComponent component = item.component();
            String group = ThemeStudioTools.t("screenButtons");
            for (Component parent = component; parent != null; parent = parent.getParent()) {
                if (parent instanceof StagePanel stage) {
                    group = StageSwitcher.displayName(stage.stageId());
                    break;
                }
            }
            if (component instanceof AbstractButton button && (button.getActionListeners().length > 0 || button.getItemListeners().length > 0)) {
                String label = button.getText();
                if (label == null || label.isBlank()) label = button.getToolTipText();
                if (label == null || label.isBlank()) continue;
                result.put("element:" + item.id(), new Entry(group, label,
                        () -> button.isShowing() && button.isEnabled(), () -> button.doClick(0)));
            } else if (component.getClass().getName().startsWith("com.vjstb.")) {
                addOperations(item, group, result);
            }
            var popup = component.getComponentPopupMenu();
            if (popup != null && !component.getInheritsPopupMenu()) {
                for (var child : popup.getComponents()) {
                    if (child instanceof JMenuItem menuItem && menuItem.isVisible())
                        popupCommand(item.id(),component,menuItem,group,result);
                }
            }
        }
        return result;
    }

    private static void addOperations(ThemeElementCatalog.Item item, String group, Map<String,Entry> result) {
        var c = item.component();
        Object[] local = c.getActionMap().keys();
        if (local == null) return;
        for (Object key : local) {
            if (!(key instanceof String id) || !id.matches("[a-zA-Z0-9_.-]{1,80}")) continue;
            Action action = c.getActionMap().get(id);
            if (action == null || !action.getClass().getName().startsWith("com.vjstb.")) continue;
            String caption = (String)action.getValue(Action.NAME);
            if (caption == null || caption.isBlank()) {
                try { caption = ThemeStudioTools.t("op." + id); }
                catch (java.util.MissingResourceException missing) {
                    var bindings = c.getInputMap().keys();
                    if (bindings == null) continue;
                    var shortcut = java.util.Arrays.stream(bindings).filter(k -> id.equals(c.getInputMap().get(k))).findFirst();
                    if (shortcut.isEmpty()) continue;
                    caption = item.label() + " · " + shortcut.get().toString().replace("pressed ", "");
                }
            }
            result.put("key:" + item.id() + "/" + id, new Entry(group, caption,
                    () -> c.isShowing() && c.isEnabled() && action.isEnabled(),
                    () -> action.actionPerformed(new ActionEvent(c, ActionEvent.ACTION_PERFORMED, id))));
        }
    }

    private static void popupCommand(String ownerId, JComponent owner, JMenuItem item, String group, Map<String,Entry> result) {
        if (item instanceof JMenu submenu) {
            for (var child : submenu.getMenuComponents())
                if (child instanceof JMenuItem nested && nested.isVisible())
                    popupCommand(ownerId,owner,nested,group+" › "+item.getText(),result);
            return;
        }
        // Dynamic menus prepared for a particular pointer location need their original invocation.
        for (var p = item.getParent(); p instanceof JPopupMenu popup; p = popup.getInvoker() instanceof JMenu m ? m.getParent() : null)
            if (popup.getPopupMenuListeners().length > 0 && java.util.Arrays.stream(popup.getPopupMenuListeners())
                    .anyMatch(l -> l.getClass().getName().startsWith("com.vjstb."))) return;
        String key = item.getClientProperty("ave.theme.originalTextKey") instanceof String text ? text : UiText.codeOf(item.getText());
        if (key == null || item.getActionListeners().length == 0) return;
        result.putIfAbsent("popup:"+ownerId+"/"+key,new Entry(group,item.getText(),
                () -> owner.isShowing() && owner.isEnabled() && menuEnabled(item), () -> item.doClick(0)));
    }

    private static void collect(JMenu menu, String group, Map<String, Entry> result) {
        for (Component child : menu.getMenuComponents()) {
            if (!child.isVisible()) continue;
            if (child instanceof JMenu sub) collect(sub, group + " › " + sub.getText(), result);
            else if (child instanceof JMenuItem item) {
                Object original = item.getClientProperty("ave.theme.originalTextKey");
                String key = original instanceof String code ? code : UiText.codeOf(item.getText());
                if (key == null && item.getClientProperty(ThemeControls.ID) instanceof String explicit) key = explicit;
                if (key == null) key = ThemeControls.keyOf(item);
                if (key != null) result.putIfAbsent("menu:" + key, new Entry(group, item.getText(),
                        () -> menuEnabled(item), () -> item.doClick(0)));
            }
        }
    }

    private static boolean menuEnabled(JMenuItem item) {
        for (Component c = item; c != null; c = c instanceof JPopupMenu p ? p.getInvoker() : c.getParent()) {
            if (c instanceof JPopupMenu) continue;
            if (!c.isEnabled() || !c.isVisible()) return false;
        }
        return true;
    }

    static void addConfigured(MainFrame frame, Map<String, RadialMenu.Item> sectors) {
        var theme = StartupTheme.active();
        if (theme == null || theme.cabinetMenu() == null) return;
        if (theme.cabinetMenu().stream().noneMatch(id -> id.contains(":"))) return;
        var catalog = catalog(frame);
        for (String id : theme.cabinetMenu()) {
            Entry entry = catalog.get(id);
            if (entry != null && entry.enabled().getAsBoolean())
                sectors.put(id, RadialMenu.Item.leaf(entry.label(), Palette.ACCENT, () -> {
                    if (entry.enabled().getAsBoolean()) entry.run().run();
                }));
        }
    }

    static void installShortcut(MainFrame frame) {
        var root = frame.getRootPane();
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ctrl alt SPACE"), "theme.radial");
        root.getActionMap().put("theme.radial", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                var sectors = new LinkedHashMap<String, RadialMenu.Item>();
                addConfigured(frame, sectors);
                if (sectors.isEmpty()) return;
                Point p = root.getMousePosition();
                if (p == null) p = new Point(root.getWidth()/2, root.getHeight()/2);
                SwingUtilities.convertPointToScreen(p, root);
                RadialMenu.show(root, p.x, p.y, ThemeStudioTools.ring(java.util.List.copyOf(sectors.values())));
            }
        });
    }
}
