package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.AppModel;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JSplitPane;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Облик «Рабочие столы» (ветка {@code avetb_visuals}): сверху вкладки столов, на каждом столе до трёх панелей, в каждой
 * свой этап. Панели этапов те же, что и в классическом облике: на столе они переезжают в панели оболочки (у компонента один
 * родитель).
 *
 * <p><b>Один этап в нескольких панелях.</b> Для «Питания» и «Сигнала» ({@link WorkspaceDesks#isPinnable}) можно открыть вторую
 * панель того же этапа: для неё создаётся новый экземпляр панели (экземпляры не удаляются, а переиспользуются при закрытии
 * панелей). Каждой из таких панелей закреплён свой экран ({@link StagePanel#setScreenOverride}), и один экран нельзя открыть
 * дважды в панелях одного этапа. Пока на столе одна панель этапа, она, как и раньше, следует за выбранным в модели экраном.</p>
 *
 * <p><b>Выбранный экран.</b> Действия панели меняют модель через выбранный в модели экран, поэтому клик в панель делает
 * выбранным её закреплённый экран, а выбор другого экрана в сфокусированной панели (список экранов в заголовке или
 * «Экран» внутри панели) перезакрепляет её. Отмена помнит экран каждой правки, поэтому такие переключения историю не стирают.
 * Перерисовка не требует отдельных событий: любая правка модели сначала записывается, потом оповещает все панели, и они
 * перечитывают свои экраны.</p>
 *
 * <p>Сфокусированная панель определяет «текущий этап» приложения (горячие клавиши цепочек, строка состояния): оболочка
 * сообщает о смене фокуса через {@code onFocusPanel}. Столы сохраняются в профиле через {@code persist}; закрепления экранов
 * хранятся только в сессии (экраны принадлежат проекту).</p>
 */
final class WorkspaceShell {

    private List<String> available;
    private final List<WorkspaceDesks.Desk> desks;
    private final Consumer<List<WorkspaceDesks.Desk>> persist;
    private final Consumer<StagePanel> onFocusPanel;
    private final Function<String, StagePanel> factory;
    private final AppModel model;

    /** Экземпляры панелей по этапам: первый — основной из окна, остальные создаются по требованию и переиспользуются. */
    private final Map<String, List<StagePanel>> pool = new HashMap<>();
    /** Закреплённый экран панели (id); нет записи — панель следует за выбранным в модели экраном. */
    private final Map<StagePanel, String> pins = new HashMap<>();

    private final JPanel root = new JPanel(new BorderLayout());
    private final JPanel tabBar = UiKit.wrappingRow(FlowLayout.LEFT, 4, 4);
    private final JPanel body = new JPanel(new BorderLayout());

    /** Move only the existing desk selector. The root still owns the live panes and focus listener. */
    JComponent navigationForGrid(boolean vertical) {
        root.remove(tabBar);
        if (vertical) tabBar.setLayout(new javax.swing.BoxLayout(tabBar, javax.swing.BoxLayout.Y_AXIS));
        return tabBar;
    }
    private final List<Pane> panes = new ArrayList<>();

    private int deskIndex;
    private int focus;
    private boolean building;
    private boolean syncing;

    WorkspaceShell(List<StagePanel> primary, List<String> available, List<WorkspaceDesks.Desk> desks,
                   Consumer<List<WorkspaceDesks.Desk>> persist, Consumer<StagePanel> onFocusPanel,
                   Function<String, StagePanel> factory, AppModel model) {
        this.available = available;
        this.desks = new ArrayList<>(desks);
        this.persist = persist;
        this.onFocusPanel = onFocusPanel;
        this.factory = factory;
        this.model = model;
        for (StagePanel p : primary) {
            pool.computeIfAbsent(p.stageId(), k -> new ArrayList<>()).add(p);
        }
        normalizeDesks();
        root.add(tabBar, BorderLayout.NORTH);
        root.add(body, BorderLayout.CENTER);
        tabBar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, borderColor()));

        // клик в любое место панели переводит на неё фокус (слушатель на детях панели ненадёжен: у них свои обработчики);
        // AWT-слушатель срабатывает раньше обработчиков самой панели, поэтому к её обработке выбранный экран уже верный
        Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            if (e.getID() == MouseEvent.MOUSE_PRESSED && e.getSource() instanceof Component c && root.isShowing()) {
                for (int i = 0; i < panes.size(); i++) {
                    if (SwingUtilities.isDescendingFrom(c, panes.get(i))) {
                        if (i != focus) {
                            focusPane(i);
                        }
                        return;
                    }
                }
            }
        }, AWTEvent.MOUSE_EVENT_MASK);
        if (model != null) {
            model.addListener(this::onModelChanged);
        }

        rebuildTabs();
        rebuildBody();
        notifyFocus();
    }

    JComponent view() {
        return root;
    }

    String focusedStage() {
        return panes.isEmpty() ? null : panes.get(focus).stage;
    }

    StagePanel focusedPanel() {
        return panes.isEmpty() ? null : panes.get(focus).panel;
    }

    int paneCount() {
        return panes.size();
    }

    /** Закреплённый экран панели с номером {@code pane} (id) или {@code null}, если панель следует за выбором. */
    String pinOf(int pane) {
        return pins.get(panes.get(pane).panel);
    }

    /** Переход на этап из меню/кнопок приложения: если этап уже на столе — фокус на него, иначе он занимает сфокусированную панель. */
    void showStage(String stage) {
        if (!available.contains(stage)) return;
        int at = indexOfStage(stage);
        if (at >= 0) {
            focusPane(at);
            return;
        }
        for (int d = 0; d < desks.size(); d++) {
            if (desks.get(d).stages().contains(stage) && available.contains(stage)) {
                selectDesk(d);
                focusPane(Math.max(0, indexOfStage(stage)));
                return;
            }
        }
        setPaneStage(focus, stage);
        focusPane(focus);
    }

    // ------------------------------------------------------------------

    /** Refilter the saved desks without saving a temporary module restriction into the profile. */
    void updateAvailable(List<StagePanel> primary, List<String> stages, List<WorkspaceDesks.Desk> configured) {
        if (available.equals(stages)) return;
        String name = desk().name();
        int oldIndex = deskIndex;
        String active = focusedStage();
        available = stages;
        for (StagePanel panel : primary) {
            pool.computeIfAbsent(panel.stageId(), k -> new ArrayList<>(List.of(panel)));
        }
        desks.clear();
        desks.addAll(configured);
        normalizeDesks();
        deskIndex = Math.min(oldIndex, desks.size() - 1);
        if (!name.equals(desk().name())) {
            for (int i = 0; i < desks.size(); i++) {
                if (name.equals(desks.get(i).name())) {
                    deskIndex = i;
                    break;
                }
            }
        }
        if (focus >= desk().stages().size() || !desk().stages().get(focus).equals(active)) {
            focus = Math.max(0, desk().stages().indexOf(active));
        }
        rebuildTabs();
        rebuildBody();
        notifyFocus();
    }

    private void normalizeDesks() {
        for (WorkspaceDesks.Desk d : desks) {
            d.stages().removeIf(s -> !available.contains(s));
        }
        desks.removeIf(d -> d.stages().isEmpty());
        if (desks.isEmpty()) {
            desks.add(new WorkspaceDesks.Desk(UiText.get("stageNavigation", "desk.screens"), List.of(available.get(0))));
        }
    }

    private WorkspaceDesks.Desk desk() {
        return desks.get(deskIndex);
    }

    private int indexOfStage(String stage) {
        for (int i = 0; i < panes.size(); i++) {
            if (panes.get(i).stage.equals(stage)) {
                return i;
            }
        }
        return -1;
    }

    private void selectDesk(int i) {
        deskIndex = i;
        focus = 0;
        rebuildTabs();
        rebuildBody();
        notifyFocus();
    }

    private void focusPane(int i) {
        focus = i;
        refreshFocusBorders();
        selectPinnedScreen(panes.get(i).panel);
        notifyFocus();
    }

    private void notifyFocus() {
        if (!panes.isEmpty()) {
            onFocusPanel.accept(panes.get(focus).panel);
        }
    }

    private void setPaneStage(int pane, String stage) {
        desk().stages().set(pane, stage);
        persist.accept(desks);
        rebuildBody();
    }

    // ---- экземпляры и закрепления экранов ----

    /** Экземпляр панели для {@code index}-го вхождения этапа на столе; {@code null}, если создать нельзя. */
    private StagePanel instance(String stage, int index) {
        List<StagePanel> list = pool.computeIfAbsent(stage, k -> new ArrayList<>());
        while (list.size() <= index) {
            StagePanel extra = factory != null ? factory.apply(stage) : null;
            if (extra == null) {
                return list.isEmpty() ? null : list.get(0);
            }
            list.add(extra);
        }
        return list.get(index);
    }

    private List<Screen> sceneScreens() {
        return model != null && model.getCurrentScene() != null ? model.getCurrentScene().getScreens() : List.of();
    }

    private Screen screenById(String id) {
        if (id == null) {
            return null;
        }
        for (Screen s : sceneScreens()) {
            if (s.getId().equals(id)) {
                return s;
            }
        }
        return null;
    }

    /** Можно ли добавить на стол ещё одну панель этапа: для «закрепляемых» этапов нужен свободный экран. */
    private boolean canAdd(String stage) {
        List<String> stages = desk().stages();
        if (WorkspaceDesks.conflict(stages, stage) != null) {
            return false;
        }
        if (WorkspaceDesks.isPinnable(stage) && stages.contains(stage)) {
            long same = stages.stream().filter(stage::equals).count();
            return same < sceneScreens().size();
        }
        return true;
    }

    /** Расставляет закрепления: у этапа с одной панелью закрепления нет, у нескольких каждой даётся свой экран. */
    private void assignPins() {
        Map<String, List<Pane>> byStage = new LinkedHashMap<>();
        for (Pane p : panes) {
            byStage.computeIfAbsent(p.stage, k -> new ArrayList<>()).add(p);
        }
        for (List<Pane> group : byStage.values()) {
            if (!group.get(0).panel.supportsScreenPin()) {
                continue;
            }
            if (group.size() == 1 || model == null) {
                pins.remove(group.get(0).panel);
                group.get(0).panel.setScreenOverride(null);
                continue;
            }
            Set<String> used = new HashSet<>();
            for (Pane p : group) {
                String pin = pins.get(p.panel);
                if (pin != null && screenById(pin) != null && used.add(pin)) {
                    continue;
                }
                pins.remove(p.panel);
            }
            Screen current = model.getCurrentScreen();
            for (Pane p : group) {
                if (pins.containsKey(p.panel)) {
                    continue;
                }
                Screen pick = null;
                if (current != null && !used.contains(current.getId())) {
                    pick = current;
                } else {
                    for (Screen s : sceneScreens()) {
                        if (!used.contains(s.getId())) {
                            pick = s;
                            break;
                        }
                    }
                }
                if (pick != null) {
                    pins.put(p.panel, pick.getId());
                    used.add(pick.getId());
                }
            }
            for (Pane p : group) {
                StagePanel panel = p.panel;
                panel.setScreenOverride(() -> screenById(pins.get(panel)));
            }
        }
    }

    /** Делает выбранным в модели экран панели (если у неё есть закрепление), чтобы правки шли в него. */
    private void selectPinnedScreen(StagePanel panel) {
        Screen s = screenById(pins.get(panel));
        if (s != null && model != null && s != model.getCurrentScreen()) {
            syncing = true;
            try {
                model.selectScreen(s);
            } finally {
                syncing = false;
            }
        }
    }

    /** Модель изменилась: выбор экрана в сфокусированной панели перезакрепляет её (без повтора экрана в этапе), списки обновляются. */
    private void onModelChanged() {
        if (syncing || building || panes.isEmpty()) {
            return;
        }
        Pane f = panes.get(Math.min(focus, panes.size() - 1));
        String pin = pins.get(f.panel);
        Screen cur = model.getCurrentScreen();
        if (pin != null && cur != null && !cur.getId().equals(pin)) {
            boolean taken = false;
            for (Pane p : panes) {
                if (p != f && p.stage.equals(f.stage) && cur.getId().equals(pins.get(p.panel))) {
                    taken = true;
                }
            }
            if (taken) {
                // этот экран уже открыт в другой панели того же этапа: возвращаем выбор
                SwingUtilities.invokeLater(() -> {
                    selectPinnedScreen(f.panel);
                    JOptionPane.showMessageDialog(root, UiText.get("stageNavigation", "desk.screenInUse", cur.getName(), StageSwitcher.displayName(f.stage)));
                });
                return;
            }
            pins.put(f.panel, cur.getId());
            f.panel.setScreenOverride(() -> screenById(pins.get(f.panel)));
        } else if (pin != null && screenById(pin) == null) {
            SwingUtilities.invokeLater(this::rebuildBody); // закреплённый экран удалён: перераздать закрепления
            return;
        }
        for (Pane p : panes) {
            p.refreshScreens();
        }
    }

    // ---- вкладки и панели ----

    private void rebuildTabs() {
        tabBar.removeAll();
        ButtonGroup group = new ButtonGroup();
        for (int i = 0; i < desks.size(); i++) {
            int idx = i;
            JToggleButton b = new JToggleButton(desks.get(i).name(), i == deskIndex);
            b.putClientProperty("JButton.buttonType", "tab"); // вкладка с подчёркиванием акцентом (FlatLaf)
            b.setFocusable(false);
            b.addActionListener(e -> selectDesk(idx));
            b.setComponentPopupMenu(deskMenu(idx));
            group.add(b);
            tabBar.add(b);
        }
        JButton addDesk = new JButton(UiText.get("stageNavigation", "desk.add"), ShellIcons.of("plus", 14));
        addDesk.putClientProperty("JButton.buttonType", "toolBarButton");
        addDesk.setToolTipText(UiText.get("stageNavigation", "desk.cloneTip"));
        addDesk.setFocusable(false);
        addDesk.addActionListener(e -> {
            desks.add(new WorkspaceDesks.Desk(UiText.get("stageNavigation", "desk.newName", (desks.size() + 1)), desk().stages()));
            persist.accept(desks);
            selectDesk(desks.size() - 1);
        });
        tabBar.add(addDesk);
        tabBar.revalidate();
        tabBar.repaint();
    }

    private JPopupMenu deskMenu(int idx) {
        JPopupMenu m = new JPopupMenu();
        JMenuItem rename = new JMenuItem(UiText.get("stageNavigation", "desk.rename"));
        rename.addActionListener(e -> {
            String name = JOptionPane.showInputDialog(root, UiText.get("stageNavigation", "desk.name"), desks.get(idx).name());
            if (name != null && !name.isBlank()) {
                desks.get(idx).rename(name.trim());
                persist.accept(desks);
                rebuildTabs();
            }
        });
        JMenuItem delete = new JMenuItem(UiText.get("stageNavigation", "desk.delete"));
        delete.setEnabled(desks.size() > 1);
        delete.addActionListener(e -> {
            desks.remove(idx);
            persist.accept(desks);
            selectDesk(Math.min(deskIndex, desks.size() - 1));
        });
        m.add(rename);
        m.add(delete);
        return m;
    }

    private void addPane() {
        if (desk().stages().size() >= WorkspaceDesks.MAX_PANES) {
            JOptionPane.showMessageDialog(root, UiText.get("stageNavigation", "desk.limit", WorkspaceDesks.MAX_PANES));
            return;
        }
        // сначала новый этап, затем второй экземпляр закрепляемого этапа с ещё не открытым экраном
        for (String s : available) {
            if (!desk().stages().contains(s) && canAdd(s)) {
                addStage(s);
                return;
            }
        }
        for (String s : available) {
            if (WorkspaceDesks.isPinnable(s) && desk().stages().contains(s) && canAdd(s)) {
                addStage(s);
                return;
            }
        }
        JOptionPane.showMessageDialog(root, UiText.get("stageNavigation", "desk.noStages"));
    }

    private void addStage(String stage) {
        desk().stages().add(stage);
        persist.accept(desks);
        rebuildBody();
        focusPane(panes.size() - 1);
    }

    private void closePane(int i) {
        if (desk().stages().size() <= 1) {
            return;
        }
        desk().stages().remove(i);
        persist.accept(desks);
        focus = Math.min(focus, desk().stages().size() - 1);
        rebuildBody();
        notifyFocus();
    }

    private void changeStage(int pane, String stage) {
        if (building || stage.equals(panes.get(pane).stage)) {
            return;
        }
        List<String> others = new ArrayList<>(desk().stages());
        others.remove(pane);
        int dup = others.indexOf(stage);
        if (dup >= 0 && !WorkspaceDesks.isPinnable(stage)) {
            // этап уже в другой панели: панели меняются этапами
            int other = dup >= pane ? dup + 1 : dup;
            String mine = desk().stages().get(pane);
            desk().stages().set(other, mine);
            desk().stages().set(pane, stage);
            persist.accept(desks);
            rebuildBody();
            focusPane(pane);
            return;
        }
        if (dup >= 0 && others.stream().filter(stage::equals).count() >= sceneScreens().size()) {
            JOptionPane.showMessageDialog(root, UiText.get("stageNavigation", "desk.noScreens", StageSwitcher.displayName(stage)));
            rebuildBody();
            return;
        }
        String why = WorkspaceDesks.conflict(others, stage);
        if (why != null) {
            JOptionPane.showMessageDialog(root, why);
            rebuildBody();
            return;
        }
        setPaneStage(pane, stage);
        focusPane(pane);
    }

    private void rebuildBody() {
        building = true;
        body.removeAll();
        panes.clear();
        Map<String, Integer> seen = new HashMap<>();
        for (String s : desk().stages()) {
            int k = seen.merge(s, 1, Integer::sum) - 1;
            StagePanel p = instance(s, k);
            if (p != null) {
                Pane pane = new Pane(s, p);
                p.component().putClientProperty(ThemeElementCatalog.STAGE_INSTANCE, k);
                pane.putClientProperty(ThemeElementCatalog.ROLE, "pane." + s + "." + k);
                panes.add(pane);
            }
        }
        if (panes.isEmpty()) {
            building = false;
            return;
        }
        if (focus >= panes.size()) {
            focus = 0;
        }
        assignPins();
        for (Pane p : panes) {
            p.build();
            // панель можно сузить почти до нуля: JSplitPane не даёт двигать разделитель глубже минимального размера содержимого
            p.setMinimumSize(new java.awt.Dimension(1, 1));
        }
        JComponent layout = panes.get(panes.size() - 1);
        for (int i = panes.size() - 2; i >= 0; i--) {
            JSplitPane sp = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, panes.get(i), layout);
            sp.setResizeWeight(1.0 / (panes.size() - i));
            sp.setDividerSize(7);
            sp.setBorder(null);
            sp.setContinuousLayout(true);
            sp.setMinimumSize(new java.awt.Dimension(1, 1));
            layout = sp;
        }
        body.add(layout, BorderLayout.CENTER);
        if (panes.size() < WorkspaceDesks.MAX_PANES) {
            body.add(addPaneButton(), BorderLayout.EAST); // «Панель» сбоку: понятно, что добавляется именно панель
        }
        refreshFocusBorders();
        body.revalidate();
        body.repaint();
        building = false;
    }

    private JComponent addPaneButton() {
        JButton b = new JButton(UiText.get("stageNavigation", "desk.panel"), ShellIcons.of("plus", 20));
        b.setVerticalTextPosition(JButton.BOTTOM);
        b.setHorizontalTextPosition(JButton.CENTER);
        b.setIconTextGap(6);
        b.setFocusable(false);
        b.setContentAreaFilled(false);
        b.setBorder(new DashedBorder(borderColor()));
        b.setToolTipText(UiText.get("stageNavigation", "desk.panelTip"));
        b.addActionListener(e -> addPane());
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setOpaque(false);
        wrap.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 0));
        wrap.setPreferredSize(new java.awt.Dimension(80, 10));
        wrap.add(b, BorderLayout.CENTER);
        return wrap;
    }

    /** Пунктирная скруглённая рамка кнопки добавления панели. */
    private static final class DashedBorder extends javax.swing.border.AbstractBorder {
        private final Color color;

        DashedBorder(Color color) {
            this.color = color;
        }

        @Override
        public void paintBorder(Component c, java.awt.Graphics g, int x, int y, int w, int h) {
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.setStroke(new java.awt.BasicStroke(1f, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_MITER, 10f,
                    new float[] {4f, 3f}, 0f));
            g2.drawRoundRect(x, y, w - 1, h - 1, 8, 8);
            g2.dispose();
        }

        @Override
        public java.awt.Insets getBorderInsets(Component c) {
            return new java.awt.Insets(4, 4, 4, 4);
        }
    }

    private void refreshFocusBorders() {
        for (int i = 0; i < panes.size(); i++) {
            panes.get(i).setFocused(i == focus);
        }
    }

    private static Color borderColor() {
        Color c = UIManager.getColor("Component.borderColor");
        return c != null ? c : Color.GRAY;
    }

    private static Color accent() {
        Color c = UIManager.getColor("Component.accentColor");
        return c != null ? c : new Color(0x2F6FED);
    }

    /** Панель стола: заголовок (этап, экран для закреплённых панелей, закрыть) и сама панель этапа. */
    private final class Pane extends JPanel {
        private final String stage;
        private final StagePanel panel;
        private final JComboBox<String> screenCombo = new JComboBox<>();
        private boolean fillingScreens;

        Pane(String stage, StagePanel panel) {
            super(new BorderLayout());
            this.stage = stage;
            this.panel = panel;
        }

        /** Панель можно сузить: без этого минимальный размер этапа не давал двигать разделитель между панелями. */
        @Override
        public java.awt.Dimension getMinimumSize() {
            return new java.awt.Dimension(180, 120);
        }

        void build() {
            JComboBox<String> combo = new JComboBox<>(available.toArray(new String[0]));
            combo.setRenderer(new javax.swing.DefaultListCellRenderer() {
                @Override
                public java.awt.Component getListCellRendererComponent(javax.swing.JList<?> list, Object value,
                        int index, boolean selected, boolean focused) {
                    super.getListCellRendererComponent(list, value, index, selected, focused);
                    if (value instanceof String id) setText(StageSwitcher.displayName(id));
                    return this;
                }
            });
            combo.setSelectedItem(stage);
            combo.setFocusable(false);
            combo.addActionListener(e -> {
                int idx = panes.indexOf(this);
                if (idx >= 0 && combo.getSelectedItem() != null) {
                    changeStage(idx, (String) combo.getSelectedItem());
                }
            });
            combo.putClientProperty("JComponent.roundRect", false);
            combo.putClientProperty("FlatLaf.style", "borderWidth:0; focusWidth:0; background:#"
                    + String.format("%06x", Palette.PANEL.getRGB() & 0xFFFFFF) + "; font:bold");
            JButton close = new JButton(ShellIcons.of("x", 14));
            close.putClientProperty("JButton.buttonType", "toolBarButton");
            close.setToolTipText(UiText.get("stageNavigation", "desk.closePanel"));
            close.setFocusable(false);
            close.setEnabled(desk().stages().size() > 1);
            close.addActionListener(e -> closePane(panes.indexOf(this)));
            screenCombo.setFocusable(false);
            screenCombo.setToolTipText(UiText.get("stageNavigation", "desk.screenTip"));
            screenCombo.addActionListener(e -> {
                if (fillingScreens || screenCombo.getSelectedItem() == null) {
                    return;
                }
                String name = (String) screenCombo.getSelectedItem();
                for (Screen s : sceneScreens()) {
                    if (s.getName().equals(name) && !takenByOther(s.getId())) {
                        pins.put(panel, s.getId());
                        panel.setScreenOverride(() -> screenById(pins.get(panel)));
                        focusPane(panes.indexOf(this));
                        break;
                    }
                }
            });
            JPanel left = UiKit.wrappingRow(FlowLayout.LEFT, 6, 0);
            left.setOpaque(false);
            left.add(combo);
            left.add(screenCombo);
            JPanel header = new JPanel(new BorderLayout(6, 0));
            header.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, borderColor()),
                    BorderFactory.createEmptyBorder(3, 6, 3, 4)));
            header.add(left, BorderLayout.CENTER);
            header.add(close, BorderLayout.EAST);
            add(header, BorderLayout.NORTH);
            // A desk can be narrower than a single control plus its inspector.
            // Give the stage a scrollable surface once further wrapping cannot help.
            JPanel surface = new JPanel(new BorderLayout()) {
                @Override public java.awt.Dimension getPreferredSize() {
                    var minimum = panel.component().getMinimumSize();
                    int width = switch (stage) {
                        case StageSwitcher.SCENE_3D -> 600;
                        case StageSwitcher.VISUALIZATION -> 380;
                        default -> minimum.width;
                    };
                    return new java.awt.Dimension(width, Math.max(160, minimum.height));
                }
            };
            surface.add(panel.component());
            var scroll = new javax.swing.JScrollPane(surface);
            scroll.setBorder(null);
            scroll.getHorizontalScrollBar().setUnitIncrement(20);
            scroll.getVerticalScrollBar().setUnitIncrement(20);
            add(scroll, BorderLayout.CENTER);
            refreshScreens();
        }

        private boolean takenByOther(String screenId) {
            for (Pane p : panes) {
                if (p != this && p.stage.equals(stage) && screenId.equals(pins.get(p.panel))) {
                    return true;
                }
            }
            return false;
        }

        /** Список экранов в заголовке: только у закреплённой панели, без экранов других панелей этого этапа. */
        void refreshScreens() {
            String pin = pins.get(panel);
            screenCombo.setVisible(pin != null);
            if (pin == null) {
                return;
            }
            fillingScreens = true;
            screenCombo.removeAllItems();
            for (Screen s : sceneScreens()) {
                if (!takenByOther(s.getId())) {
                    screenCombo.addItem(s.getName());
                }
            }
            Screen mine = screenById(pin);
            if (mine != null) {
                screenCombo.setSelectedItem(mine.getName());
            }
            fillingScreens = false;
        }

        void setFocused(boolean f) {
            setBorder(new RoundedLineBorder(f ? accent() : borderColor(), 8));
        }
    }

    /** Рамка в 1 пиксель со скруглёнными углами: у сфокусированной панели цвет акцента. */
    private static final class RoundedLineBorder extends javax.swing.border.AbstractBorder {
        private final Color color;
        private final int arc;

        RoundedLineBorder(Color color, int arc) {
            this.color = color;
            this.arc = arc;
        }

        @Override
        public void paintBorder(Component c, java.awt.Graphics g, int x, int y, int w, int h) {
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.drawRoundRect(x, y, w - 1, h - 1, arc, arc);
            g2.dispose();
        }

        @Override
        public java.awt.Insets getBorderInsets(Component c) {
            return new java.awt.Insets(1, 1, 1, 1);
        }
    }
}
