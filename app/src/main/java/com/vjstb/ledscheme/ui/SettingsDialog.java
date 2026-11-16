package com.vjstb.ledscheme.ui;

import com.formdev.flatlaf.FlatClientProperties;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Единое окно «Настройки» (ветка {@code dev_settings}, {@code docs/dev-settings/PLAN.md}): вместо двух окон «Предпочтения»
 * и «Цвета и профили» и матрицы «настройка × этап» — слева список разделов, сверху поиск по всем настройкам, справа
 * настройки выбранного раздела по одной на строку: подпись и серая подсказка слева, элемент справа.
 *
 * <p>Сигнал и Питание не матрицей: одинаковые по смыслу настройки лежат в разделе «Коммутация гнёзд» с переключателем
 * «Сигнал | Питание» над ним. Раздел «Внешний вид» (профили, стиль, шрифт, цвета, оформление схемы) показывает прежнее
 * содержимое окна «Цвета и профили» целиком ({@link PersonalizationDialog#appearanceContent()}): переделывать его в
 * строки — следующий шаг плана.</p>
 *
 * <p>Сами элементы управления не дублируются: окно забирает готовые из {@link PreferencesDialog} и
 * {@link PersonalizationDialog}, созданных во «встроенном» режиме (они не показываются), поэтому слушатели, проверки и
 * обновление при смене профиля остаются теми же, а значения профилей и ключи настроек не меняются. Разделы модулей
 * скрываются через {@link Modules#isEnabled}.</p>
 */
public class SettingsDialog extends JDialog {

    private static SettingsDialog instance;

    /** Окно в единственном экземпляре: открывает его меню и кнопки «логотип маски» и т.п.; {@code sectionId} — какой
     *  раздел показать ({@code null} — оставить текущий). */
    public static void open(Window owner, SettingsManager settings, String sectionId) {
        if (instance == null || !instance.isDisplayable()) {
            instance = new SettingsDialog(owner, settings);
        }
        if (sectionId != null) {
            instance.showSection(sectionId);
        }
        instance.setVisible(true);
        instance.toFront();
    }

    /** Открывает окно с уже введённым запросом поиска (палитра команд: «Искать в настройках»). */
    public static void openSearch(Window owner, SettingsManager settings, String query) {
        open(owner, settings, null);
        instance.search(query);
    }

    // ---- разделы ----
    public static final String GENERAL = "general";
    public static final String SCHEME = "scheme";
    public static final String WIRING = "wiring";
    public static final String MODULAR = "modular";
    public static final String EXPORT = "export";
    public static final String SERVER = "server";
    public static final String LOOK = "look";

    private record Section(String id, String title, String module) {
    }

    private enum Kind { PLAIN, PAIR, POWER_ONLY }

    /** Одна настройка: {@code a} — элемент (у пары — сигнала), {@code b} — элемент питания. */
    private record Row(String section, String label, String hint, String keywords, Kind kind,
                       JComponent a, JComponent b, String module) {
        String haystack(String sectionTitle) {
            return (label + " " + hint + " " + keywords + " " + sectionTitle).toLowerCase(Locale.ROOT);
        }
    }

    /** Слова, по которым находится раздел «Внешний вид»: его содержимое — прежнее окно целиком, поштучно не ищется. */
    private static final String LOOK_KEYWORDS = "облик интерфейс маршрут рабочие столы профиль профили тема стиль шрифт масштаб цвета цвет палитра фаза акцент"
            + " оформление схемы отрисовка прокрутка палитра кабинетов внешний вид";

    private final SettingsManager settings;
    private final PreferencesDialog prefs;
    private final PersonalizationDialog look;
    private final List<Section> sections = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();

    private final JTextField searchField = new JTextField();
    private final JList<Section> nav = new JList<>();
    private final javax.swing.DefaultListModel<Section> navModel = new javax.swing.DefaultListModel<>();
    private final ScrollPanel content = new ScrollPanel();
    private final JScrollPane contentScroll = new JScrollPane(content);
    private final JLabel footer = new JLabel();
    private final JToggleButton signalBtn = new JToggleButton("Сигнал", true);
    private final JToggleButton powerBtn = new JToggleButton("Питание");

    private boolean powerMode;
    private String currentSection = GENERAL;
    private boolean updatingNav;

    public SettingsDialog(Window owner, SettingsManager settings) {
        super(owner, "Настройки", ModalityType.MODELESS);
        this.settings = settings;
        this.prefs = new PreferencesDialog(owner, settings, true);
        this.look = new PersonalizationDialog(owner, settings, true);

        registerSections();
        registerRows();

        // ---- шапка: поиск ----
        searchField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Поиск по всем настройкам");
        searchField.putClientProperty(FlatClientProperties.TEXT_FIELD_SHOW_CLEAR_BUTTON, true);
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                rebuildContent();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                rebuildContent();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                rebuildContent();
            }
        });
        JPanel head = new JPanel(new BorderLayout(10, 0));
        head.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        JLabel title = new JLabel("Настройки");
        title.setFont(title.getFont().deriveFont(Font.BOLD, title.getFont().getSize2D() + 3f));
        head.add(title, BorderLayout.WEST);
        searchField.setPreferredSize(new Dimension(340, 28));
        JPanel searchHost = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        searchHost.setOpaque(false);
        searchHost.add(searchField);
        head.add(searchHost, BorderLayout.CENTER);

        // ---- слева: разделы ----
        nav.setModel(navModel);
        nav.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        nav.setFixedCellHeight(30);
        nav.setCellRenderer(new NavRenderer());
        nav.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !updatingNav && nav.getSelectedValue() != null) {
                currentSection = nav.getSelectedValue().id();
                if (!searchField.getText().isEmpty()) {
                    searchField.setText("");
                } else {
                    rebuildContent();
                }
            }
        });
        JScrollPane navScroll = new JScrollPane(nav);
        navScroll.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, borderColor()));
        navScroll.setPreferredSize(new Dimension(210, 100));

        // ---- переключатель «Сигнал | Питание» ----
        ButtonGroup modeGroup = new ButtonGroup();
        modeGroup.add(signalBtn);
        modeGroup.add(powerBtn);
        signalBtn.addActionListener(e -> setPowerMode(false));
        powerBtn.addActionListener(e -> setPowerMode(true));

        contentScroll.setBorder(BorderFactory.createEmptyBorder());
        contentScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        contentScroll.getVerticalScrollBar().setUnitIncrement(16);

        // ---- подвал ----
        footer.setForeground(UIManager.getColor("Label.disabledForeground"));
        JButton close = new JButton("Готово");
        close.addActionListener(e -> setVisible(false));
        JPanel foot = new JPanel(new BorderLayout());
        foot.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, borderColor()),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)));
        foot.add(footer, BorderLayout.CENTER);
        foot.add(close, BorderLayout.EAST);

        JPanel root = new JPanel(new BorderLayout());
        root.add(head, BorderLayout.NORTH);
        root.add(navScroll, BorderLayout.WEST);
        root.add(contentScroll, BorderLayout.CENTER);
        root.add(foot, BorderLayout.SOUTH);
        setContentPane(root);

        // Esc закрывает окно, Ctrl+F ведёт в поиск
        getRootPane().registerKeyboardAction(e -> setVisible(false), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e -> {
            searchField.requestFocusInWindow();
            searchField.selectAll();
        }, KeyStroke.getKeyStroke(KeyEvent.VK_F, java.awt.event.InputEvent.CTRL_DOWN_MASK),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        settings.addListener(() -> SwingUtilities.invokeLater(this::updateFooter));
        updateFooter();
        refillNav();
        setMinimumSize(new Dimension(780, 520));
        setSize(940, 660);
        setLocationRelativeTo(owner);
        rebuildContent();
    }

    // ==================================================================
    //  Состав разделов и настроек
    // ==================================================================

    private void registerSections() {
        sections.add(new Section(GENERAL, "Общее", null));
        sections.add(new Section(SCHEME, "Схема", null));
        sections.add(new Section(WIRING, "Коммутация гнёзд", null));
        sections.add(new Section(MODULAR, "Модульные экраны", Modules.RECEIVERS));
        sections.add(new Section(EXPORT, "Экспорт и файлы", null));
        sections.add(new Section(SERVER, "Сервер", null));
        sections.add(new Section(LOOK, "Внешний вид", null));
    }

    private void plain(String section, String label, String hint, String keywords, JComponent ctl, String module) {
        rows.add(new Row(section, label, hint, keywords, Kind.PLAIN, ctl, null, module));
    }

    private void pair(String label, String hint, String keywords, JComponent signal, JComponent power) {
        rows.add(new Row(WIRING, label, hint, keywords, Kind.PAIR, signal, power, null));
    }

    private void registerRows() {
        // ---- Общее ----
        plain(GENERAL, "Мини-превью сцены", "Уменьшенная схема всех экранов в углу холста (Питание, Сигнал)",
                "виджет превью обзор", prefs.previewWidgetCheck, null);
        plain(GENERAL, "Прилипание к центру холста", "В «Генерации масок» при перетаскивании экрана с Shift",
                "snap привязка маски центр", prefs.canvasSnapToCenterCheck, null);
        plain(GENERAL, "Прилипание: порог, px", "С какого расстояния Shift-перетаскивание начинает притягивать",
                "snap привязка расстояние", prefs.snapThresholdSpinner, null);
        plain(GENERAL, "Прилипание: сила, %", "100% прилипает точно, меньше — тянется лишь частично",
                "snap привязка жёсткость", prefs.snapStrengthSpinner, null);
        plain(GENERAL, "Защита от ошибок коммутации", "Нельзя соединить вход со входом и выход с выходом",
                "защита от дурака вход выход линия", prefs.foolProofWiringCheck, null);
        plain(GENERAL, "Гизмо в 3D-сцене", "Стрелки и кольцо поворота у выбранных экранов",
                "3d сцена стрелки поворот перемещение", prefs.stageVizGizmoCheck, Modules.SCENE_3D);

        // ---- Схема ----
        plain(SCHEME, "Узел экрана как схема расключения", "Блок экрана на общей схеме рисует расключение кабинетов",
                "общая схема узел миниатюра", prefs.schemaScreensAsWiringCheck, null);
        plain(SCHEME, "Мостики на пересечениях", "Как рисуется обход, когда две линии связи пересекаются",
                "дуга перекрестье линии пересечение", prefs.wireHopStyleCombo, null);
        plain(SCHEME, "Отступ связей от блоков, px", "Прямой отрезок у блока до первого поворота линии",
                "маршрут ус отступ", prefs.schemaRouteStubSpinner, null);
        plain(SCHEME, "Отступ подписей, px", "Расстояние подписи от края блока или гнезда",
                "текст поля подпись", prefs.schemaLabelPaddingSpinner, null);

        // ---- Коммутация гнёзд: одинаковые для сигнала и питания ----
        pair("Линия цепляется за разъём", "Конец линии стоит на гнезде, а не на блоке целиком",
                "гнездо разъём порт привязка", prefs.signalSocketWiringCheck, prefs.powerSocketWiringCheck);
        pair("Ориентация блоков по умолчанию", "Как блоки ставятся на новой схеме, поворот отдельного блока Ctrl+R",
                "поворот горизонтально вертикально сверху снизу", prefs.signalOrientationCombo, prefs.powerOrientationCombo);
        pair("Незанятые группы гнёзд", "Сворачивать ли группы разъёмов, к которым не подведены связи",
                "группа свернуть развернуть", prefs.signalGroupDisplayCombo, prefs.powerGroupDisplayCombo);
        pair("Вход связей в блоки экранов", "С какой стороны линия подходит к блоку экрана в режиме «Авто под 90°»",
                "сторона вход грань снизу", prefs.signalScreenEntryCombo, prefs.powerScreenEntryCombo);
        pair("Вводные кабинеты как гнёзда", "Вводной кабинет цепочки становится гнездом подключения",
                "цепочка ввод кабинет", prefs.signalChainEndpointSocketsCheck, prefs.powerChainEndpointSocketsCheck);
        pair("Автозаполнение схемы", "При переходе на общую схему добавлять уже расключённые экраны",
                "авто заполнить контроллеры щиты", prefs.signalSchemaAutoPopulateCheck, prefs.powerSchemaAutoPopulateCheck);
        pair("Статистика сцены", "Блок с итогами по всей сцене под статистикой экрана",
                "итоги суммарно", prefs.signalSceneStatsCheck, prefs.powerSceneStatsCheck);
        rows.add(new Row(WIRING, "Контроль нагрузки", "Предупреждать о перегрузе силовых цепочек и щитов", "перегруз ампер",
                Kind.POWER_ONLY, prefs.loadTrackingCheck, null, null));
        rows.add(new Row(WIRING, "Кольца нагрузки в экспорте", "Рисовать индикатор загрузки на выгруженной силовой схеме",
                "экспорт pdf png индикатор", Kind.POWER_ONLY, prefs.exportLoadRingsCheck, null, null));
        rows.add(new Row(WIRING, "Мощность в киловаттах", "Показывать кВт вместо Вт во всём приложении",
                "единицы квт ватт", Kind.POWER_ONLY, prefs.powerUnitKwCheck, null, null));

        // ---- Модульные экраны ----
        plain(MODULAR, "Обозначение номера модуля", "Шаблон подписи: {n} — номер выхода, {card} — имя карты",
                "приёмная карта шаблон j1", prefs.moduleNumberFormatCombo, Modules.RECEIVERS);
        plain(MODULAR, "Нумерация приёмных карт", "Порядок имён К1…КN; так же нумеруются блоки питания",
                "приёмная карта порядок угол", prefs.receiverCardNumberingCombo, Modules.RECEIVERS);

        // ---- Экспорт и файлы ----
        plain(EXPORT, "Папка экспорта", "Куда по умолчанию сохраняются схемы, маски и пресеты",
                "каталог папка путь", prefs.exportRow, null);
        plain(EXPORT, "Логотип для масок", "Картинка, которая кладётся на маски, где включено «Лого»",
                "лого изображение", prefs.logoRow, null);

        // ---- Сервер ----
        prefs.syncServerUrlField.setColumns(22);
        plain(SERVER, "Адрес сервера", "Только если обычное подключение не проходит; пусто — адрес по умолчанию",
                "синхронизация url библиотека облако", prefs.syncServerUrlField, null);
    }

    // ==================================================================
    //  Построение правой части
    // ==================================================================

    private boolean sectionVisible(Section s) {
        return s.module() == null || Modules.isEnabled(s.module());
    }

    private boolean rowVisible(Row r) {
        if (r.module() != null && !Modules.isEnabled(r.module())) {
            return false;
        }
        return r.kind() != Kind.POWER_ONLY || powerMode;
    }

    private Section sectionById(String id) {
        for (Section s : sections) {
            if (s.id().equals(id)) {
                return s;
            }
        }
        return sections.get(0);
    }

    private int countFor(Section s) {
        if (LOOK.equals(s.id())) {
            return 0;
        }
        int n = 0;
        for (Row r : rows) {
            if (r.section().equals(s.id()) && rowVisible(r)) {
                n++;
            }
        }
        return n;
    }

    private void refillNav() {
        updatingNav = true;
        navModel.clear();
        Section selected = null;
        for (Section s : sections) {
            if (sectionVisible(s)) {
                navModel.addElement(s);
                if (s.id().equals(currentSection)) {
                    selected = s;
                }
            }
        }
        if (selected == null) {
            selected = navModel.get(0);
            currentSection = selected.id();
        }
        nav.setSelectedValue(selected, true);
        updatingNav = false;
        nav.repaint();
    }

    private void rebuildContent() {
        content.removeAll();
        String q = searchField.getText().trim();
        if (!q.isEmpty()) {
            buildSearchResults(q);
        } else {
            buildSection(sectionById(currentSection));
        }
        content.add(Box.createVerticalGlue());
        content.revalidate();
        content.repaint();
        SwingUtilities.invokeLater(() -> contentScroll.getVerticalScrollBar().setValue(0));
        updatingNav = true;
        nav.repaint();
        updatingNav = false;
    }

    private void buildSection(Section s) {
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.setBorder(BorderFactory.createEmptyBorder(14, 20, 6, 20));
        head.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel t = new JLabel(s.title());
        t.setFont(t.getFont().deriveFont(Font.BOLD, t.getFont().getSize2D() + 3f));
        head.add(t, BorderLayout.WEST);
        if (WIRING.equals(s.id())) {
            head.add(modeSwitch(), BorderLayout.EAST);
        }
        content.add(head);
        if (WIRING.equals(s.id())) {
            content.add(note("Те же настройки для сигнала и питания. Переключатель справа выбирает, какую схему вы"
                    + " настраиваете."));
        }
        if (LOOK.equals(s.id())) {
            content.add(shellRow());
            JComponent appearance = look.appearanceContent();
            appearance.setAlignmentX(Component.LEFT_ALIGNMENT);
            content.add(appearance);
            return;
        }
        for (Row r : rows) {
            if (r.section().equals(s.id()) && rowVisible(r)) {
                content.add(rowPanel(r, false));
            }
        }
    }

    private void buildSearchResults(String q) {
        boolean any = false;
        for (Section s : sections) {
            if (!sectionVisible(s) || LOOK.equals(s.id())) {
                continue;
            }
            boolean headerAdded = false;
            for (Row r : rows) {
                if (!r.section().equals(s.id()) || !rowVisible(r) || !matches(r.haystack(s.title()), q)) {
                    continue;
                }
                if (!headerAdded) {
                    content.add(sectionLabel(s.title()));
                    headerAdded = true;
                }
                content.add(rowPanel(r, true));
                any = true;
            }
        }
        if (matches(LOOK_KEYWORDS, q)) {
            content.add(sectionLabel("Внешний вид"));
            JButton open = new JButton("Открыть раздел «Внешний вид»");
            open.addActionListener(e -> showSection(LOOK));
            JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 20, 8));
            p.setOpaque(false);
            p.setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(open);
            p.add(new JLabel("Профили, стиль оформления, шрифт, масштаб, цвета, оформление схемы, палитра кабинетов"));
            content.add(p);
            any = true;
        }
        if (!any) {
            JLabel none = new JLabel("Ничего не найдено по запросу «" + q + "»");
            none.setForeground(UIManager.getColor("Label.disabledForeground"));
            none.setBorder(BorderFactory.createEmptyBorder(24, 20, 0, 20));
            none.setAlignmentX(Component.LEFT_ALIGNMENT);
            content.add(none);
        }
    }

    private JComponent modeSwitch() {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        p.setOpaque(false);
        signalBtn.setSelected(!powerMode);
        powerBtn.setSelected(powerMode);
        p.add(signalBtn);
        p.add(powerBtn);
        return p;
    }

    private JComponent note(String text) {
        JLabel l = new JLabel("<html><body style='width:640px'>" + text + "</body></html>");
        l.setForeground(UIManager.getColor("Label.disabledForeground"));
        l.setBorder(BorderFactory.createEmptyBorder(0, 20, 6, 20));
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    private JComponent sectionLabel(String text) {
        JLabel l = new JLabel(text.toUpperCase(Locale.ROOT));
        l.setFont(l.getFont().deriveFont(Font.BOLD, l.getFont().getSize2D() - 1f));
        l.setForeground(UIManager.getColor("Label.disabledForeground"));
        l.setBorder(BorderFactory.createEmptyBorder(16, 20, 4, 20));
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    /** Строка настройки: подпись и серая подсказка слева, элемент справа. */
    private JComponent rowPanel(Row r, boolean tagMode) {
        JPanel row = new JPanel(new BorderLayout(16, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, borderColor()),
                BorderFactory.createEmptyBorder(9, 20, 9, 20)));

        String modeTag = tagMode && r.kind() != Kind.PLAIN ? "  ·  " + (powerMode ? "Питание" : "Сигнал") : "";
        JLabel name = new JLabel(r.label() + modeTag);
        name.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel hint = new JLabel("<html><body style='width:400px'>" + r.hint() + "</body></html>");
        hint.setFont(hint.getFont().deriveFont(hint.getFont().getSize2D() - 1f));
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        hint.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(name);
        text.add(hint);
        row.add(text, BorderLayout.CENTER);

        JComponent ctl = controlOf(r);
        if (ctl.getPreferredSize().width > 360) {
            // Широкий элемент (кнопки + длинный путь): справа он съедал всю ширину, и название с подсказкой схлопывались
            // в нитку («артефакт» у строки «Папка экспорта»). Такой элемент идёт ПОД текстом строки.
            JPanel below = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            below.setOpaque(false);
            below.setAlignmentX(Component.LEFT_ALIGNMENT);
            below.add(ctl);
            text.add(javax.swing.Box.createVerticalStrut(6));
            text.add(below);
        } else {
            JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
            right.setOpaque(false);
            right.add(ctl);
            row.add(right, BorderLayout.EAST);
        }
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        return row;
    }

    /** «Облик интерфейса»: классический, «Маршрут» или «Рабочие столы» (ветка avetb_visuals); применяется при запуске. */
    private JComponent shellRow() {
        javax.swing.JComboBox<UiShellKind> combo = new javax.swing.JComboBox<>(UiShellKind.values());
        UiShellKind cur = UiShellKind.byId(settings.activeProfile().getUiShell());
        combo.setSelectedItem(cur);
        combo.addActionListener(e -> {
            UiShellKind k = (UiShellKind) combo.getSelectedItem();
            if (k != null && !k.id().equals(settings.activeProfile().getUiShell())) {
                settings.setUiShell(k.id());
                UiKit.promptRestartRequired(this, "Облик «" + k.title() + "» будет применён при следующем запуске.");
            }
        });
        Row r = new Row(LOOK, "Облик интерфейса", "Как расположены этапы и панели: классический, «Маршрут» (шаги слева) или"
                + " «Рабочие столы» (несколько этапов рядом)", "облик интерфейс маршрут столы вкладки", Kind.PLAIN, combo,
                null, null);
        return rowPanel(r, false);
    }

    private JComponent controlOf(Row r) {
        return r.kind() == Kind.PAIR && powerMode ? r.b() : r.a();
    }

    // ==================================================================
    //  Состояние и доступ для тестов
    // ==================================================================

    private void setPowerMode(boolean power) {
        if (powerMode == power) {
            return;
        }
        powerMode = power;
        refillNav();
        rebuildContent();
    }

    /** Показывает раздел по id (очищает поиск). */
    public final void showSection(String id) {
        currentSection = id;
        if (!searchField.getText().isEmpty()) {
            searchField.setText("");
        }
        refillNav();
        rebuildContent();
    }

    /** Переключатель «Сигнал | Питание» из кода (для кнопок «настроить питание» и тестов). */
    public final void showWiringMode(boolean power) {
        setPowerMode(power);
        signalBtn.setSelected(!power);
        powerBtn.setSelected(power);
    }

    void search(String query) {
        searchField.setText(query);
    }

    /** Подписи строк, показанных сейчас в правой части (для тестов). */
    List<String> visibleLabels() {
        List<String> out = new ArrayList<>();
        collectLabels(content, out);
        return out;
    }

    private void collectLabels(java.awt.Container c, List<String> out) {
        for (Component ch : c.getComponents()) {
            if (ch instanceof JLabel l && l.getText() != null && !l.getText().startsWith("<html>")
                    && l.getParent() != null && l.getParent().getLayout() instanceof BoxLayout) {
                out.add(l.getText());
            }
            if (ch instanceof java.awt.Container cc) {
                collectLabels(cc, out);
            }
        }
    }

    /** Элемент настройки с такой подписью в текущем режиме «Сигнал/Питание» (для тестов). */
    JComponent controlFor(String label) {
        for (Row r : rows) {
            if (r.label().equals(label)) {
                return controlOf(r);
            }
        }
        return null;
    }

    int sectionCount() {
        return navModel.size();
    }

    private void updateFooter() {
        footer.setText("Профиль «" + settings.activeProfile().getName() + "»  ·  изменения применяются сразу");
    }

    /** Поиск: каждое слово запроса должно встретиться в подписи, подсказке, ключевых словах или названии раздела. */
    static boolean matches(String haystack, String query) {
        String h = haystack.toLowerCase(Locale.ROOT);
        for (String token : query.toLowerCase(Locale.ROOT).trim().split("\\s+")) {
            if (!token.isEmpty() && !h.contains(token)) {
                return false;
            }
        }
        return true;
    }

    private static Color borderColor() {
        Color c = UIManager.getColor("Component.borderColor");
        if (c == null) {
            c = UIManager.getColor("Separator.foreground");
        }
        return c != null ? c : Color.GRAY;
    }

    // ==================================================================
    //  Вспомогательные компоненты
    // ==================================================================

    private final class NavRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
                                                      boolean focus) {
            Section s = (Section) value;
            super.getListCellRendererComponent(list, s.title(), index, selected, false);
            int n = countFor(s);
            setBorder(BorderFactory.createEmptyBorder(0, 14, 0, 14));
            setText("<html><table width='170'><tr><td>" + s.title() + "</td><td align='right'>"
                    + (n > 0 ? "<font color='gray'>" + n + "</font>" : "") + "</td></tr></table></html>");
            return this;
        }
    }

    /** Панель с вертикальной раскладкой, которая тянется по ширине окна прокрутки (без горизонтальной прокрутки). */
    private static final class ScrollPanel extends JPanel implements Scrollable {
        ScrollPanel() {
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return visibleRect.height - 24;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
}
