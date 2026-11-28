package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.SceneStats;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;

/** Manager workflow around the existing stage editors. No duplicate screen model or calculator. */
final class ManagerShell implements UiShell {
    private static final String EQUIPMENT = "manager.equipment";
    private final Consumer<String> openInspector;
    private final CardLayout layout = new CardLayout();
    private final JPanel content = new JPanel(layout);
    private final JPanel navigation = new JPanel();
    private final Map<String, JToggleButton> sections = new LinkedHashMap<>();
    private final JLabel project = new JLabel();
    private final JLabel screens = new JLabel();
    private final JLabel cabinets = new JLabel();
    private final JLabel power = new JLabel();
    private final JLabel weight = new JLabel();
    private final DefaultTableModel types = new DefaultTableModel(new Object[]{
            text("cabinet.type"), text("quantity")}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
        @Override public Class<?> getColumnClass(int column) { return column == 1 ? Integer.class : String.class; }
    };
    private final ManagerSpecPanel equipment = new ManagerSpecPanel();
    private final Timer refreshTimer = new Timer(120, e -> refresh());
    private final AppModel.Listener listener = () -> {
        if (SwingUtilities.isEventDispatchThread()) refreshTimer.restart();
        else SwingUtilities.invokeLater(refreshTimer::restart);
    };
    private Context ctx;
    private String current = StageSwitcher.SETUP;
    private boolean listening;

    ManagerShell(Consumer<String> openInspector) {
        this.openInspector = openInspector;
        refreshTimer.setRepeats(false);
    }

    private static String text(String key) { return UiText.get("managerWorkplace", key); }

    @Override public void install(Context context) {
        ctx = context;
        JPanel root = new JPanel(new BorderLayout(18, 12)) {
            @Override public void addNotify() {
                super.addNotify();
                if (!listening) { ctx.model().addListener(listener); listening = true; }
                refresh();
            }
            @Override public void removeNotify() {
                if (listening) { ctx.model().removeListener(listener); listening = false; }
                refreshTimer.stop();
                equipment.cancel();
                super.removeNotify();
            }
        };
        root.setName("managerWorkplace");
        root.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));
        JPanel rail = new JPanel(new BorderLayout(0, 20));
        navigation.setLayout(new BoxLayout(navigation, BoxLayout.Y_AXIS));
        JPanel railTools = new JPanel(new BorderLayout(0, 12));
        railTools.add(navigation, BorderLayout.NORTH);
        JPanel calculators = new JPanel(new GridLayout(0, 1, 0, 6));
        calculators.setBorder(BorderFactory.createTitledBorder(text("calculators")));
        for (String mode : new String[]{"structure", "floor", "rigging"}) {
            JButton button = new JButton(text(mode));
            button.setHorizontalAlignment(SwingConstants.LEFT);
            button.setName("managerCalculator." + mode);
            button.addActionListener(e -> { showStage(StageSwitcher.SETUP); openInspector.accept(mode); });
            calculators.add(button);
        }
        JButton transport = command(text("transport"), "vehicle");
        transport.setHorizontalAlignment(SwingConstants.LEFT);
        calculators.add(transport);
        railTools.add(calculators, BorderLayout.CENTER);
        rail.add(railTools, BorderLayout.NORTH);
        JTable cabinetTable = new JTable(types);
        cabinetTable.setName("managerCabinetTypes");
        cabinetTable.setAutoCreateRowSorter(true);
        cabinetTable.setRowHeight(Math.max(28, cabinetTable.getRowHeight()));
        cabinetTable.getColumnModel().getColumn(1).setPreferredWidth(55);
        cabinetTable.getColumnModel().getColumn(1).setMaxWidth(80);
        JPanel cabinetPanel = new JPanel(new BorderLayout(0, 8));
        cabinetPanel.add(new JLabel(text("cabinet.allTypes")), BorderLayout.NORTH);
        JScrollPane cabinetScroll = new JScrollPane(cabinetTable);
        cabinetScroll.setPreferredSize(new Dimension(210, 200));
        cabinetPanel.add(cabinetScroll, BorderLayout.CENTER);
        rail.add(cabinetPanel, BorderLayout.CENTER);
        JScrollPane railScroll = new JScrollPane(rail);
        railScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        railScroll.setBorder(BorderFactory.createEmptyBorder());
        railScroll.setPreferredSize(new Dimension(240, 100));
        root.add(railScroll, BorderLayout.WEST);

        JPanel center = new JPanel(new BorderLayout(0, 12));
        JPanel heading = new JPanel(new BorderLayout(12, 8));
        JPanel titles = new JPanel(new GridLayout(0, 1, 0, 4));
        JLabel brand = new JLabel("AVM_Toolbox · " + text("workplace"));
        brand.setFont(brand.getFont().deriveFont(Font.BOLD, brand.getFont().getSize2D() + 3));
        titles.add(brand);
        titles.add(project);
        heading.add(titles, BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actions.add(command(text("undo"), "undo"));
        JButton commands = new JButton(text("commands"));
        commands.addActionListener(e -> ctx.openPalette());
        actions.add(commands);
        heading.add(actions, BorderLayout.EAST);
        JPanel header = new JPanel(new BorderLayout(0, 12));
        header.add(heading, BorderLayout.NORTH);
        JPanel metrics = new JPanel(new GridLayout(1, 4, 12, 0));
        metrics.add(metric("screens", screens));
        metrics.add(metric("cabinets", cabinets));
        metrics.add(metric("power", power));
        metrics.add(metric("weight", weight));
        header.add(metrics, BorderLayout.SOUTH);
        center.add(header, BorderLayout.NORTH);
        center.add(content, BorderLayout.CENTER);

        root.add(center, BorderLayout.CENTER);
        ctx.hideTopBar();
        ctx.frame().add(root, BorderLayout.CENTER);
        syncPanels();
        refresh();
        showStage(StageSwitcher.SETUP);
    }

    private JPanel metric(String key, JLabel value) {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setBackground(Palette.PANEL);
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Palette.BORDER), BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        JLabel label = new JLabel(text(key));
        label.setForeground(Palette.MUTED);
        value.setFont(value.getFont().deriveFont(Font.BOLD, value.getFont().getSize2D() + 3));
        panel.add(label, BorderLayout.NORTH);
        panel.add(value, BorderLayout.CENTER);
        return panel;
    }

    private JButton command(String title, String id) {
        JButton button = new JButton(title);
        button.setName("managerCommand." + id);
        button.addActionListener(e -> ctx.commands().stream().filter(c -> c.id().equals(id)).findFirst()
                .ifPresent(c -> c.run().run()));
        return button;
    }

    private void syncPanels() {
        content.removeAll();
        navigation.removeAll();
        sections.clear();
        ButtonGroup group = new ButtonGroup();
        addSection(StageSwitcher.SETUP, text("nav.screens"), group);
        addSection(EQUIPMENT, text("nav.equipment"), group);
        addSection(StageSwitcher.OUTPUT, text("nav.documents"), group);
        addSection(StageSwitcher.LIBRARIES, text("nav.libraries"), group);
        for (StagePanel panel : ctx.panels()) {
            if (StageSwitcher.SETUP.equals(panel.stageId())) panel.adaptForShell(UiShellKind.GUIDE);
            content.add(panel.component(), panel.stageId());
            if (!sections.containsKey(panel.stageId()))
                addSection(panel.stageId(), StageSwitcher.displayName(panel.stageId()), group);
        }
        content.add(equipment, EQUIPMENT);
        navigation.add(Box.createVerticalStrut(16));
        navigation.add(command(text("cloud"), "cloud"));
        navigation.add(Box.createVerticalStrut(6));
        navigation.add(command(text("archive"), "archive"));
        navigation.revalidate();
        content.revalidate();
    }

    private void addSection(String id, String title, ButtonGroup group) {
        JToggleButton button = new JToggleButton(title);
        button.setName("managerSection." + id);
        button.setHorizontalAlignment(SwingConstants.LEFT);
        button.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        button.setAlignmentX(Component.LEFT_ALIGNMENT);
        button.addActionListener(e -> showStage(id));
        group.add(button);
        sections.put(id, button);
        navigation.add(button);
        navigation.add(Box.createVerticalStrut(6));
    }

    @Override public void showStage(String stage) {
        if (!sections.containsKey(stage)) return;
        current = stage;
        ctx.activate(EQUIPMENT.equals(stage) ? StageSwitcher.OUTPUT : stage);
        layout.show(content, stage);
        sections.get(stage).setSelected(true);
        if (EQUIPMENT.equals(stage)) equipment.refresh(ctx.model(), ctx.settings());
        else equipment.cancel();
    }

    private void refresh() {
        if (ctx == null) return;
        var model = ctx.model();
        var scene = model.getCurrentScene();
        var currentProject = model.getCurrentProject();
        project.setText((currentProject == null ? text("project.empty") : currentProject.getName()) + " / "
                + (scene == null ? text("scene.empty") : scene.getName()));
        SceneStats stats = model.currentSceneStats();
        screens.setText(stats == null ? "0" : Integer.toString(stats.screenCount()));
        cabinets.setText(stats == null ? "0" : Integer.toString(stats.totalCabinetCount()));
        power.setText(UiKit.fmtPower(stats == null ? 0 : stats.totalPowerW(), ctx.settings().activeProfile().isPowerUnitKw()));
        weight.setText(String.format(UiText.locale(), "%.1f %s", stats == null ? 0 : stats.totalWeightKg(), text("kg")));
        types.setRowCount(0);
        if (stats != null) stats.cabinetCountByType().forEach((type, count) -> types.addRow(new Object[]{type.getName(), count}));
        if (EQUIPMENT.equals(current)) equipment.refresh(model, ctx.settings());
    }

    @Override public void modulesChanged() {
        syncPanels();
        showStage(sections.containsKey(current) ? current : StageSwitcher.SETUP);
    }
}
