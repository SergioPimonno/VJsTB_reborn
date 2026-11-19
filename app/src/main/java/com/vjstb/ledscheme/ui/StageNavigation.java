package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.theme.VisualTheme.Navigation;
import java.awt.BorderLayout;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JPanel;

/** Converts theme IDs to the historic IDs used by stage panels and saved desks. */
final class StageNavigation {
    private static final Map<String, String> IDS = Map.of(
            "setup", StageSwitcher.SETUP, "power", StageSwitcher.POWER, "signal", StageSwitcher.SIGNAL,
            "masks", StageSwitcher.VISUALIZATION, "scene3d", StageSwitcher.SCENE_3D, "output", StageSwitcher.OUTPUT);
    final String edge;
    private final List<String> order;

    static StageNavigation atStartup() {
        var theme = StartupTheme.active();
        return new StageNavigation(theme == null ? null : theme.navigation());
    }

    StageNavigation(Navigation definition) {
        edge = definition == null ? null : switch (definition.position()) {
            case "top" -> BorderLayout.NORTH;
            case "bottom" -> BorderLayout.SOUTH;
            case "left" -> BorderLayout.WEST;
            case "right" -> BorderLayout.EAST;
            default -> throw new IllegalArgumentException(definition.position());
        };
        order = definition == null ? List.of() : definition.order().stream().map(IDS::get).toList();
    }

    static String nativeId(String key) { return IDS.get(key); }

    static String controlId(String stage) {
        return IDS.entrySet().stream().filter(e -> e.getValue().equals(stage))
                .map(e -> "stage." + e.getKey()).findFirst().orElse(null);
    }

    List<String> ordered(List<String> available) {
        var result = new LinkedHashSet<>(order);
        result.retainAll(available);
        result.addAll(available);
        return List.copyOf(result);
    }

    boolean vertical() {
        return BorderLayout.WEST.equals(edge) || BorderLayout.EAST.equals(edge);
    }

    JPanel around(JComponent content, StageSwitcher switcher) {
        JPanel root = new JPanel(new BorderLayout());
        JPanel strip = new JPanel(new BorderLayout());
        strip.add(switcher, vertical() ? BorderLayout.NORTH : BorderLayout.CENTER);
        root.add(strip, edge);
        root.add(content, BorderLayout.CENTER);
        return root;
    }
}
