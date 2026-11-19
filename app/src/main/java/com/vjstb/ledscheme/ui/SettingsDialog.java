package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.formdev.flatlaf.FlatClientProperties;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.theme.ThemeStore;
import com.vjstb.ledscheme.theme.ThemeLibrary;
import com.vjstb.ledscheme.theme.BuiltInThemes;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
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
import javax.swing.filechooser.FileNameExtensionFilter;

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
    private boolean studioOpen;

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
    private static final String LOOK_KEYWORDS = UiText.get("settingsDialog", "appearance.search");

    private final SettingsManager settings;
    private final PreferencesDialog prefs;
    private final PersonalizationDialog look;
    private final List<Section> sections = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();

    private final JTextField searchField = new JTextField();
    private final javax.swing.JCheckBox englishNames = new javax.swing.JCheckBox();
    private final javax.swing.JComboBox<String> language = new javax.swing.JComboBox<>(new String[]{"Русский", "English"});
    private final JList<Section> nav = new JList<>();
    private final javax.swing.DefaultListModel<Section> navModel = new javax.swing.DefaultListModel<>();
    private final ScrollPanel content = new ScrollPanel();
    private final JScrollPane contentScroll = new JScrollPane(content);
    private final JLabel footer = new JLabel();
    private final JToggleButton signalBtn = new JToggleButton(UiText.get("settingsDialog", "signal"), true);
    private final JToggleButton powerBtn = new JToggleButton(UiText.get("settingsDialog", "power"));

    private boolean powerMode;
    private String currentSection = GENERAL;
    private boolean updatingNav;

    public SettingsDialog(Window owner, SettingsManager settings) {
        super(owner, UiText.get("settingsDialog", "title"), ModalityType.MODELESS);
        this.settings = settings;
        this.prefs = new PreferencesDialog(owner, settings, true);
        this.look = new PersonalizationDialog(owner, settings, true);

        registerSections();
        registerRows();

        // ---- шапка: поиск ----
        searchField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, UiText.get("settingsDialog", "search"));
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
        JLabel title = new JLabel(UiText.get("settingsDialog", "title"));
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
        JButton close = new JButton(UiText.get("settingsDialog", "done"));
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
        sections.add(new Section(GENERAL, UiText.get("settingsDialog", "general"), null));
        sections.add(new Section(SCHEME, UiText.get("settingsDialog", "diagram"), null));
        sections.add(new Section(WIRING, UiText.get("settingsDialog", "wiring"), null));
        sections.add(new Section(MODULAR, UiText.get("settingsDialog", "modular"), Modules.RECEIVERS));
        sections.add(new Section(EXPORT, UiText.get("settingsDialog", "export"), null));
        sections.add(new Section(SERVER, UiText.get("settingsDialog", "server"), null));
        sections.add(new Section(LOOK, UiText.get("settingsDialog", "appearance"), null));
    }

    private void plain(String section, String label, String hint, String keywords, JComponent ctl, String module) {
        rows.add(new Row(section, label, hint, keywords, Kind.PLAIN, ctl, null, module));
    }

    private void pair(String label, String hint, String keywords, JComponent signal, JComponent power) {
        rows.add(new Row(WIRING, label, hint, keywords, Kind.PAIR, signal, power, null));
    }

    private void registerRows() {
        // ---- Общее ----
        syncLanguageSelection();
        language.addActionListener(e -> {
            String code = language.getSelectedIndex() == 1 ? "en" : "ru";
            if (!code.equals(settings.getSettings().getInterfaceLanguage())) settings.setInterfaceLanguage(code);
        });
        plain(GENERAL, UiText.get("application", "language.menu"), UiText.get("application", "language.restart"),
                "язык русский английский language russian english", language, null);
        plain(GENERAL, UiText.get("settingsDialog", "overview"), UiText.get("settingsDialog", "overview.hint"),
                UiText.get("settingsDialog", "overview.search"), prefs.previewWidgetCheck, null);
        plain(GENERAL, UiText.get("settingsDialog", "snap"), UiText.get("settingsDialog", "snap.hint"),
                UiText.get("settingsDialog", "snap.search"), prefs.canvasSnapToCenterCheck, null);
        plain(GENERAL, UiText.get("settingsDialog", "snap.threshold"), UiText.get("settingsDialog", "snap.threshold.hint"),
                UiText.get("settingsDialog", "snap.threshold.search"), prefs.snapThresholdSpinner, null);
        plain(GENERAL, UiText.get("settingsDialog", "snap.strength"), UiText.get("settingsDialog", "snap.strength.hint"),
                UiText.get("settingsDialog", "snap.strength.search"), prefs.snapStrengthSpinner, null);
        plain(GENERAL, UiText.get("settingsDialog", "wiring.guard"), UiText.get("settingsDialog", "wiring.guard.hint"),
                UiText.get("settingsDialog", "wiring.guard.search"), prefs.foolProofWiringCheck, null);
        plain(GENERAL, UiText.get("settingsDialog", "gizmo"), UiText.get("settingsDialog", "gizmo.hint"),
                UiText.get("settingsDialog", "gizmo.search"), prefs.stageVizGizmoCheck, Modules.SCENE_3D);

        // ---- Схема ----
        plain(SCHEME, UiText.get("settingsDialog", "screenNode"), UiText.get("settingsDialog", "screenNode.hint"),
                UiText.get("settingsDialog", "screenNode.search"), prefs.schemaScreensAsWiringCheck, null);
        plain(SCHEME, UiText.get("settingsDialog", "crossing"), UiText.get("settingsDialog", "crossing.hint"),
                UiText.get("settingsDialog", "crossing.search"), prefs.wireHopStyleCombo, null);
        plain(SCHEME, UiText.get("settingsDialog", "stub"), UiText.get("settingsDialog", "stub.hint"),
                UiText.get("settingsDialog", "stub.search"), prefs.schemaRouteStubSpinner, null);
        plain(SCHEME, UiText.get("settingsDialog", "padding"), UiText.get("settingsDialog", "padding.hint"),
                UiText.get("settingsDialog", "padding.search"), prefs.schemaLabelPaddingSpinner, null);

        // ---- Коммутация гнёзд: одинаковые для сигнала и питания ----
        pair(UiText.get("settingsDialog", "socket"), UiText.get("settingsDialog", "socket.hint"),
                UiText.get("settingsDialog", "socket.search"), prefs.signalSocketWiringCheck, prefs.powerSocketWiringCheck);
        pair(UiText.get("settingsDialog", "orientation"), UiText.get("settingsDialog", "orientation.hint"),
                UiText.get("settingsDialog", "orientation.search"), prefs.signalOrientationCombo, prefs.powerOrientationCombo);
        pair(UiText.get("settingsDialog", "groups"), UiText.get("settingsDialog", "groups.hint"),
                UiText.get("settingsDialog", "groups.search"), prefs.signalGroupDisplayCombo, prefs.powerGroupDisplayCombo);
        pair(UiText.get("settingsDialog", "entry"), UiText.get("settingsDialog", "entry.hint"),
                UiText.get("settingsDialog", "entry.search"), prefs.signalScreenEntryCombo, prefs.powerScreenEntryCombo);
        pair(UiText.get("settingsDialog", "endpoints"), UiText.get("settingsDialog", "endpoints.hint"),
                UiText.get("settingsDialog", "endpoints.search"), prefs.signalChainEndpointSocketsCheck, prefs.powerChainEndpointSocketsCheck);
        pair(UiText.get("settingsDialog", "populate"), UiText.get("settingsDialog", "populate.hint"),
                UiText.get("settingsDialog", "populate.search"), prefs.signalSchemaAutoPopulateCheck, prefs.powerSchemaAutoPopulateCheck);
        pair(UiText.get("settingsDialog", "stats"), UiText.get("settingsDialog", "stats.hint"),
                UiText.get("settingsDialog", "stats.search"), prefs.signalSceneStatsCheck, prefs.powerSceneStatsCheck);
        rows.add(new Row(WIRING, UiText.get("settingsDialog", "load"), UiText.get("settingsDialog", "load.hint"), UiText.get("settingsDialog", "load.search"),
                Kind.POWER_ONLY, prefs.loadTrackingCheck, null, null));
        rows.add(new Row(WIRING, UiText.get("settingsDialog", "rings"), UiText.get("settingsDialog", "rings.hint"),
                UiText.get("settingsDialog", "rings.search"), Kind.POWER_ONLY, prefs.exportLoadRingsCheck, null, null));
        rows.add(new Row(WIRING, UiText.get("settingsDialog", "kilowatts"), UiText.get("settingsDialog", "kilowatts.hint"),
                UiText.get("settingsDialog", "kilowatts.search"), Kind.POWER_ONLY, prefs.powerUnitKwCheck, null, null));

        // ---- Модульные экраны ----
        plain(MODULAR, UiText.get("settingsDialog", "moduleFormat"), UiText.get("settingsDialog", "moduleFormat.hint"),
                UiText.get("settingsDialog", "moduleFormat.search"), prefs.moduleNumberFormatCombo, Modules.RECEIVERS);
        plain(MODULAR, UiText.get("settingsDialog", "numbering"), UiText.get("settingsDialog", "numbering.hint"),
                UiText.get("settingsDialog", "numbering.search"), prefs.receiverCardNumberingCombo, Modules.RECEIVERS);

        // ---- Экспорт и файлы ----
        englishNames.addActionListener(e -> settings.setEnglishExportNames(englishNames.isSelected()));
        plain(EXPORT, UiText.get("settingsDialog", "exportNames"), UiText.get("settingsDialog", "exportNames.hint"),
                "d3 disguise ascii english latin английский транслитерация латиница", englishNames, null);
        plain(EXPORT, UiText.get("settingsDialog", "exportFolder"), UiText.get("settingsDialog", "exportFolder.hint"),
                UiText.get("settingsDialog", "exportFolder.search"), prefs.exportRow, null);
        plain(EXPORT, UiText.get("settingsDialog", "logo"), UiText.get("settingsDialog", "logo.hint"),
                UiText.get("settingsDialog", "logo.search"), prefs.logoRow, null);

        // ---- Сервер ----
        prefs.syncServerUrlField.setColumns(22);
        plain(SERVER, UiText.get("settingsDialog", "serverUrl"), UiText.get("settingsDialog", "serverUrl.hint"),
                UiText.get("settingsDialog", "serverUrl.search"), prefs.syncServerUrlField, null);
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
            content.add(note(UiText.get("settingsDialog", "wiring.help")));
        }
        if (LOOK.equals(s.id())) {
            content.add(importedThemeRow());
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
            content.add(sectionLabel(UiText.get("settingsDialog", "appearance")));
            JButton open = new JButton(UiText.get("settingsDialog", "appearance.open"));
            open.addActionListener(e -> showSection(LOOK));
            JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 20, 8));
            p.setOpaque(false);
            p.setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(open);
            p.add(new JLabel(UiText.get("settingsDialog", "appearance.hint")));
            content.add(p);
            any = true;
        }
        if (!any) {
            JLabel none = new JLabel(UiText.get("settingsDialog", "empty", q));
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
        return rowPanel(r, tagMode, false);
    }

    private JComponent rowPanel(Row r, boolean tagMode, boolean controlsBelow) {
        JPanel row = new JPanel(new BorderLayout(16, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, borderColor()),
                BorderFactory.createEmptyBorder(9, 20, 9, 20)));

        String modeTag = tagMode && r.kind() != Kind.PLAIN ? "  ·  " + (powerMode ? UiText.get("settingsDialog", "power") : UiText.get("settingsDialog", "signal")) : "";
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
        if (controlsBelow || ctl.getPreferredSize().width > 360) {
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

    private JComponent importedThemeRow() {
        return rowPanel(new Row(LOOK, libraryText("title"), libraryText("hint"), "", Kind.PLAIN,
                new ThemeLibraryPanel(), null, null), false, true);
    }

    private static String libraryText(String key, Object... args) {
        return args.length == 0 ? UiText.get("themeLibrary", key) : UiText.get("themeLibrary", key, args);
    }

    private record ThemeChoice(String id, String name, String suffix) {
        @Override public String toString() { return name + suffix; }
    }

    private final class ThemeLibraryPanel extends JPanel {
        private final javax.swing.JComboBox<ThemeChoice> choices = new javax.swing.JComboBox<>();
        private final JButton startup = new JButton(libraryText("select"));
        private final JButton edit = new JButton(libraryText("edit"));
        private final JLabel status = new JLabel();
        private String startupId;

        ThemeLibraryPanel() {
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            choices.setName("themeLibrary");
            choices.setPrototypeDisplayValue(new ThemeChoice(null, "WWWWWWWWWWWWWWWW", ""));
            choices.setRenderer((list, item, index, selected, focus) -> {
                var renderer = new DefaultListCellRenderer();
                renderer.getListCellRendererComponent(list, item, index, selected, focus);
                if (item == null || item.suffix().isEmpty()) return renderer;
                // Reserve room for the ID even when Swing clips a long theme name.
                var cell = new JPanel(new BorderLayout());
                cell.setBackground(renderer.getBackground());
                cell.setBorder(renderer.getBorder());
                renderer.setBorder(null);
                renderer.setText(item.name());
                JLabel suffix = new JLabel(item.suffix());
                suffix.setForeground(renderer.getForeground());
                suffix.setFont(renderer.getFont());
                cell.add(renderer, BorderLayout.CENTER);
                cell.add(suffix, BorderLayout.LINE_END);
                cell.getAccessibleContext().setAccessibleName(item.toString());
                return cell;
            });
            choices.getAccessibleContext().setAccessibleName(libraryText("title"));
            choices.addActionListener(e -> {
                updateActions();
                if (selected()!=null && BuiltInThemes.NEW.equals(selected().id())) openEditor(true);
            });
            startup.addActionListener(e -> {
                ThemeChoice choice = selected();
                if (choice == null) return;
                try {
                    ThemeLibrary.select(choice.id());
                    reload(choice.id());
                } catch (IOException ex) {
                    error(ex);
                }
            });
            JPanel selection = line();
            selection.add(choices);
            selection.add(startup);
            JButton library = new JButton(libraryText("browser"));
            library.setName("openThemeLibrary");
            library.addActionListener(e -> new ThemeBrowser(SettingsDialog.this,settings,this::reload).setVisible(true));
            selection.add(library,0);
            add(selection);
            JPanel actions = line();
            JButton importButton = new JButton(UiText.get("settingsDialog", "theme.import"));
            importButton.addActionListener(e -> {
                String imported = importTheme(SettingsDialog.this);
                if (imported != null) reload(imported);
            });
            actions.add(importButton);
            if (Modules.isEnabled(Modules.THEME_DESIGNER)) {
                JButton copy = new JButton(libraryText("copy"));
                copy.addActionListener(e -> openEditor(true));
                edit.addActionListener(e -> openEditor(false));
                actions.add(copy);
                actions.add(edit);
            }
            add(actions);
            status.setAlignmentX(Component.LEFT_ALIGNMENT);
            add(status);
            reload(null);
        }

        private JPanel line() {
            JPanel line = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
            line.setOpaque(false);
            line.setAlignmentX(Component.LEFT_ALIGNMENT);
            return line;
        }

        private ThemeChoice selected() {
            return (ThemeChoice) choices.getSelectedItem();
        }

        private void updateActions() {
            ThemeChoice choice = selected();
            edit.setEnabled(choice != null && choice.id() != null && !BuiltInThemes.contains(choice.id()) && !BuiltInThemes.NEW.equals(choice.id()));
            startup.setEnabled(choice != null && !BuiltInThemes.NEW.equals(choice.id()) && !java.util.Objects.equals(startupId, choice.id()));
        }

        private void reload(String focusId) {
            try {
                var snapshot = ThemeLibrary.snapshot();
                startupId = snapshot.selectedId();
                if (startupId==null) startupId = "builtin-"+UiShellKind.byId(settings.activeProfile().getUiShell()).id();
                String focus = focusId == null ? startupId : focusId;
                var model = new javax.swing.DefaultComboBoxModel<ThemeChoice>();
                String startupName = "";
                var used = new java.util.HashSet<String>();
                var duplicates = new java.util.HashSet<String>();
                for(String id : BuiltInThemes.IDS) {
                    var choice = new ThemeChoice(id,BuiltInThemes.load(id).name(),"");
                    model.addElement(choice);
                    used.add(choice.name());
                    if (id.equals(focus)) model.setSelectedItem(choice);
                    if (id.equals(startupId)) startupName=choice.name();
                }
                for (var entry : snapshot.entries()) {
                    if (!used.add(entry.name())) duplicates.add(entry.name());
                }
                for (var entry : snapshot.entries()) {
                    String suffix = "";
                    if (duplicates.contains(entry.name())) {
                        String id = entry.id();
                        suffix = " [" + id.substring(id.length() - 8) + "]";
                        if (!used.add(entry.name() + suffix)) {
                            suffix = " [" + id + "]";
                            while (!used.add(entry.name() + suffix)) suffix += "*";
                        }
                    }
                    var item = new ThemeChoice(entry.id(), entry.name(), suffix);
                    model.addElement(item);
                    if (entry.id().equals(focus)) model.setSelectedItem(item);
                    if (entry.id().equals(startupId)) startupName = item.toString();
                }
                if (Modules.isEnabled(Modules.THEME_DESIGNER)) model.addElement(new ThemeChoice(BuiltInThemes.NEW,ThemeStudioTools.t("new"),""));
                choices.setModel(model);
                status.setText(libraryText("startup", startupName));
                updateActions();
            } catch (IOException ex) {
                status.setText(libraryText("error", ex.getLocalizedMessage()));
                choices.removeAllItems();
                updateActions();
            }
        }

        private void openEditor(boolean copy) {
            if (selected() == null) return;
            try {
                Window ancestor = SettingsDialog.this.getOwner();
                while (ancestor != null && !(ancestor instanceof MainFrame)) ancestor = ancestor.getOwner();
                MainFrame main = ancestor instanceof MainFrame f ? f : null;
                if (studioOpen) return;
                studioOpen = true;
                try {
                    launchStudio(main, selected().id(), copy, this::reload,
                            () -> {
                                studioOpen = false;
                                if (selected() != null && BuiltInThemes.NEW.equals(selected().id())) reload(null);
                            }, this::error);
                } catch (IOException | RuntimeException ex) {
                    studioOpen = false;
                    throw ex;
                }
            } catch (IOException ex) {
                error(ex);
            }
        }

        private void error(IOException ex) {
            JOptionPane.showMessageDialog(this, libraryText("error", ex.getLocalizedMessage()),
                    libraryText("title"), JOptionPane.ERROR_MESSAGE);
        }
    }

    void launchStudio(MainFrame main, String id, boolean copy, java.util.function.Consumer<String> saved,
                      Runnable closed, java.util.function.Consumer<IOException> failed) throws IOException {
        ThemeStudioSession.launch(main,settings,id,copy,saved,closed,failed);
    }

    static String importTheme(Window owner) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(UiText.get("settingsDialog", "theme.import"));
        chooser.setFileFilter(new FileNameExtensionFilter(UiText.get("settingsDialog", "theme.filter"), "json"));
        if (chooser.showOpenDialog(owner) != JFileChooser.APPROVE_OPTION) {
            return null;
        }
        Path file = chooser.getSelectedFile().toPath();
        try {
            byte[] bytes;
            try (var input = Files.newInputStream(file)) {
                bytes = input.readNBytes(Math.toIntExact(ThemeStore.MAX_BYTES + 1L));
            }
            if (bytes.length > ThemeStore.MAX_BYTES) {
                showThemeMessage(owner,"theme.tooLarge", JOptionPane.ERROR_MESSAGE, ThemeStore.MAX_BYTES);
                return null;
            }
            String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return ThemeLibrary.save(null, json).id();
        } catch (IOException ex) {
            showThemeMessage(owner,"theme.importFailed", JOptionPane.ERROR_MESSAGE, ex.getLocalizedMessage());
            return null;
        }
    }

    private static void showThemeMessage(Window owner,String key, int type, Object... args) {
        JOptionPane.showMessageDialog(owner, UiText.get("settingsDialog", key, args),
                UiText.get("settingsDialog", "theme.title"), type);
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
        syncLanguageSelection();
        englishNames.setSelected(settings.getSettings().isEnglishExportNames());
        footer.setText(UiText.get("settingsDialog", "profile.active", settings.activeProfile().getName()));
    }

    private void syncLanguageSelection() {
        int index = "en".equals(settings.getSettings().getInterfaceLanguage()) ? 1 : 0;
        if (language.getSelectedIndex() != index) language.setSelectedIndex(index);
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
