package com.vjstb.ledscheme.theme.schema;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The vocabulary of saved interface documents, independent of built-in palettes, JSON parsing and disk storage.
 * Both a full theme and its embedded node graph use these rules; neither parser may depend on the other for
 * command validation. Runtime availability/permissions remain the host's responsibility.
 */
public final class ThemeContract {
    public static final String SETUP = "setup";
    private static final List<String> STAGES = List.of(SETUP, "power", "signal", "masks", "scene3d", "output");
    private static final Set<String> ACTIONS = Set.of("settings", "guide", "about", "hotkeys", "vtiming", "planner");

    private ThemeContract() {}

    /** Stable document order, not the set of currently enabled modules. */
    public static List<String> stages() { return STAGES; }

    /** Libraries is an auxiliary workspace and can be addressed without becoming a workflow stage. */
    public static boolean supportsStage(String stage) {
        return stage != null && (STAGES.contains(stage) || "libraries".equals(stage));
    }

    public static Set<String> standardActions() { return ACTIONS; }

    public static boolean validCommand(String id) {
        return id != null && (ACTIONS.contains(id) || isCommandReference(id));
    }

    /** Namespaced references are also permitted in cabinet menus, where palette actions are not. */
    public static boolean isCommandReference(String id) {
        if (id == null) return false;
        return id.startsWith("stage:") && supportsStage(id.substring(6))
                || id.matches("menu:[A-Za-z0-9][A-Za-z0-9_.:/-]{0,199}")
                || id.matches("element:live/[A-Za-z0-9_-]{1,40}/[0-9a-f]{32}")
                || id.matches("app:[A-Za-z0-9_.-]{1,64}")
                || id.matches("popup:live/[A-Za-z0-9_-]{1,40}/[0-9a-f]{32}/[A-Za-z0-9_.-]{1,200}")
                || id.matches("key:live/[A-Za-z0-9_-]{1,40}/[0-9a-f]{32}/[a-zA-Z0-9_.-]{1,80}");
    }

    /** An absent list keeps the legacy meaning of all stages; an explicit list must retain project creation. */
    public static List<String> withRequiredStage(List<String> stages) {
        if (stages == null) return null;
        var result = new ArrayList<>(stages);
        if (!result.contains(SETUP)) result.addFirst(SETUP);
        return List.copyOf(result);
    }
}
