package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

import com.vjstb.ledscheme.service.AppModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;

/**
 * Облик «Маршрут» (ветка {@code avetb_visuals}, эскиз {@code docs/avetb-visuals}): спокойный тональный вид без рамок.
 * Сверху шапка с названием проекта, переключателем «Простой / Эксперт», поиском команд и быстрыми действиями; слева рейка
 * шагов с кольцом прогресса; справа карточка текущего этапа с заголовком, подсказкой и главной кнопкой «Далее».
 *
 * <p>Отметка «пройден» берётся из готовности по проекту ({@link #setCompletion}), а где проверить нечем — по факту
 * посещения. Сами панели этапов не меняются: оболочка только вызывает {@code onSelect}. Расчёты и модель не затронуты.</p>
 */
final class GuideShell {

    private static final Map<String, String> HINTS = new LinkedHashMap<>();
    private static final Map<String, String> DESCRIPTIONS = new LinkedHashMap<>();

    static {
        HINTS.put(StageSwitcher.SETUP, UiText.get("stageNavigation", "hint.setup"));
        HINTS.put(StageSwitcher.POWER, UiText.get("stageNavigation", "hint.power"));
        HINTS.put(StageSwitcher.SIGNAL, UiText.get("stageNavigation", "hint.signal"));
        HINTS.put(StageSwitcher.VISUALIZATION, UiText.get("stageNavigation", "hint.masks"));
        HINTS.put(StageSwitcher.SCENE_3D, UiText.get("stageNavigation", "hint.scene3d"));
        HINTS.put(StageSwitcher.OUTPUT, UiText.get("stageNavigation", "hint.output"));
        HINTS.put(StageSwitcher.LIBRARIES, UiText.get("stageNavigation", "hint.libraries"));
        DESCRIPTIONS.put(StageSwitcher.SETUP, UiText.get("stageNavigation", "help.setup"));
        DESCRIPTIONS.put(StageSwitcher.POWER, UiText.get("stageNavigation", "help.power"));
        DESCRIPTIONS.put(StageSwitcher.SIGNAL, UiText.get("stageNavigation", "help.signal"));
    }

    /** Быстрые действия шапки: id команды, подпись, значок. Показываются те, что есть в реестре команд. */
    private static final String[][] QUICK = {
        {"undo", UiText.get("stageNavigation", "action.undo"), "undo"}, {"vtiming", UiText.get("stageNavigation", "action.timing"), "clock"}, {"planner", UiText.get("stageNavigation", "action.planner"), "layout"},
        {"vehicle", UiText.get("stageNavigation", "action.transport"), "truck"}, {"sync", UiText.get("stageNavigation", "action.sync"), "network"}};

    /** В простом режиме шаг «Библиотеки» не показывается: до него добираются из меню и палитры Ctrl+K. */
    private static final Set<String> SIMPLE_HIDDEN = Set.of(StageSwitcher.LIBRARIES);

    private List<String> stages;
    private final String edge;
    private final boolean horizontal;
    private final Consumer<String> onSelect;
    private final Set<String> visited = new HashSet<>();
    private final Map<String, StepRow> rows = new LinkedHashMap<>();
    private final JPanel rail = new RoundedPanel(new BorderLayout(), 18, () -> Palette.PANEL);
    private final JPanel stepsBox = new JPanel();
    private final ProgressRing ring = new ProgressRing();
    private final JLabel ringText = new JLabel("", JLabel.CENTER);
    private final JLabel projectName = new JLabel();
    private final JLabel sceneName = new JLabel();
    private final JLabel title = new JLabel();
    private final JLabel description = new JLabel();
    private final JLabel footerStatus = new JLabel();
    private final JButton back = new JButton(UiText.get("stageNavigation", "back"));
    private final JButton next = new JButton(UiText.get("stageNavigation", "next"));
    private final Consumer<Boolean> onMode;
    private boolean simple;
    private String current;
    private AppModel model;
    /** Готовность этапа по содержимому проекта: {@code true}/{@code false}, {@code null} — проверить нечем (тогда «пройден» = открывали). */
    private java.util.function.Function<String, Boolean> completion = st -> null;

    GuideShell(List<String> stages, Consumer<String> onSelect, boolean simple, Consumer<Boolean> onMode, String edge) {
        this.edge = edge == null ? BorderLayout.WEST : edge;
        horizontal = BorderLayout.NORTH.equals(edge) || BorderLayout.SOUTH.equals(edge);
        this.stages = stages;
        this.onSelect = onSelect;
        this.simple = simple;
        this.onMode = onMode;
    }

    /** Собирает всю раму облика вокруг {@code stageContent} (карточки панелей этапов). */
    JComponent build(JComponent stageContent, UiShell.Context ctx) {
        this.model = ctx.model();
        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBorder(BorderFactory.createEmptyBorder(14, 16, 10, 16));
        root.add(header(ctx, false), BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(16, 0));
        body.setOpaque(false);
        body.add(buildRail(), edge);
        body.add(buildCard(stageContent), BorderLayout.CENTER);
        root.add(body, BorderLayout.CENTER);
        applyMode();
        return root;
    }

    ThemeWorkspaceGrid buildGrid(JComponent stageContent, UiShell.Context ctx, com.vjstb.ledscheme.theme.VisualTheme.Workspace workspace) {
        model = ctx.model();
        JComponent steps = buildRail();
        // Let the grid scroll a long rail, including all rows when placed on a vertical edge.
        steps.setPreferredSize(null);
        var tools = workspace.regions().tools();
        ThemeWorkspaceGrid grid = new ThemeWorkspaceGrid(workspace, steps, buildCard(stageContent),
                header(ctx, tools.h() > tools.w()), ctx::availableThemeAction);
        applyMode();
        return grid;
    }

    private JComponent header(UiShell.Context ctx, boolean vertical) {
        projectName.setFont(projectName.getFont().deriveFont(Font.BOLD, projectName.getFont().getSize2D() + 3f));
        sceneName.setForeground(Palette.MUTED);
        JPanel names = new JPanel();
        names.setLayout(new BoxLayout(names, BoxLayout.Y_AXIS));
        names.setOpaque(false);
        names.add(projectName);
        names.add(sceneName);

        SegmentedControl mode = new SegmentedControl(List.of(UiText.get("stageNavigation", "simple"), UiText.get("stageNavigation", "expert")), simple ? 0 : 1, true)
                .onChange(i -> setSimple(i == 0));
        JButton search = iconButton("search", UiText.get("stageNavigation", "search"));
        search.addActionListener(e -> ctx.openPalette());

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        right.setOpaque(false);
        right.add(mode);
        right.add(search);

        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(names, vertical ? BorderLayout.NORTH : BorderLayout.WEST);
        top.add(right, vertical ? BorderLayout.CENTER : BorderLayout.EAST);
        refreshNames();

        JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        if (vertical) chips.setLayout(new BoxLayout(chips, BoxLayout.Y_AXIS));
        chips.setOpaque(false);
        JLabel quick = new JLabel(UiText.get("stageNavigation", "quick"));
        quick.setForeground(Palette.MUTED);
        quick.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 6));
        chips.add(quick);
        List<AppCommands.Command> all = ctx.commands();
        for (String[] q : QUICK) {
            AppCommands.Command c = all.stream().filter(x -> x.id().equals(q[0])).findFirst().orElse(null);
            if (c == null) {
                continue;
            }
            JButton b = new JButton(q[1], ShellIcons.of(q[2], 16));
            b.setToolTipText(c.title());
            b.setFocusable(false);
            b.setIconTextGap(8);
            b.addActionListener(e -> c.run().run());
            chips.add(b);
        }
        JPanel col = new JPanel();
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setOpaque(false);
        col.add(top);
        col.add(Box.createVerticalStrut(10));
        col.add(chips);
        return col;
    }

    private static JButton iconButton(String icon, String tip) {
        JButton b = new JButton(ShellIcons.of(icon, 18));
        b.setToolTipText(tip);
        b.setFocusable(false);
        b.putClientProperty("JButton.buttonType", "roundRect");
        b.setPreferredSize(new Dimension(38, 38));
        return b;
    }

    private JComponent buildRail() {
        rail.setBorder(BorderFactory.createEmptyBorder(horizontal ? 4 : 22, 12, horizontal ? 4 : 14, 12));
        if (!horizontal) rail.setPreferredSize(new Dimension(250, 100));
        JPanel head = new JPanel();
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        head.setOpaque(false);
        ring.setAlignmentX(0.5f);
        ringText.setAlignmentX(0.5f);
        ringText.setForeground(Palette.MUTED);
        if (horizontal) ring.setPreferredSize(new Dimension(30, 30));
        head.add(ring);
        head.add(Box.createVerticalStrut(6));
        head.add(ringText);
        if (!horizontal) head.add(Box.createVerticalStrut(14));
        rail.add(head, horizontal ? BorderLayout.WEST : BorderLayout.NORTH);

        stepsBox.setLayout(new BoxLayout(stepsBox, horizontal ? BoxLayout.X_AXIS : BoxLayout.Y_AXIS));
        stepsBox.setOpaque(false);
        setSteps(stages);
        if (horizontal) {
            JScrollPane scroll = new JScrollPane(stepsBox, JScrollPane.VERTICAL_SCROLLBAR_NEVER,
                    JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
            scroll.setBorder(null);
            scroll.getViewport().setOpaque(false);
            scroll.setOpaque(false);
            // Reserve scrollbar height even when a narrow window needs to scroll after pack().
            scroll.setPreferredSize(new Dimension(0, 52 + scroll.getHorizontalScrollBar().getPreferredSize().height));
            rail.add(scroll, BorderLayout.CENTER);
        } else {
            rail.add(stepsBox, BorderLayout.CENTER);
        }
        return rail;
    }

    void setSteps(List<String> steps) {
        stages = steps;
        rows.clear();
        stepsBox.removeAll();
        int n = 1;
        for (String s : stages) {
            StepRow r = new StepRow(n++, s);
            r.setAlignmentX(0f);
            rows.put(s, r);
            stepsBox.add(r);
            stepsBox.add(horizontal ? Box.createHorizontalStrut(2) : Box.createVerticalStrut(2));
        }
        applyMode();
    }

    private JComponent buildCard(JComponent stageContent) {
        RoundedPanel card = new RoundedPanel(new BorderLayout(0, 14), 18, () -> Palette.PANEL);
        card.setBorder(BorderFactory.createEmptyBorder(20, 22, 16, 22));

        title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 9f));
        description.setForeground(Palette.MUTED);
        JPanel head = new JPanel();
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        head.setOpaque(false);
        head.add(title);
        head.add(Box.createVerticalStrut(4));
        head.add(description);
        card.add(head, BorderLayout.NORTH);

        stageContent.setOpaque(false);
        card.add(stageContent, BorderLayout.CENTER);

        back.setFocusable(false);
        back.addActionListener(e -> step(-1));
        next.setFocusable(false);
        next.putClientProperty("FlatLaf.style", "background:" + hex(Palette.ACCENT) + "; foreground:"
                + hex(SegmentedControl.onAccent()) + "; borderColor:" + hex(Palette.ACCENT) + "; font:bold; margin:10,26,10,26");
        next.setIcon(null);
        next.setHorizontalTextPosition(JButton.LEFT);
        next.setIconTextGap(10);
        next.addActionListener(e -> step(1));
        footerStatus.setForeground(Palette.MUTED);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(back);
        buttons.add(next);
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        footer.add(footerStatus, BorderLayout.WEST);
        footer.add(buttons, BorderLayout.EAST);
        card.add(footer, BorderLayout.SOUTH);
        return card;
    }

    /** Отмечает этап текущим (вызывается и при выборе в самой оболочке, и при переходе из другого места приложения). */
    void setCurrent(String stage) {
        current = stage;
        visited.add(stage);
        List<String> vis = visible();
        int i = vis.indexOf(stage);
        long ready = vis.stream().filter(this::isDone).count();
        ring.setFraction(vis.isEmpty() ? 0 : (double) ready / vis.size());
        ringText.setText(UiText.get("stageNavigation", "ready", ready, vis.size()));
        title.setText((i >= 0 ? (i + 1) + ". " : "") + StageSwitcher.displayName(stage));
        description.setText(DESCRIPTIONS.getOrDefault(stage, HINTS.getOrDefault(stage, "")));
        footerStatus.setText(isDone(stage) ? UiText.get("stageNavigation", "step.done") : UiText.get("stageNavigation", "step.active"));
        back.setEnabled(i > 0);
        boolean hasNext = i >= 0 && i < vis.size() - 1;
        next.setEnabled(hasNext);
        next.setText(hasNext ? UiText.get("stageNavigation", "next.stage", StageSwitcher.displayName(vis.get(i + 1))) : UiText.get("stageNavigation", "next"));
        next.setIcon(ShellIcons.of("arrow-right", 18, SegmentedControl::onAccent));
        refreshNames();
        rail.repaint();
    }

    private void refreshNames() {
        if (model == null) {
            return;
        }
        projectName.setText(model.getCurrentProject() != null ? model.getCurrentProject().getName() : UiText.get("stageNavigation", "project.none"));
        int n = model.getCurrentScene() != null ? model.getCurrentScene().getScreens().size() : 0;
        sceneName.setText(UiText.get("stageNavigation", "scene.screens",
                (model.getCurrentScene() != null ? model.getCurrentScene().getName() + " · " : ""), n));
    }

    /** Шаги, показанные в текущем режиме. */
    private List<String> visible() {
        List<String> out = new java.util.ArrayList<>();
        for (String s : stages) {
            if (!simple || !SIMPLE_HIDDEN.contains(s)) {
                out.add(s);
            }
        }
        return out;
    }

    private void setSimple(boolean simple) {
        this.simple = simple;
        onMode.accept(simple);
        applyMode();
        if (current != null) {
            setCurrent(current);
        }
    }

    private void applyMode() {
        List<String> vis = visible();
        for (Map.Entry<String, StepRow> e : rows.entrySet()) {
            e.getValue().setVisible(vis.contains(e.getKey()));
        }
        stepsBox.revalidate();
        stepsBox.repaint();
    }

    /** Подключает проверку готовности этапов по модели; галочка перерисовывается через {@link #refresh()}. */
    void setCompletion(java.util.function.Function<String, Boolean> completion) {
        this.completion = completion;
        rail.repaint();
    }

    void refresh() {
        rail.repaint();
    }

    /** Этап готов: по модели, если есть чем проверить, иначе по факту посещения. */
    boolean isDone(String stage) {
        Boolean byModel = completion.apply(stage);
        return byModel != null ? byModel : visited.contains(stage);
    }

    String current() {
        return current;
    }

    boolean isVisited(String stage) {
        return visited.contains(stage);
    }

    private void step(int delta) {
        List<String> vis = visible();
        int i = vis.indexOf(current) + delta;
        if (i >= 0 && i < vis.size()) {
            onSelect.accept(vis.get(i));
        }
    }

    private static String hex(Color c) {
        return String.format("#%06x", c.getRGB() & 0xFFFFFF);
    }

    private static Color inset() {
        return Palette.PANEL.brighter();
    }

    /** Строка шага: кружок с номером или галочкой, название и подсказка; рисуется кодом, цвета из {@link Palette}. */
    private final class StepRow extends JButton {
        private final int number;
        private final String stage;

        StepRow(int number, String stage) {
            this.number = number;
            this.stage = stage;
            setText(StageSwitcher.displayName(stage));
            putClientProperty("ave.theme.id", StageNavigation.controlId(stage));
            setForeground(Palette.TEXT);
            setFocusable(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setToolTipText(HINTS.get(stage));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 52));
            addActionListener(e -> onSelect.accept(stage));
        }

        @Override public Dimension getPreferredSize() {
            int width = horizontal ? 60 + getFontMetrics(getFont().deriveFont(Font.BOLD)).stringWidth(getText()) : 220;
            return new Dimension(width, 52);
        }

        @Override public Dimension getMinimumSize() {
            return horizontal ? getPreferredSize() : super.getMinimumSize();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            boolean cur = stage.equals(current);
            boolean done = !cur && isDone(stage);
            if (cur) {
                g2.setColor(inset());
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
            } else if (getModel().isRollover()) {
                g2.setColor(new Color(255, 255, 255, 12));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
            }
            int d = 30;
            int cx = 10;
            int cy = (getHeight() - d) / 2;
            Color acc = Palette.ACCENT;
            if (cur) {
                g2.setColor(acc);
            } else if (done) {
                g2.setColor(new Color(acc.getRed(), acc.getGreen(), acc.getBlue(), 55));
            } else {
                g2.setColor(inset());
            }
            g2.fillOval(cx, cy, d, d);
            FontMetrics fm0 = g2.getFontMetrics(getFont().deriveFont(Font.BOLD, 13f));
            if (done) {
                g2.setColor(acc);
                g2.setStroke(new java.awt.BasicStroke(2f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
                g2.drawLine(cx + 9, cy + 15, cx + 13, cy + 19);
                g2.drawLine(cx + 13, cy + 19, cx + 21, cy + 10);
            } else {
                g2.setFont(getFont().deriveFont(Font.BOLD, 13f));
                g2.setColor(cur ? SegmentedControl.onAccent() : Palette.MUTED);
                String num = String.valueOf(number);
                g2.drawString(num, cx + (d - fm0.stringWidth(num)) / 2, cy + (d + fm0.getAscent() - fm0.getDescent()) / 2);
            }
            int tx = cx + d + 12;
            g2.setFont(getFont().deriveFont(Font.BOLD));
            g2.setColor(getForeground());
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(getText(), tx, getHeight() / 2 - 2);
            g2.setFont(getFont().deriveFont(getFont().getSize2D() - 2f));
            g2.setColor(Palette.MUTED);
            String hint = getToolTipText() == null ? "" : getToolTipText();
            FontMetrics fs = g2.getFontMetrics();
            while (hint.length() > 3 && fs.stringWidth(hint) > getWidth() - tx - 6) {
                hint = hint.substring(0, hint.length() - 2) + "…";
            }
            g2.drawString(hint, tx, getHeight() / 2 + fm.getAscent() - 2);
            g2.dispose();
        }
    }
}
