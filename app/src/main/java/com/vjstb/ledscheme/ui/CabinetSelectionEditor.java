package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ScreenLogic;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.prefs.Preferences;
import javax.swing.AbstractAction;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

/**
 * Групповое редактирование кабинетов экрана в Сетапе (запрос 2026-11-14: «выделить область и сдвинуть, удалить или
 * изменить тип — по одному кабинету в большом экране это делать больно»). Два переключаемых режима:
 *
 * <ul>
 * <li><b>Инженер</b> — прежнее управление (протяжка кабинета, радиальное меню ПКМ) плюс выделение: зажатая ЛКМ вне
 *     кабинетов рисует рамку, Ctrl+клик добавляет/убирает отдельные кабинеты. Действия радиального меню над кабинетом
 *     из выделения («Удалить кабинет», «Тип») применяются ко всей области; действие над кабинетом вне области
 *     сбрасывает выделение.</li>
 * <li><b>Художник</b> — плавающая панель инструментов «Выбор / Кисть / Ластик / Добавить»: протяжка красит или стирает
 *     ячейки разом, «Добавить» ставит кабинет в любой точке экрана (сетка нарастает сама), выделенное двигается
 *     протяжкой или стрелками клавиатуры.</li>
 * </ul>
 * Выделение — только видимые кабинеты текущего экрана. Все действия — массовые методы {@link AppModel}, одна запись
 * отмены каждое. Стрелки сдвигают выделение на ячейку, Delete удаляет, Esc снимает выделение, Ctrl+A выделяет всё.
 */
public final class CabinetSelectionEditor {

    /** Режим управления. */
    public enum Mode { ENGINEER, ARTIST }

    private enum Tool { SELECT, BRUSH, ERASE, ADD }

    private static final Color SEL_FILL = new Color(255, 190, 40, 90);
    private static final Color SEL_LINE = new Color(255, 190, 40);
    private static final Color ERASE_FILL = new Color(230, 70, 70, 120);
    private static final Color BRUSH_FILL = new Color(70, 140, 230, 120);
    private static final Color ADD_FILL = new Color(70, 190, 110, 120);
    private static final String PREF_MODE = "setup.cabinet.editMode";

    private final AppModel model;
    private final SceneCanvasPanel canvas;
    private Mode mode;
    private boolean active;

    private final Set<String> selection = new LinkedHashSet<>();
    private String selectionScreenId;
    private Tool tool = Tool.SELECT;

    private Point bandStart;
    private Point bandEnd;
    private boolean bandAdditive;
    private final Set<String> paintIds = new LinkedHashSet<>();
    private final Set<Point> addCells = new LinkedHashSet<>(); // x = колонка, y = ряд
    private Point lastPaintPoint;
    private Point brushReleasePoint = new Point();
    private Point moveStart;
    private int moveDx;
    private int moveDy;
    private boolean gesture;

    private JDialog palette;
    private final AppModel.Listener modelListener = this::onModelChanged;

    public void dispose() {
        active = false;
        model.removeListener(modelListener);
        if (palette != null) { palette.dispose(); palette = null; }
    }
    private JPanel modePanel;
    private JRadioButton artist;
    private final java.util.EnumMap<Tool,JToggleButton> toolButtons = new java.util.EnumMap<>(Tool.class);

    public CabinetSelectionEditor(AppModel model, SceneCanvasPanel canvas) {
        this.model = model;
        this.canvas = canvas;
        Mode saved = Mode.ENGINEER;
        try {
            saved = Mode.valueOf(Preferences.userNodeForPackage(CabinetSelectionEditor.class).get(PREF_MODE, "ENGINEER"));
        } catch (RuntimeException ignored) {
            // нет сохранённого режима — «Инженер»
        }
        this.mode = saved;
        model.addListener(modelListener);
        canvas.addHierarchyListener(ev -> {
            if ((ev.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0) {
                syncPalette(); // переключили этап или окно свернули — панель уходит вместе с холстом
            }
        });
        canvas.addHierarchyBoundsListener(new java.awt.event.HierarchyBoundsAdapter() {
            @Override public void ancestorMoved(java.awt.event.HierarchyEvent e) { clampVisiblePalette(); }
            @Override public void ancestorResized(java.awt.event.HierarchyEvent e) { clampVisiblePalette(); }
        });
        installKeys();
        for (Tool next : Tool.values()) {
            String id = "artist." + next.name().toLowerCase(java.util.Locale.ROOT);
            canvas.getActionMap().put(id, new AbstractAction(ThemeStudioTools.t("op." + id)) {
                @Override public boolean isEnabled() { return model.getCurrentScreen() != null; }
                @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                    if (!isEnabled()) return;
                    canvas.setDetailMode(true, false, false);
                    setActive(true);
                    if (artist != null) artist.doClick(0);
                    else setMode(Mode.ARTIST);
                    if (toolButtons.containsKey(next)) toolButtons.get(next).doClick(0);
                }
            });
        }
    }

    public Mode mode() {
        return mode;
    }

    /** Включён детальный режим холста («Кабинеты по отдельности») — только в нём работает выделение и видна панель. */
    public void setActive(boolean on) {
        active = on;
        if (!on) {
            clearSelection();
        }
        syncPalette();
    }

    public void setMode(Mode m) {
        if (m == mode) {
            // «Художник» уже выбран, а панель закрыли крестиком: повторный выбор режима возвращает её
            syncPalette();
            return;
        }
        mode = m;
        try {
            Preferences.userNodeForPackage(CabinetSelectionEditor.class).put(PREF_MODE, m.name());
        } catch (RuntimeException ignored) {
            // не сохранилось — не критично
        }
        tool = Tool.SELECT;
        gesture = false;
        bandStart = null;
        paintIds.clear();
        addCells.clear();
        clearSelection();
        syncPalette();
    }

    /** Переключатель режимов — маленькая строка под холстом. */
    public JComponent modePanel() {
        if (modePanel != null) {
            return modePanel;
        }
        modePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        modePanel.setOpaque(false);
        modePanel.setAlignmentX(0f);
        modePanel.add(new JLabel(UiText.get("cabinetControls", "mode")));
        ButtonGroup g = new ButtonGroup();
        JRadioButton eng = new JRadioButton(UiText.get("cabinetControls", "mode.engineer"), mode == Mode.ENGINEER);
        eng.setToolTipText(UiText.get("cabinetControls", "mode.engineerTip"));
        JRadioButton art = new JRadioButton(UiText.get("cabinetControls", "mode.artist"), mode == Mode.ARTIST);
        artist = art;
        art.setToolTipText(UiText.get("cabinetControls", "mode.artistTip"));
        for (JRadioButton b : new JRadioButton[]{eng, art}) {
            b.setOpaque(false);
            b.setFocusable(false);
            g.add(b);
            modePanel.add(b);
        }
        eng.addActionListener(e -> setMode(Mode.ENGINEER));
        art.addActionListener(e -> setMode(Mode.ARTIST));
        return modePanel;
    }

    // ---- плавающая панель инструментов (режим «Художник») ----

    private void syncPalette() {
        // панель нужна только пока открыт проект с выбранным экраном и холст Сетапа виден (в пустом окне и на других
        // этапах её нет)
        boolean show = active && mode == Mode.ARTIST && model.getCurrentScreen() != null && canvas.isShowing();
        if (show) {
            JDialog d = palette();
            if (!d.isVisible()) {
                java.awt.Rectangle visible = canvas.getVisibleRect();
                Point p = new Point(visible.x + 14, visible.y + 14);
                SwingUtilities.convertPointToScreen(p, canvas);
                d.setLocation(p);
                d.pack(); // size from the current icon size and interface scale, not from an earlier state
                keepPaletteOnScreen(d);
                d.setVisible(true);
                d.pack(); // the frame insets are known only once the window exists
                keepPaletteOnScreen(d);
            }
            keepPaletteOnScreen(d);
        } else if (palette != null) {
            palette.setVisible(false);
        }
        canvas.repaint();
    }

    private void clampVisiblePalette() {
        if (palette != null && palette.isVisible()) keepPaletteOnScreen(palette);
    }

    private void keepPaletteOnScreen(JDialog dialog) {
        var config = canvas.getGraphicsConfiguration();
        if (config == null) return;
        var area = new java.awt.Rectangle(config.getBounds());
        var insets = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(config);
        area.x += insets.left; area.y += insets.top;
        area.width -= insets.left + insets.right; area.height -= insets.top + insets.bottom;
        dialog.setLocation(Math.max(area.x, Math.min(dialog.getX(), area.x + area.width - dialog.getWidth())),
                Math.max(area.y, Math.min(dialog.getY(), area.y + area.height - dialog.getHeight())));
    }

    /** Размер значков плавающей панели, px (мелкие/средние/крупные); выбор — ПКМ по панели, помнится между запусками. */
    private static final int[] TOOL_SIZES = {16, 20, 28};
    private static final String[] TOOL_SIZE_LABELS = {"tool.size.small", "tool.size.medium", "tool.size.large"};
    private static final String PREF_TOOL_SIZE = "cabinetPaletteIconSize";
    private int toolSize = java.util.prefs.Preferences.userNodeForPackage(CabinetSelectionEditor.class)
            .getInt(PREF_TOOL_SIZE, 20);

    /** The icon size in pixels at the current interface scale. */
    private int iconPx = 20;

    private JDialog palette() {
        if (palette != null) {
            return palette;
        }
        java.awt.Window owner = SwingUtilities.getWindowAncestor(canvas);
        palette = new JDialog(owner, "");
        palette.setType(java.awt.Window.Type.UTILITY); // узкая рамка с мини-заголовком, как у панелей инструментов
        palette.setFocusableWindowState(false); // фокус остаётся на холсте — стрелки и Delete работают
        palette.setResizable(false);
        palette.setDefaultCloseOperation(JDialog.HIDE_ON_CLOSE);
        fillPalette();
        return palette;
    }

    private void fillPalette() {
        JPanel box = new JPanel();
        box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
        box.setBorder(javax.swing.BorderFactory.createEmptyBorder(3, 3, 3, 3));
        ButtonGroup group = new ButtonGroup();
        iconPx = com.formdev.flatlaf.util.UIScale.scale(toolSize); // icons follow the interface scale
        box.add(toolButton(group, ToolIcon.Kind.SELECT, Tool.SELECT, UiText.get("cabinetControls", "tool.selectTip")));
        box.add(javax.swing.Box.createVerticalStrut(3));
        box.add(toolButton(group, ToolIcon.Kind.BRUSH, Tool.BRUSH,
                UiText.get("cabinetControls", "tool.brushTip")));
        box.add(javax.swing.Box.createVerticalStrut(3));
        box.add(toolButton(group, ToolIcon.Kind.ERASER, Tool.ERASE, UiText.get("cabinetControls", "tool.eraseTip")));
        box.add(javax.swing.Box.createVerticalStrut(3));
        box.add(toolButton(group, ToolIcon.Kind.ADD, Tool.ADD,
                UiText.get("cabinetControls", "tool.addTip")));
        javax.swing.JPopupMenu sizes = new javax.swing.JPopupMenu();
        for (int i = 0; i < TOOL_SIZES.length; i++) {
            int size = TOOL_SIZES[i];
            javax.swing.JRadioButtonMenuItem item = new javax.swing.JRadioButtonMenuItem(
                    UiText.get("cabinetControls", TOOL_SIZE_LABELS[i]), size == toolSize);
            item.addActionListener(e -> {
                toolSize = size;
                java.util.prefs.Preferences.userNodeForPackage(CabinetSelectionEditor.class)
                        .putInt(PREF_TOOL_SIZE, size);
                fillPalette();
            });
            sizes.add(item);
        }
        box.setComponentPopupMenu(sizes);
        for (java.awt.Component c : box.getComponents()) {
            if (c instanceof JComponent jc) {
                jc.setComponentPopupMenu(sizes);
            }
        }
        palette.setContentPane(box);
        palette.pack();
        palette.revalidate();
    }

    private JToggleButton toolButton(ButtonGroup group, ToolIcon.Kind kind, Tool t, String tip) {
        JToggleButton b = new JToggleButton(new ToolIcon(kind, iconPx), t == tool);
        b.setToolTipText(tip);
        b.setFocusable(false);
        java.awt.Dimension d = new java.awt.Dimension(iconPx + com.formdev.flatlaf.util.UIScale.scale(12), iconPx + com.formdev.flatlaf.util.UIScale.scale(12));
        b.setPreferredSize(d);
        b.setMinimumSize(d);
        b.setMaximumSize(d);
        group.add(b);
        toolButtons.put(t,b);
        b.addActionListener(e -> {
            tool = t;
            addCells.clear();
            paintIds.clear();
            canvas.repaint();
        });
        return b;
    }

    /** Значок инструмента (рисуется кодом, цвет — по теме). */
    private static final class ToolIcon implements javax.swing.Icon {
        enum Kind { SELECT, BRUSH, ERASER, ADD }

        private final Kind kind;
        private final int size;

        ToolIcon(Kind kind, int size) {
            this.kind = kind;
            this.size = size;
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }

        @Override
        public void paintIcon(java.awt.Component c, java.awt.Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            g2.translate(x, y);
            g2.scale(size / 24.0, size / 24.0);
            g2.setColor(c.getForeground());
            g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            switch (kind) {
                case SELECT -> {
                    g2.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f,
                            new float[]{3f, 2.5f}, 0f));
                    g2.drawRect(3, 3, 14, 14);
                    g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    java.awt.Polygon arrow = new java.awt.Polygon(new int[]{11, 11, 14, 16, 18, 16, 22},
                            new int[]{11, 22, 19, 23, 22, 18, 18}, 7);
                    g2.fillPolygon(arrow);
                }
                case BRUSH -> {
                    g2.drawLine(19, 4, 10, 13);
                    g2.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2.drawLine(9, 14, 6, 17);
                    g2.setStroke(new BasicStroke(1.8f));
                    g2.drawOval(3, 17, 5, 5);
                }
                case ERASER -> {
                    java.awt.geom.Path2D p = new java.awt.geom.Path2D.Double();
                    p.moveTo(4, 15);
                    p.lineTo(13, 5);
                    p.lineTo(21, 11);
                    p.lineTo(13, 20);
                    p.lineTo(8, 20);
                    p.closePath();
                    g2.draw(p);
                    g2.drawLine(9, 10, 17, 17);
                    g2.drawLine(3, 22, 21, 22);
                }
                case ADD -> {
                    g2.drawRect(3, 3, 18, 18);
                    g2.drawLine(12, 7, 12, 17);
                    g2.drawLine(7, 12, 17, 12);
                }
                default -> { }
            }
            g2.dispose();
        }
    }

    private void installKeys() {
        javax.swing.InputMap im = canvas.getInputMap(JComponent.WHEN_FOCUSED);
        javax.swing.ActionMap am = canvas.getActionMap();
        bind(im, am, KeyEvent.VK_DELETE, 0, "sel.delete", this::deleteSelected);
        bind(im, am, KeyEvent.VK_ESCAPE, 0, "sel.clear", this::clearSelection);
        bind(im, am, KeyEvent.VK_A, InputEvent.CTRL_DOWN_MASK, "sel.all", this::selectAll);
        bind(im, am, KeyEvent.VK_LEFT, 0, "sel.left", () -> move(0, -1));
        bind(im, am, KeyEvent.VK_RIGHT, 0, "sel.right", () -> move(0, 1));
        bind(im, am, KeyEvent.VK_UP, 0, "sel.up", () -> move(-1, 0));
        bind(im, am, KeyEvent.VK_DOWN, 0, "sel.down", () -> move(1, 0));
    }

    private void bind(javax.swing.InputMap im, javax.swing.ActionMap am, int key, int mods, String name, Runnable r) {
        im.put(KeyStroke.getKeyStroke(key, mods), name);
        am.put(name, new AbstractAction() {
            @Override public boolean isEnabled() {
                return active && (!selection.isEmpty() || name.equals("sel.all") && model.getCurrentScreen() != null);
            }
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (active && !selection.isEmpty()) {
                    r.run();
                } else if (active && name.equals("sel.all")) {
                    r.run();
                }
            }
        });
    }

    // ---- состояние ----

    private void onModelChanged() {
        Screen cur = model.getCurrentScreen();
        String id = cur == null ? null : cur.getId();
        if (!java.util.Objects.equals(id, selectionScreenId)) {
            selection.clear();
            selectionScreenId = id;
        } else if (cur != null) {
            Set<String> alive = new LinkedHashSet<>();
            for (CabinetInstance c : cur.getCabinets()) {
                if (!c.isHidden()) {
                    alive.add(c.getId());
                }
            }
            selection.retainAll(alive);
        }
        syncPalette();
        canvas.repaint();
    }

    public void clearSelection() {
        if (!selection.isEmpty()) {
            selection.clear();
            canvas.repaint();
        }
    }

    private void selectAll() {
        Screen cur = model.getCurrentScreen();
        if (cur == null) {
            return;
        }
        selection.clear();
        for (CabinetInstance c : cur.getCabinets()) {
            if (!c.isHidden()) {
                selection.add(c.getId());
            }
        }
        canvas.repaint();
    }

    /** Для радиального меню (режим «Инженер»): если кабинет входит в выделенную область — вся область, иначе выделение
     *  сбрасывается (действие над кабинетом вне области) и возвращается пусто. */
    public Set<String> groupFor(String cabId) {
        if (!active) {
            return java.util.Collections.emptySet();
        }
        if (selection.contains(cabId)) {
            return new LinkedHashSet<>(selection);
        }
        clearSelection();
        return java.util.Collections.emptySet();
    }

    // ---- действия над выделением ----

    private void deleteSelected() {
        int n = model.setCabinetsHidden(selection, true);
        clearSelection();
    }

    private void move(int dRow, int dCol) {
        if (!model.moveCabinets(selection, dRow, dCol)) {
            java.awt.Toolkit.getDefaultToolkit().beep();
        } else {
        }
    }

    // ---- мышь ----

    /** @return {@code true}, если нажатие обработано редактором (холст дальше ничего не делает) */
    public boolean mousePressed(MouseEvent e) {
        if (!active || !SwingUtilities.isLeftMouseButton(e)) {
            return false;
        }
        Screen cur = model.getCurrentScreen();
        if (cur == null) {
            return false;
        }
        Screen hit = canvas.screenAtPoint(e.getX(), e.getY());
        if (hit != null && hit != cur) {
            return false;
        }
        CabinetGrid geo = canvas.gridGeometry(cur);
        if (geo == null) {
            return false;
        }
        selectionScreenId = cur.getId();
        CabinetInstance cab = visibleCabinetAt(cur, geo, e.getPoint());
        boolean multi = e.isControlDown() || e.isShiftDown();
        if (mode == Mode.ENGINEER) {
            if (cab != null) {
                if (multi) {
                    if (!selection.remove(cab.getId())) {
                        selection.add(cab.getId());
                    }
                    canvas.repaint();
                    return true;
                }
                if (!selection.contains(cab.getId())) {
                    clearSelection(); // действие над кабинетом вне области — выделение сбрасывается
                }
                return false; // дальше — прежнее перетаскивание кабинета
            }
            startBand(e, multi);
            return true;
        }
        // режим «Художник»
        gesture = true;
        if (tool == Tool.SELECT) {
            if (cab != null && selection.contains(cab.getId()) && !multi) {
                moveStart = e.getPoint();
                moveDx = 0;
                moveDy = 0;
                return true;
            }
            startBand(e, multi);
            return true;
        }
        paintIds.clear();
        addCells.clear();
        lastPaintPoint = null;
        paintAt(e.getPoint(), cur, geo);
        return true;
    }

    private void startBand(MouseEvent e, boolean additive) {
        gesture = true;
        bandStart = e.getPoint();
        bandEnd = e.getPoint();
        bandAdditive = additive;
        canvas.repaint();
    }

    public boolean mouseDragged(MouseEvent e) {
        if (!gesture) {
            return false;
        }
        Screen cur = model.getCurrentScreen();
        CabinetGrid geo = cur == null ? null : canvas.gridGeometry(cur);
        if (cur == null || geo == null) {
            return true;
        }
        if (moveStart != null) {
            moveDx = e.getX() - moveStart.x;
            moveDy = e.getY() - moveStart.y;
        } else if (bandStart != null) {
            bandEnd = e.getPoint();
        } else {
            paintAt(e.getPoint(), cur, geo);
        }
        canvas.repaint();
        return true;
    }

    public boolean mouseReleased(MouseEvent e) {
        if (!gesture) {
            return false;
        }
        gesture = false;
        Screen cur = model.getCurrentScreen();
        CabinetGrid geo = cur == null ? null : canvas.gridGeometry(cur);
        if (cur != null && geo != null) {
            if (moveStart != null) {
                commitMove(cur, geo, e.getPoint());
            } else if (bandStart != null) {
                bandEnd = e.getPoint();
                commitBand(cur, geo);
            } else {
                brushReleasePoint = e.getPoint();
                commitPaint();
            }
        }
        bandStart = null;
        bandEnd = null;
        moveStart = null;
        canvas.repaint();
        return true;
    }

    private CabinetInstance visibleCabinetAt(Screen cur, CabinetGrid geo, Point p) {
        List<CabinetInstance> all = cur.getCabinets();
        for (int i = all.size() - 1; i >= 0; i--) {
            CabinetInstance c = all.get(i);
            if (!c.isHidden() && canvas.cabinetRect(cur, c, geo).contains(p)) {
                return c;
            }
        }
        return null;
    }

    private void paintAt(Point p, Screen cur, CabinetGrid geo) {
        Point from = lastPaintPoint == null ? p : lastPaintPoint;
        int steps = Math.max(1, (int) (from.distance(p) / 3));
        for (int i = 0; i <= steps; i++) {
            Point q = new Point(from.x + (p.x - from.x) * i / steps, from.y + (p.y - from.y) * i / steps);
            if (tool == Tool.ADD) {
                int col = (int) Math.floor((q.x - geo.x()) / geo.cellW());
                int row = (int) Math.floor((q.y - geo.y()) / geo.cellH());
                CabinetInstance there = null;
                for (CabinetInstance c : cur.getCabinets()) {
                    if (c.getRowIndex() == row && c.getColIndex() == col) {
                        there = c;
                    }
                }
                if (there == null || there.isHidden()) {
                    addCells.add(new Point(col, row));
                }
            } else {
                CabinetInstance c = visibleCabinetAt(cur, geo, q);
                if (c != null) {
                    paintIds.add(c.getId());
                }
            }
        }
        lastPaintPoint = p;
    }

    private void commitPaint() {
        int n = 0;
        if (tool == Tool.ADD && !addCells.isEmpty()) {
            List<int[]> cells = new ArrayList<>();
            for (Point c : addCells) {
                cells.add(new int[]{c.y, c.x});
            }
            try {
                List<String> ids = model.addCabinetsAtCells(cells);
                n = ids.size();
                selection.clear();
                selection.addAll(ids); // добавленные сразу выделены — их можно двигать стрелками
            } catch (ScreenLogic.CabinetAddException ex) {
            }
        } else if (tool == Tool.ERASE && !paintIds.isEmpty()) {
            n = model.setCabinetsHidden(paintIds, true);
        } else if (tool == Tool.BRUSH && !paintIds.isEmpty()) {
            showBrushTypeMenu(new LinkedHashSet<>(paintIds), brushReleasePoint);
            addCells.clear();
            lastPaintPoint = null;
            return; // закрашенная область остаётся на экране, пока выбирают тип
        }
        paintIds.clear();
        addCells.clear();
        lastPaintPoint = null;
        if (n > 0) {
        }
    }

    /** Кисть: после закрашивания области сразу выпадает список типов кабинета; Esc или клик мимо — отмена. */
    private void showBrushTypeMenu(Set<String> ids, Point at) {
        javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
        javax.swing.JMenuItem def = new javax.swing.JMenuItem(UiText.get("cabinetControls", "brush.defaultType"));
        def.addActionListener(e -> model.setCabinetsType(ids, null));
        menu.add(def);
        for (CabinetType t : model.getPaletteCabinetTypes()) {
            javax.swing.JMenuItem item = new javax.swing.JMenuItem(t.getName());
            item.addActionListener(e -> model.setCabinetsType(ids, t.getId()));
            menu.add(item);
        }
        menu.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
            }

            @Override
            public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) {
                paintIds.clear(); // выбор уже захвачен в ids; закрашенный предпросмотр больше не нужен
                canvas.repaint();
            }

            @Override
            public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) {
            }
        });
        menu.show(canvas, at.x, at.y);
    }

    private void commitMove(Screen cur, CabinetGrid geo, Point end) {
        int dCol = (int) Math.round((end.x - moveStart.x) / (double) geo.cellW());
        int dRow = (int) Math.round((end.y - moveStart.y) / (double) geo.cellH());
        if (dCol == 0 && dRow == 0) {
            CabinetInstance c = visibleCabinetAt(cur, geo, end);
            if (c != null && Math.abs(end.x - moveStart.x) < 4 && Math.abs(end.y - moveStart.y) < 4) {
                selection.clear();
                selection.add(c.getId()); // простой клик по выделенному — оставить только его
            }
            return;
        }
        move(dRow, dCol);
    }

    private void commitBand(Screen cur, CabinetGrid geo) {
        Rectangle band = bandRect();
        boolean click = band.width < 4 && band.height < 4;
        Set<String> picked = new LinkedHashSet<>();
        List<CabinetInstance> all = cur.getCabinets();
        for (int i = all.size() - 1; i >= 0; i--) {
            CabinetInstance c = all.get(i);
            if (c.isHidden()) {
                continue;
            }
            Rectangle r = canvas.cabinetRect(cur, c, geo);
            if (click ? r.contains(band.x, band.y) : r.intersects(band)) {
                picked.add(c.getId());
                if (click) {
                    break;
                }
            }
        }
        if (!bandAdditive) {
            selection.clear();
        }
        selection.addAll(picked);
    }

    private Rectangle bandRect() {
        int x = Math.min(bandStart.x, bandEnd.x);
        int y = Math.min(bandStart.y, bandEnd.y);
        return new Rectangle(x, y, Math.abs(bandStart.x - bandEnd.x), Math.abs(bandStart.y - bandEnd.y));
    }

    // ---- отрисовка поверх холста ----

    public void paintOverlay(Graphics2D g2) {
        if (!active) {
            return;
        }
        Screen cur = model.getCurrentScreen();
        CabinetGrid geo = cur == null ? null : canvas.gridGeometry(cur);
        if (cur == null || geo == null) {
            return;
        }
        java.awt.Stroke old = g2.getStroke();
        Rectangle band = bandStart != null ? bandRect() : null;
        boolean bandReal = band != null && band.width + band.height >= 4;
        int snapDx = moveStart == null ? 0 : (int) Math.round(Math.round(moveDx / geo.cellW()) * geo.cellW());
        int snapDy = moveStart == null ? 0 : (int) Math.round(Math.round(moveDy / geo.cellH()) * geo.cellH());
        for (CabinetInstance c : cur.getCabinets()) {
            Rectangle r = canvas.cabinetRect(cur, c, geo);
            if (c.isHidden()) {
                {
                    g2.setColor(new Color(150, 150, 150, 80));
                    g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f,
                            new float[]{3f, 3f}, 0f));
                    g2.drawRect(r.x + 1, r.y + 1, r.width - 3, r.height - 3);
                }
                continue;
            }
            boolean inBand = bandReal && r.intersects(band);
            if (selection.contains(c.getId()) || inBand) {
                g2.setColor(SEL_FILL);
                g2.fillRect(r.x, r.y, r.width, r.height);
                g2.setColor(SEL_LINE);
                g2.setStroke(new BasicStroke(2f));
                g2.drawRect(r.x + 1, r.y + 1, r.width - 3, r.height - 3);
                if (moveStart != null && selection.contains(c.getId())) {
                    g2.setColor(new Color(255, 190, 40, 130));
                    g2.setStroke(new BasicStroke(2f));
                    g2.drawRect(r.x + snapDx + 1, r.y + snapDy + 1, r.width - 3, r.height - 3);
                }
            }
            if (paintIds.contains(c.getId())) {
                g2.setColor(tool == Tool.ERASE ? ERASE_FILL : BRUSH_FILL);
                g2.fillRect(r.x, r.y, r.width, r.height);
            }
        }
        g2.setColor(ADD_FILL);
        for (Point cell : addCells) {
            g2.fill(geo.cell(cell.x, cell.y));
        }
        if (bandReal) {
            g2.setColor(SEL_LINE);
            g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{5f, 4f}, 0f));
            g2.drawRect(band.x, band.y, band.width, band.height);
        }
        g2.setStroke(old);
    }

    /** Для тестов. */
    public Set<String> selection() {
        return java.util.Collections.unmodifiableSet(selection);
    }
}
