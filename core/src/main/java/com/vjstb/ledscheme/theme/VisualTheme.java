package com.vjstb.ledscheme.theme;

import java.util.List;
import java.util.Map;

/** Presentation data only. Actions are resolved by the host after validation. */
public record VisualTheme(int version, String name, Map<String,String> colors, List<ThemeWindow> windows,
                          Navigation navigation, Map<String,Control> controls, String shell,
                          Map<String,PanelOption> panelOptions, Workspace workspace, String corners,
                          Map<String,ElementPlacement> elements, String backdrop, List<String> cabinetMenu, List<String> stages, String workflow,
                          List<InspectorLayer> inspectors, String density, List<Instrument> instruments,
                          com.vjstb.ledscheme.net.NetNode net) {
    public VisualTheme(int version, String name, Map<String,String> colors, List<ThemeWindow> windows,
                       Navigation navigation, Map<String,Control> controls, String shell, Map<String,PanelOption> panelOptions,
                       Workspace workspace, String corners, Map<String,ElementPlacement> elements,
                       String backdrop, List<String> cabinetMenu, List<String> stages, String workflow,
                       List<InspectorLayer> inspectors, String density, List<Instrument> instruments) {
        this(version,name,colors,windows,navigation,controls,shell,panelOptions,workspace,corners,elements,backdrop,cabinetMenu,stages,workflow,inspectors,density,instruments,null);
    }
    public VisualTheme(int version, String name, Map<String,String> colors, List<ThemeWindow> windows,
                       Navigation navigation, Map<String,Control> controls, String shell, Map<String,PanelOption> panelOptions,
                       Workspace workspace, String corners, Map<String,ElementPlacement> elements) {
        this(version,name,colors,windows,navigation,controls,shell,panelOptions,workspace,corners,elements,null,null,null,null,null,null,null,null);
    }
    public VisualTheme(int version, String name, Map<String,String> colors, List<ThemeWindow> windows,
                       Navigation navigation, Map<String,Control> controls, String shell,
                       Map<String,PanelOption> panelOptions, Workspace workspace, String corners) {
        this(version, name, colors, windows, navigation, controls, shell, panelOptions, workspace, corners, Map.of());
    }
    public VisualTheme(int version, String name, Map<String,String> colors, List<ThemeWindow> windows,
                       Navigation navigation, Map<String,Control> controls, String shell, Map<String,PanelOption> panelOptions) {
        this(version, name, colors, windows, navigation, controls, shell, panelOptions, null, null);
    }
    public VisualTheme(int version, String name, Map<String,String> colors, List<ThemeWindow> windows) {
        this(version, name, colors, windows, null, Map.of(), null, Map.of());
    }

    public VisualTheme(int version, String name, Map<String,String> colors, List<ThemeWindow> windows,
                       Navigation navigation, Map<String,Control> controls) {
        this(version, name, colors, windows, navigation, controls, null, Map.of());
    }

    public VisualTheme {
        // Old themes could omit Setup even though projects and scenes are created there.
        // An absent list retains the legacy meaning of all available stages.
        if (stages != null) {
            var active = new java.util.ArrayList<>(stages);
            if (!active.contains(BuiltInThemes.SETUP)) active.addFirst(BuiltInThemes.SETUP);
            stages = List.copyOf(active);
        }
        instruments = instruments == null ? List.of() : List.copyOf(instruments);
        inspectors = inspectors == null ? List.of() : List.copyOf(inspectors);
        cabinetMenu = cabinetMenu == null ? null : List.copyOf(cabinetMenu);
        colors = Map.copyOf(colors);
        windows = List.copyOf(windows);
        controls = controls == null ? Map.of() : Map.copyOf(controls);
        panelOptions = panelOptions == null ? Map.of() : Map.copyOf(panelOptions);
        elements = elements == null ? Map.of() : Map.copyOf(elements);
    }

    /** Allowed runtime actions and initial state; session actions do not edit the theme. */
    public record PanelOption(boolean fold, boolean hide, boolean slide, String start) {}

    /** Bounds relative to the main window's content. Missing entries follow the shell layout. */
    public record ElementPlacement(int x, int y, int w, int h, boolean hidden, Anchor anchor) {
        public ElementPlacement(int x, int y, int w, int h, boolean hidden) { this(x,y,w,h,hidden,null); }
        public static final int SCALE = 10_000;
    }

    public record Anchor(String panel, int x, int y, int w, int h) {}
    public record InspectorLayer(String id, String mode) {
        public static final List<String> MODES = List.of("screen", "rigging", "structure", "floor", "surface", "defaults");
        public static boolean needsStructure(String mode) { return mode.equals("structure") || mode.equals("floor"); }
    }

    /**
     * A bound value on a stage. {@code binding} is the pre-catalog identifier of the 15 built-in values and stays
     * readable forever; {@code param} is a stable {@link ThemeParameter} id and wins when both are present.
     * {@code context} says which object the value follows: absent or {@code selection} - the shared current
     * scene/screen, {@code screen:<id>} / {@code scene:<id>} - an object pinned by the author.
     */
    public record Instrument(String id, String stage, String kind, String binding, String param, String context) {
        public static final List<String> EDITABLE = List.of("screenX","screenY","snapStrength","snapDistance");
        public static final List<String> READABLE = List.of("patched","sceneScreens","sceneCabinets","scenePower","sceneWeight",
                "screenCabinets","screenPower","screenWeight","phase1","phase2","phase3","screenX","screenY","snapStrength","snapDistance");
        public static final List<String> KINDS = List.of("indicator","slider","number","toggle","list");
        public static final String SELECTION = "selection";
        public static final Map<String,String> LEGACY = Map.ofEntries(
                Map.entry("patched","screen.patched"), Map.entry("sceneScreens","scene.screens"),
                Map.entry("sceneCabinets","scene.cabinets"), Map.entry("scenePower","scene.power"),
                Map.entry("sceneWeight","scene.weight"), Map.entry("screenCabinets","screen.cabinets"),
                Map.entry("screenPower","screen.power"), Map.entry("screenWeight","screen.weight"),
                Map.entry("phase1","screen.phase1"), Map.entry("phase2","screen.phase2"), Map.entry("phase3","screen.phase3"),
                Map.entry("screenX","screen.x"), Map.entry("screenY","screen.y"),
                Map.entry("snapStrength","profile.snap.strength"), Map.entry("snapDistance","profile.snap.distance"));
        public Instrument(String id, String stage, String kind, String binding) { this(id,stage,kind,binding,null,null); }
        public static List<String> choices(String kind) { return "indicator".equals(kind) ? READABLE : EDITABLE; }
        /** Catalog id of the shown value, whether the theme stores a parameter or an old binding. */
        public String parameter() { return param != null ? param : LEGACY.get(binding); }
        public String objectContext() { return context == null ? SELECTION : context; }
    }

    public record FloatPosition(int x, int y) {}

    public record Workspace(Regions regions, List<String> actions) {
        public static final int GRID_SIZE = 12;
        public Workspace { actions = List.copyOf(actions); }
    }
    public record Regions(Region stages, Region workspace, Region tools) {}
    public record Region(int x, int y, int w, int h) {
        boolean overlaps(Region other) {
            return x < other.x + other.w && other.x < x + w && y < other.y + other.h && other.y < y + h;
        }
    }

    public record Navigation(String position, List<String> order) {
        public Navigation { order = List.copyOf(order); }
    }
    public record Control(Label label, Label description, String style, Integer order) {
        public Control(Label label, Label description, String style) { this(label, description, style, null); }
    }

    public record Label(String ru, String en) {}
    public static final List<String> BUTTON_STYLES = List.of("standard","accent","quiet","filled","outline","pill");
    public record ThemeButton(String action, Label label, String style) {
        public ThemeButton(String action, Label label) { this(action,label,null); }
    }
    public record ThemeWindow(String id, Label title, List<ThemeButton> buttons, int columns, FloatPosition floating) {
        public ThemeWindow(String id, Label title, List<ThemeButton> buttons, int columns) { this(id,title,buttons,columns,null); }
        public ThemeWindow(String id, Label title, List<ThemeButton> buttons) { this(id, title, buttons, 1); }
        public ThemeWindow {
            buttons = List.copyOf(buttons);
            if (columns == 0) columns = 1;
        }
    }
}
