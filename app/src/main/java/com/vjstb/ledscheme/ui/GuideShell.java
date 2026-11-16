package com.vjstb.ledscheme.ui;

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
        HINTS.put(StageSwitcher.SETUP, "Экраны и кабинеты");
        HINTS.put(StageSwitcher.POWER, "Цепи и нагрузка");
        HINTS.put(StageSwitcher.SIGNAL, "Цепочки и порты");
        HINTS.put(StageSwitcher.VISUALIZATION, "Картинки для контента");
        HINTS.put(StageSwitcher.SCENE_3D, "Экраны в пространстве");
        HINTS.put(StageSwitcher.OUTPUT, "Спецификация и экспорт");
        HINTS.put(StageSwitcher.LIBRARIES, "Оборудование и кабели");
        DESCRIPTIONS.put(StageSwitcher.SETUP, "Добавьте экраны и задайте размер в кабинетах, а форму подправьте: разрешение, вес и мощность посчитаются сами.");
        DESCRIPTIONS.put(StageSwitcher.POWER, "Распределите кабинеты по фазам и постройте цепи питания. Нагрузка по фазам считается сама.");
        DESCRIPTIONS.put(StageSwitcher.SIGNAL, "Разведите кабинеты по портам контроллера и постройте цепочки сигнала.");
    }

    /** Быстрые действия шапки: id команды, подпись, значок. Показываются те, что есть в реестре команд. */
    private static final String[][] QUICK = {
        {"undo", "Отменить", "undo"}, {"vtiming", "Видеотайминг", "clock"}, {"planner", "Планер", "layout"},
        {"vehicle", "Транспорт", "truck"}, {"sync", "Синхронизация", "network"}};

    /** В простом режиме шаг «Библиотеки» не показывается: до него добираются из меню и палитры Ctrl+K. */
    private static final Set<String> SIMPLE_HIDDEN = Set.of(StageSwitcher.LIBRARIES);

    private final List<String> stages;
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
    private final JButton back = new JButton("Назад");
    private final JButton next = new JButton("Далее");
    private final Consumer<Boolean> onMode;
    private boolean simple;
    private JButton librariesBtn;
    private String current;
    private AppModel model;
    /** Готовность этапа по содержимому проекта: {@code true}/{@code false}, {@code null} — проверить нечем (тогда «пройден» = открывали). */
    private java.util.function.Function<String, Boolean> completion = st -> null;

    GuideShell(List<String> stages, Consumer<String> onSelect, boolean simple, Consumer<Boolean> onMode) {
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
        root.add(header(ctx), BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(16, 0));
        body.setOpaque(false);
        body.add(buildRail(), BorderLayout.WEST);
        body.add(buildCard(stageContent), BorderLayout.CENTER);
        root.add(body, BorderLayout.CENTER);
        applyMode();
        return root;
    }

    private JComponent header(UiShell.Context ctx) {
        projectName.setFont(projectName.getFont().deriveFont(Font.BOLD, projectName.getFont().getSize2D() + 3f));
        sceneName.setForeground(Palette.MUTED);
        JPanel names = new JPanel();
        names.setLayout(new BoxLayout(names, BoxLayout.Y_AXIS));
        names.setOpaque(false);
        names.add(projectName);
        names.add(sceneName);

        SegmentedControl mode = new SegmentedControl(List.of("Простой", "Эксперт"), simple ? 0 : 1, true)
                .onChange(i -> setSimple(i == 0));
        JButton search = iconButton("search", "Поиск команд и этапов (Ctrl+K)");
        search.addActionListener(e -> ctx.openPalette());
        // «Библиотеки» — вспомогательный раздел, не шаг маршрута; в «Простом» режиме кнопки нет (раздел доступен через Ctrl+K)
        librariesBtn = new JButton("Библиотеки", ShellIcons.of("layers", 16));
        librariesBtn.setToolTipText("Оборудование, кабели, контроллеры и другие библиотеки");
        librariesBtn.setFocusable(false);
        librariesBtn.setVisible(!simple);
        librariesBtn.addActionListener(e -> onSelect.accept(StageSwitcher.LIBRARIES));

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        right.setOpaque(false);
        right.add(librariesBtn);
        right.add(mode);
        right.add(search);

        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(names, BorderLayout.WEST);
        top.add(right, BorderLayout.EAST);

        JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        chips.setOpaque(false);
        JLabel quick = new JLabel("Быстрые действия");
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
        refreshNames();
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
        rail.setBorder(BorderFactory.createEmptyBorder(22, 12, 14, 12));
        rail.setPreferredSize(new Dimension(250, 100));
        JPanel head = new JPanel();
        head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
        head.setOpaque(false);
        ring.setAlignmentX(0.5f);
        ringText.setAlignmentX(0.5f);
        ringText.setForeground(Palette.MUTED);
        head.add(ring);
        head.add(Box.createVerticalStrut(6));
        head.add(ringText);
        head.add(Box.createVerticalStrut(14));
        rail.add(head, BorderLayout.NORTH);

        stepsBox.setLayout(new BoxLayout(stepsBox, BoxLayout.Y_AXIS));
        stepsBox.setOpaque(false);
        int n = 1;
        for (String s : stages) {
            StepRow r = new StepRow(n++, s);
            r.setAlignmentX(0f);
            rows.put(s, r);
            stepsBox.add(r);
            stepsBox.add(Box.createVerticalStrut(2));
        }
        rail.add(stepsBox, BorderLayout.CENTER);
        return rail;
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
        ringText.setText("Готово " + ready + " из " + vis.size());
        title.setText((i >= 0 ? (i + 1) + ". " : "") + stage);
        description.setText(DESCRIPTIONS.getOrDefault(stage, HINTS.getOrDefault(stage, "")));
        footerStatus.setText(isDone(stage) ? "Этот шаг готов." : "Шаг в работе.");
        back.setEnabled(i > 0);
        boolean hasNext = i >= 0 && i < vis.size() - 1;
        next.setEnabled(hasNext);
        next.setText(hasNext ? "Далее: " + vis.get(i + 1) : "Далее");
        next.setIcon(ShellIcons.of("arrow-right", 18, SegmentedControl::onAccent));
        refreshNames();
        rail.repaint();
    }

    private void refreshNames() {
        if (model == null) {
            return;
        }
        projectName.setText(model.getCurrentProject() != null ? model.getCurrentProject().getName() : "Нет проекта");
        int n = model.getCurrentScene() != null ? model.getCurrentScene().getScreens().size() : 0;
        sceneName.setText((model.getCurrentScene() != null ? model.getCurrentScene().getName() + " · " : "") + n + " экр.");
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
        if (librariesBtn != null) {
            librariesBtn.setVisible(!simple);
        }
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
            setFocusable(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setToolTipText(HINTS.get(stage));
            setPreferredSize(new Dimension(220, 52));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 52));
            addActionListener(e -> onSelect.accept(stage));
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
            g2.setColor(Palette.TEXT);
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(stage, tx, getHeight() / 2 - 2);
            g2.setFont(getFont().deriveFont(getFont().getSize2D() - 2f));
            g2.setColor(Palette.MUTED);
            String hint = HINTS.getOrDefault(stage, "");
            FontMetrics fs = g2.getFontMetrics();
            while (hint.length() > 3 && fs.stringWidth(hint) > getWidth() - tx - 6) {
                hint = hint.substring(0, hint.length() - 2) + "…";
            }
            g2.drawString(hint, tx, getHeight() / 2 + fm.getAscent() - 2);
            g2.dispose();
        }
    }
}
