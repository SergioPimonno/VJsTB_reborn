package com.vjstb.ledscheme.ui;

import java.awt.BasicStroke;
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
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.UIManager;

/**
 * Облик «Маршрут» (ветка {@code avetb_visuals}): шаги слева вместо полосы вкладок. Пройденные шаги отмечены галочкой,
 * текущий подсвечен акцентным цветом, под названием шага стоит короткая подсказка. Внизу кнопки «Назад» и «Далее: …».
 *
 * <p>Отметка «пройден» ставится по факту посещения в этой сессии, а не по содержимому проекта: проверять готовность каждого
 * этапа по модели — отдельная задача (в макете она считалась по состоянию экранов). Сами панели этапов не меняются, оболочка
 * только вызывает переданный {@code onSelect}.</p>
 */
final class GuideShell {

    private static final Map<String, String> HINTS = new LinkedHashMap<>();

    static {
        HINTS.put(StageSwitcher.SETUP, "Экраны, кабинеты, размер и форма");
        HINTS.put(StageSwitcher.POWER, "Цепи питания и нагрузка");
        HINTS.put(StageSwitcher.SIGNAL, "Цепочки, порты, контроллеры");
        HINTS.put(StageSwitcher.VISUALIZATION, "Маски для тех, кто делает контент");
        HINTS.put(StageSwitcher.SCENE_3D, "Экраны в пространстве, превью");
        HINTS.put(StageSwitcher.OUTPUT, "Спецификация и экспорт");
        HINTS.put(StageSwitcher.LIBRARIES, "Оборудование и кабели");
    }

    private final List<String> stages;
    private final Consumer<String> onSelect;
    private final Set<String> visited = new HashSet<>();
    private final Map<String, StepRow> rows = new LinkedHashMap<>();
    private final JPanel stepper = new JPanel();
    private final JPanel navBar = new JPanel(new BorderLayout(10, 0));
    private final JLabel progress = new JLabel();
    private final JButton back = new JButton("Назад");
    private final JButton next = new JButton("Далее");
    private String current;
    /** Готовность этапа по содержимому проекта: {@code true}/{@code false}, {@code null} — проверить нечем (тогда «пройден» = открывали). */
    private java.util.function.Function<String, Boolean> completion = st -> null;

    /** В простом режиме шаг «Библиотеки» не показывается: до него добираются из меню и палитры Ctrl+K. */
    private static final Set<String> SIMPLE_HIDDEN = Set.of(StageSwitcher.LIBRARIES);

    private boolean simple;
    private final Consumer<Boolean> onMode;

    GuideShell(List<String> stages, Consumer<String> onSelect) {
        this(stages, onSelect, false, v -> { });
    }

    GuideShell(List<String> stages, Consumer<String> onSelect, boolean simple, Consumer<Boolean> onMode) {
        this.stages = stages;
        this.onSelect = onSelect;
        this.simple = simple;
        this.onMode = onMode;

        stepper.setLayout(new BoxLayout(stepper, BoxLayout.Y_AXIS));
        stepper.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 1, borderColor()),
                BorderFactory.createEmptyBorder(10, 8, 10, 8)));
        JLabel head = new JLabel("Маршрут проекта");
        head.setFont(head.getFont().deriveFont(Font.BOLD));
        head.setBorder(BorderFactory.createEmptyBorder(0, 6, 8, 0));
        head.setAlignmentX(0f);
        stepper.add(head);
        int n = 1;
        for (String s : stages) {
            StepRow r = new StepRow(n++, s);
            r.setAlignmentX(0f);
            rows.put(s, r);
            stepper.add(r);
        }
        stepper.add(javax.swing.Box.createVerticalGlue());
        stepper.setPreferredSize(new Dimension(236, 100));
        applyMode();

        progress.setForeground(UIManager.getColor("Label.disabledForeground"));
        back.addActionListener(e -> step(-1));
        next.addActionListener(e -> step(1));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(back);
        buttons.add(next);
        navBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, borderColor()),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)));
        JPanel modes = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        modes.setOpaque(false);
        javax.swing.JToggleButton simpleBtn = new javax.swing.JToggleButton("Простой", simple);
        javax.swing.JToggleButton expertBtn = new javax.swing.JToggleButton("Эксперт", !simple);
        simpleBtn.setToolTipText("Без шага «Библиотеки»");
        javax.swing.ButtonGroup g = new javax.swing.ButtonGroup();
        for (javax.swing.JToggleButton b : new javax.swing.JToggleButton[] {simpleBtn, expertBtn}) {
            b.setFocusable(false);
            g.add(b);
            modes.add(b);
        }
        simpleBtn.addActionListener(e -> setSimple(true));
        expertBtn.addActionListener(e -> setSimple(false));
        navBar.add(modes, BorderLayout.WEST);
        navBar.add(progress, BorderLayout.CENTER);
        navBar.add(buttons, BorderLayout.EAST);
    }

    JComponent stepper() {
        return stepper;
    }

    JComponent navBar() {
        return navBar;
    }

    /** Отмечает этап текущим (вызывается и при выборе в самой оболочке, и при переходе из другого места приложения). */
    void setCurrent(String stage) {
        current = stage;
        visited.add(stage);
        List<String> vis = visible();
        int i = vis.indexOf(stage);
        long ready = vis.stream().filter(this::isDone).count();
        progress.setText((i >= 0 ? "Шаг " + (i + 1) + " из " + vis.size() + ", готово: " + ready + "  ·  " : "") + stage + ": "
                + HINTS.getOrDefault(stage, ""));
        back.setEnabled(i > 0);
        boolean hasNext = i >= 0 && i < vis.size() - 1;
        next.setEnabled(hasNext);
        next.setText(hasNext ? "Далее: " + vis.get(i + 1) : "Далее");
        stepper.repaint();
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
        stepper.revalidate();
        stepper.repaint();
    }

    /** Подключает проверку готовности этапов по модели; галочка перерисовывается через {@link #refresh()}. */
    void setCompletion(java.util.function.Function<String, Boolean> completion) {
        this.completion = completion;
        stepper.repaint();
    }

    void refresh() {
        stepper.repaint();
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

    private static Color borderColor() {
        Color c = UIManager.getColor("Component.borderColor");
        return c != null ? c : Color.GRAY;
    }

    private static Color accent() {
        Color c = UIManager.getColor("Component.accentColor");
        if (c == null) {
            c = UIManager.getColor("Button.default.background");
        }
        return c != null ? c : new Color(0x2F6FED);
    }

    /** Строка шага: кружок с номером или галочкой, название и подсказка; рисуется кодом, цвета по теме. */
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
            setToolTipText(HINTS.get(stage));
            setPreferredSize(new Dimension(220, 50));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 50));
            addActionListener(e -> onSelect.accept(stage));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            boolean cur = stage.equals(current);
            boolean done = !cur && isDone(stage);
            Color acc = accent();
            if (cur) {
                g2.setColor(new Color(acc.getRed(), acc.getGreen(), acc.getBlue(), 40));
                g2.fillRoundRect(0, 2, getWidth() - 1, getHeight() - 4, 10, 10);
            } else if (getModel().isRollover()) {
                g2.setColor(new Color(128, 128, 128, 30));
                g2.fillRoundRect(0, 2, getWidth() - 1, getHeight() - 4, 10, 10);
            }
            int d = 26;
            int cx = 8;
            int cy = (getHeight() - d) / 2;
            if (done) {
                g2.setColor(acc);
                g2.fillOval(cx, cy, d, d);
                g2.setColor(Color.WHITE);
                g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawLine(cx + 7, cy + 13, cx + 11, cy + 17);
                g2.drawLine(cx + 11, cy + 17, cx + 19, cy + 8);
            } else {
                g2.setStroke(new BasicStroke(2f));
                g2.setColor(cur ? acc : borderColor());
                g2.drawOval(cx, cy, d, d);
                g2.setFont(getFont().deriveFont(Font.BOLD, 12f));
                g2.setColor(cur ? acc : UIManager.getColor("Label.disabledForeground"));
                FontMetrics fm = g2.getFontMetrics();
                String num = String.valueOf(number);
                g2.drawString(num, cx + (d - fm.stringWidth(num)) / 2, cy + (d + fm.getAscent() - fm.getDescent()) / 2);
            }
            int tx = cx + d + 10;
            g2.setFont(getFont().deriveFont(cur ? Font.BOLD : Font.PLAIN));
            g2.setColor(UIManager.getColor("Label.foreground"));
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(stage, tx, getHeight() / 2 - 2);
            g2.setFont(getFont().deriveFont(getFont().getSize2D() - 2f));
            g2.setColor(UIManager.getColor("Label.disabledForeground"));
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
