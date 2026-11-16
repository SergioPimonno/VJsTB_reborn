package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.settings.SchemaStylePreset;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.UserProfile;
import com.vjstb.ledscheme.model.InterfaceRole;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;

/**
 * Диалог персонализации: выбор/создание/удаление профиля настроек и палитра
 * цветов (фазы питания, цвет блока без фазы, акцент, цвета цепочек сигнала).
 * Изменения применяются и сохраняются сразу — отдельной кнопки «Сохранить» нет,
 * как и для остальных данных приложения (единая логика автосохранения).
 * Горячие клавиши и поведенческие переключатели — в отдельных окошках, см.
 * {@link HotkeysDialog} и {@link PreferencesDialog}: каждый раздел персонализации
 * открывается и настраивается независимо от остальных.
 */
public class PersonalizationDialog extends javax.swing.JDialog {

    private final SettingsManager settings;
    private final JComboBox<UserProfile> profileCombo = new JComboBox<>();
    private final JComboBox<String> preferencesViewCombo =
            new JComboBox<>(new String[] {"Список по этапам", "Матрица «функция × этап»"});
    private final JComboBox<com.vjstb.ledscheme.settings.CabinetPaletteViewMode> cabinetPaletteViewCombo =
            new JComboBox<>(com.vjstb.ledscheme.settings.CabinetPaletteViewMode.values());
    private final JComboBox<SchemaStylePreset> schemaStylePresetCombo = new JComboBox<>(SchemaStylePreset.values());
    private final JComboBox<com.vjstb.ledscheme.settings.SchemaRenderMode> schemaRenderModeCombo =
            new JComboBox<>(com.vjstb.ledscheme.settings.SchemaRenderMode.values());
    private final javax.swing.JSpinner signalSideScrollSpinner = new javax.swing.JSpinner(
            new javax.swing.SpinnerNumberModel(16, 1, 200, 1));
    /** Гасит слушатели комбобоксов схемы на время программной установки значения
     *  при переключении профиля (см. {@link #refreshSchemaCombos()}) — тот же
     *  приём, что уже был у них в {@code PreferencesDialog} (докуда они переехали
     *  сюда, пожелание пользователя 2026-09-18: "оформление общей схемы и способ
     *  отрисовки" — выбор ВНЕШНЕГО ВИДА логичнее держать рядом с цветами и
     *  остальной персонализацией профиля, а не в поведенческих переключателях). */
    private final JComboBox<com.vjstb.ledscheme.settings.OpticalLineStyle> opticalStyleCombo =
            new JComboBox<>(com.vjstb.ledscheme.settings.OpticalLineStyle.values());
    private boolean refreshingSchemaCombos;
    private final List<JButton> signalSwatches = new ArrayList<>();
    private final java.util.Map<InterfaceRole, JButton> schemaRoleLineSwatches = new java.util.EnumMap<>(InterfaceRole.class);
    private JButton phase1Swatch;
    private JButton phase2Swatch;
    private JButton phase3Swatch;
    private JButton phaseNoneSwatch;
    private JButton accentSwatch;
    private JButton receiverCardSwatch;

    /** Режим «встроенных элементов»: окно не показывается, его содержимое ({@link #appearanceContent()}) забирает
     *  раздел «Внешний вид» единого окна {@link SettingsDialog} (ветка dev_settings). Выбор раскладки старых
     *  «Предпочтений» (список/матрица) в этом режиме не нужен. */
    private final boolean embedded;
    private JPanel contentPanel;

    public PersonalizationDialog(Window owner, SettingsManager settings) {
        this(owner, settings, false);
    }

    PersonalizationDialog(Window owner, SettingsManager settings, boolean embedded) {
        super(owner, "Персонализация — цвета и профили", ModalityType.MODELESS);
        this.settings = settings;
        this.embedded = embedded;

        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        content.add(buildProfileRow());
        content.add(Box.createVerticalStrut(10));
        content.add(buildPreferencesViewRow(!embedded));
        content.add(Box.createVerticalStrut(10));
        content.add(buildStylePanel());
        content.add(Box.createVerticalStrut(10));
        content.add(buildColorsPanel());
        content.add(Box.createVerticalStrut(10));
        content.add(buildSchemaAppearancePanel());
        content.add(Box.createVerticalStrut(10));
        content.add(buildScrollPanel());
        content.add(Box.createVerticalStrut(10));

        JButton reset = new JButton("Сбросить к встроенным цветам");
        reset.setAlignmentX(Component.LEFT_ALIGNMENT);
        reset.addActionListener(e -> {
            settings.updateActiveProfileColors(null, null, null, null, null, null);
            settings.setReceiverCardColor(null);
            settings.clearSchemaRoleLineColors();
            Palette.applyProfile(settings.activeProfile());
            refreshSwatches();
        });
        content.add(reset);

        content.add(Box.createVerticalStrut(10));
        contentPanel = content;
        if (!embedded) {
            JPanel closeRow = new JPanel(new FlowLayout(FlowLayout.RIGHT));
            JButton close = new JButton("Закрыть");
            close.addActionListener(e -> dispose());
            closeRow.add(close);
            content.add(closeRow);
            setContentPane(content);
        }
        refreshProfileCombo();
        refreshSwatches();
        refreshSchemaCombos();
        if (!embedded) {
            pack();
            setLocationRelativeTo(owner);
        }
    }

    /** Содержимое окна без кнопки «Закрыть» — для раздела «Внешний вид» единого окна настроек. */
    JComponent appearanceContent() {
        return contentPanel;
    }

    private JPanel buildProfileRow() {
        JPanel row = new JPanel(new java.awt.BorderLayout(6, 0));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        profileCombo.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof UserProfile p) {
                    setText(p.getName());
                }
                return this;
            }
        });
        profileCombo.addActionListener(e -> {
            UserProfile sel = (UserProfile) profileCombo.getSelectedItem();
            if (sel != null && !sel.getId().equals(settings.activeProfile().getId())) {
                settings.setActiveProfile(sel.getId());
                Palette.applyProfile(settings.activeProfile());
                refreshSwatches();
                refreshPreferencesViewCombo();
                refreshSchemaCombos();
            }
        });
        row.add(new JLabel("Профиль:"), java.awt.BorderLayout.WEST);
        row.add(profileCombo, java.awt.BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        JButton addBtn = new JButton("Новый");
        addBtn.addActionListener(e -> {
            String name = JOptionPane.showInputDialog(this, "Название профиля:", "Новый профиль");
            if (name != null && !name.trim().isEmpty()) {
                settings.createProfile(name.trim());
                Palette.applyProfile(settings.activeProfile());
                refreshProfileCombo();
                refreshSwatches();
            }
        });
        JButton renameBtn = new JButton("Переименовать");
        renameBtn.addActionListener(e -> {
            String name = JOptionPane.showInputDialog(this, "Новое название профиля:",
                    settings.activeProfile().getName());
            if (name != null && !name.trim().isEmpty()) {
                settings.renameActiveProfile(name.trim());
                refreshProfileCombo();
            }
        });
        JButton delBtn = new JButton("Удалить");
        delBtn.addActionListener(e -> {
            if (settings.getSettings().getProfiles().size() <= 1) {
                JOptionPane.showMessageDialog(this, "Нельзя удалить последний профиль", "Профили",
                        JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (JOptionPane.showConfirmDialog(this, "Удалить профиль «" + settings.activeProfile().getName() + "»?",
                    "Подтверждение", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
                settings.deleteProfile(settings.activeProfile().getId());
                Palette.applyProfile(settings.activeProfile());
                refreshProfileCombo();
                refreshSwatches();
            }
        });
        btns.add(addBtn);
        btns.add(renameBtn);
        btns.add(delBtn);
        row.add(btns, java.awt.BorderLayout.EAST);
        return row;
    }

    /** Переключатель раскладки окна {@link PreferencesDialog} — список по этапам
     *  (как раньше) или таблица-матрица «настройка × этап». Живёт здесь, а не в
     *  самом окне предпочтений, чтобы вид выбирался рядом с профилем и стилем;
     *  флаг профильный ({@code UserProfile.preferencesMatrixView}), окно
     *  предпочтений подхватывает смену через свой слушатель настроек. */
    private JPanel buildPreferencesViewRow(boolean withMatrixRow) {
        preferencesViewCombo.setSelectedIndex(settings.activeProfile().isPreferencesMatrixView() ? 1 : 0);
        preferencesViewCombo.addActionListener(e -> {
            boolean matrix = preferencesViewCombo.getSelectedIndex() == 1;
            if (matrix != settings.activeProfile().isPreferencesMatrixView()) {
                settings.setPreferencesMatrixView(matrix);
            }
        });
        JPanel row = new JPanel(new java.awt.BorderLayout(8, 0));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        row.setToolTipText("Как показывать окно «Персонализация — предпочтения»: обычным списком, сгруппированным"
                + " по этапу, или единой таблицей «настройка × этап» (Общие/Сигнал/Питание) — нагляднее видно"
                + " зеркальные пары сигнал/питание и где какой этап неприменим. Если матрица не вмещается — окно"
                + " предпочтений растянется под неё.");
        row.add(new JLabel("Вид окна «Предпочтения»"), java.awt.BorderLayout.CENTER);
        row.add(preferencesViewCombo, java.awt.BorderLayout.EAST);

        cabinetPaletteViewCombo.setSelectedItem(settings.activeProfile().getCabinetPaletteViewMode());
        cabinetPaletteViewCombo.addActionListener(e -> {
            var mode = (com.vjstb.ledscheme.settings.CabinetPaletteViewMode) cabinetPaletteViewCombo.getSelectedItem();
            if (mode != settings.activeProfile().getCabinetPaletteViewMode()) {
                settings.setCabinetPaletteViewMode(mode);
            }
        });
        JPanel paletteRow = new JPanel(new java.awt.BorderLayout(8, 0));
        paletteRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        paletteRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        paletteRow.setToolTipText("Как показывать палитру кабинетов (см. галочку «Показывать в палитре» в окне"
                + " «Библиотеки») при выборе типа кабинета на ячейке (ПКМ в детальном режиме этапа «Прериг сцены»):"
                + " радиальное меню (по умолчанию) или обычный выпадающий список — удобнее для большой палитры.");
        paletteRow.add(new JLabel("Вид палитры кабинетов"), java.awt.BorderLayout.CENTER);
        paletteRow.add(cabinetPaletteViewCombo, java.awt.BorderLayout.EAST);

        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setAlignmentX(Component.LEFT_ALIGNMENT);
        if (withMatrixRow) {
            body.add(row);
            body.add(Box.createVerticalStrut(6));
        }
        body.add(paletteRow);
        return (JPanel) UiKit.section("Вид", body);
    }

    private void refreshPreferencesViewCombo() {
        int want = settings.activeProfile().isPreferencesMatrixView() ? 1 : 0;
        if (preferencesViewCombo.getSelectedIndex() != want) {
            preferencesViewCombo.setSelectedIndex(want);
        }
        if (cabinetPaletteViewCombo.getSelectedItem() != settings.activeProfile().getCabinetPaletteViewMode()) {
            cabinetPaletteViewCombo.setSelectedItem(settings.activeProfile().getCabinetPaletteViewMode());
        }
    }

    /** Стиль отрисовки (см. {@link LafStyle} — 4 варианта, все из уже подключённого
     *  {@code flatlaf}) + шрифт приложения ({@code FlatLaf.setPreferredFontFamily},
     *  живо обновляется через {@code FlatLaf.updateUI()} без перезапуска). Независимая
     *  от акцентных цветов ось персонализации — см. class-javadoc Palette.
     *
     * <p>Стиль (в отличие от шрифта чуть ниже) ТОЛЬКО сохраняется и предупреждает
     *  о необходимости перезапуска (см. {@link UiKit#promptRestartRequired}) — раньше
     *  применялся живьём (L&F + Palette.applyTheme + updateComponentTreeUI на все
     *  окна), но холсты с собственной отрисовкой (расключение, схема, генерация
     *  масок и т.д. — см. те же javadoc у {@code MainMenuBar#applyTheme}) при этом
     *  "залипали" на цветах старой темы — баг-репорт. */
    private JPanel buildStylePanel() {
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setAlignmentX(Component.LEFT_ALIGNMENT);

        JComboBox<LafStyle> styleCombo = new JComboBox<>(LafStyle.values());
        styleCombo.setSelectedItem(LafStyle.byId(settings.activeProfile().getLafStyle()));
        styleCombo.addActionListener(e -> {
            LafStyle style = (LafStyle) styleCombo.getSelectedItem();
            if (style == null || style.getId().equals(settings.activeProfile().getLafStyle())) {
                return;
            }
            settings.setLafStyle(style.getId());
            UiKit.promptRestartRequired(this, "Стиль оформления «" + style + "» будет применён при следующем"
                    + " запуске — при живом переключении некоторые элементы с собственной отрисовкой"
                    + " (расключение, общая схема, генерация масок) остаются цветов старого стиля.");
        });
        JPanel styleRow = new JPanel(new java.awt.BorderLayout(8, 0));
        styleRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        styleRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        styleRow.add(new JLabel("Стиль оформления"), java.awt.BorderLayout.CENTER);
        styleRow.add(styleCombo, java.awt.BorderLayout.EAST);
        body.add(styleRow);

        String[] fonts = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
        String[] fontOptions = new String[fonts.length + 1];
        fontOptions[0] = "По умолчанию";
        System.arraycopy(fonts, 0, fontOptions, 1, fonts.length);
        JComboBox<String> fontCombo = new JComboBox<>(fontOptions);
        String currentFont = settings.activeProfile().getFontFamily();
        fontCombo.setSelectedItem(currentFont != null ? currentFont : "По умолчанию");
        fontCombo.addActionListener(e -> {
            String sel = (String) fontCombo.getSelectedItem();
            String family = "По умолчанию".equals(sel) ? null : sel;
            com.formdev.flatlaf.FlatLaf.setPreferredFontFamily(family);
            com.formdev.flatlaf.FlatLaf.updateUI();
            settings.setFontFamily(family);
        });
        JPanel fontRow = new JPanel(new java.awt.BorderLayout(8, 0));
        fontRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        fontRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        fontRow.add(new JLabel("Шрифт приложения"), java.awt.BorderLayout.CENTER);
        fontRow.add(fontCombo, java.awt.BorderLayout.EAST);
        body.add(fontRow);

        String[] scaleOptions = {"100%", "125%", "150%", "175%", "200%"};
        JComboBox<String> scaleCombo = new JComboBox<>(scaleOptions);
        scaleCombo.setSelectedItem(settings.activeProfile().getUiScalePercent() + "%");
        scaleCombo.setToolTipText("Размер всех элементов интерфейса — для экранов/мониторов с непривычным DPI"
                + " (например, ноутбук с очень мелким или очень крупным разрешением)");
        scaleCombo.addActionListener(e -> {
            String sel = (String) scaleCombo.getSelectedItem();
            if (sel == null) {
                return;
            }
            int percent = Integer.parseInt(sel.substring(0, sel.length() - 1));
            if (percent == settings.activeProfile().getUiScalePercent()) {
                return;
            }
            settings.setUiScalePercent(percent);
            UiKit.promptRestartRequired(this, "Масштаб интерфейса " + sel + " будет применён при следующем"
                    + " запуске.");
        });
        JPanel scaleRow = new JPanel(new java.awt.BorderLayout(8, 0));
        scaleRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        scaleRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        scaleRow.add(new JLabel("Масштаб интерфейса"), java.awt.BorderLayout.CENTER);
        scaleRow.add(scaleCombo, java.awt.BorderLayout.EAST);
        body.add(scaleRow);

        return (JPanel) UiKit.section("Стиль оформления", body);
    }

    /** «Оформление общей схемы» (D12, {@link SchemaStylePreset}) и «Способ
     *  отрисовки общей схемы» (D16, {@link com.vjstb.ledscheme.settings.
     *  SchemaRenderMode}) — переехали сюда из окна «Предпочтения» (пожелание
     *  пользователя 2026-09-18): это выбор ВНЕШНЕГО ВИДА схемы, тот же род
     *  настройки, что и цвета/стиль оформления чуть выше, а не поведенческий
     *  переключатель. Оба значения по-прежнему в {@link UserProfile} как обычно —
     *  переехало только само окно, ничего не меняется в данных/сохранении. */
    private JPanel buildSchemaAppearancePanel() {
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel styleRow = new JPanel(new java.awt.BorderLayout(8, 0));
        styleRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        styleRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        styleRow.setToolTipText("«Экранный» — обычный вид схемы, следует теме интерфейса (тёмная/светлая)."
                + " «Печатный» — белый фон, жёлтые блоки, номинальные цвета линий, для печати/PDF. Действует на"
                + " сигнал и питание сразу; пользовательский цвет отдельной связи важнее пресета.");
        styleRow.add(new JLabel("Оформление общей схемы"), java.awt.BorderLayout.CENTER);
        schemaStylePresetCombo.addActionListener(e -> {
            if (!refreshingSchemaCombos) {
                settings.setSchemaStylePreset((SchemaStylePreset) schemaStylePresetCombo.getSelectedItem());
            }
        });
        styleRow.add(schemaStylePresetCombo, java.awt.BorderLayout.EAST);
        body.add(styleRow);

        JPanel modeRow = new JPanel(new java.awt.BorderLayout(8, 0));
        modeRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        modeRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        modeRow.setToolTipText("«Современный» — гнёзда на рамке блока, роли интерфейсов, ориентация блока,"
                + " ортогональные связи, перетаскивание групп гнёзд (по умолчанию). «Классический» — прежний вид"
                + " схемы (до появления этих возможностей): гнёзда строкой у одного из краёв блока, без"
                + " ролей/ориентации/орто-трассировки/перетаскивания групп/сетевых блоков-устройств. Действует на"
                + " сигнал и питание сразу, для этого профиля.");
        modeRow.add(new JLabel("Способ отрисовки общей схемы"), java.awt.BorderLayout.CENTER);
        schemaRenderModeCombo.addActionListener(e -> {
            if (!refreshingSchemaCombos) {
                settings.setSchemaRenderMode(
                        (com.vjstb.ledscheme.settings.SchemaRenderMode) schemaRenderModeCombo.getSelectedItem());
            }
        });
        modeRow.add(schemaRenderModeCombo, java.awt.BorderLayout.EAST);
        body.add(modeRow);

        JPanel opticalRow = new JPanel(new java.awt.BorderLayout(8, 0));
        opticalRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        opticalRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        opticalRow.setToolTipText("Как рисуются оптические линии (разъём Fiber/оптика или тип кабеля с «оптика»)."
                + " «Трубка» — оболочка и светящаяся жила (по умолчанию), «Контур и блик» — тёмный контур со светлой"
                + " сердцевиной и бликом, «Стандарт» — как остальные линии. Цвет линии не меняется.");
        opticalRow.add(new JLabel("Оптические линии"), java.awt.BorderLayout.CENTER);
        opticalStyleCombo.addActionListener(e -> {
            if (!refreshingSchemaCombos) {
                settings.setOpticalLineStyle((com.vjstb.ledscheme.settings.OpticalLineStyle) opticalStyleCombo.getSelectedItem());
            }
        });
        opticalRow.add(opticalStyleCombo, java.awt.BorderLayout.EAST);
        body.add(opticalRow);

        return (JPanel) UiKit.section("Общая схема", body);
    }

    /** «Прокрутка» — скорость колеса мыши в боковой панели этапа «Сигнал» (список
     *  контроллеров и сетка портов их карт). Отдельный параметр, а не общий на
     *  всё приложение: остальные окна прокручиваются нормально (у них у самих
     *  задан шаг 16 px или это списки/таблицы со своим шагом), и менять там нечего —
     *  см. {@link UserProfile#getSignalSideScrollUnitPx()}. */
    private JPanel buildScrollPanel() {
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel row = new JPanel(new java.awt.BorderLayout(8, 0));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        row.setToolTipText("Сколько пикселей прокручивает одна «единица» колеса мыши в правой панели этапа"
                + " «Сигнал» (контроллеры и порты их карт); обычный щелчок колеса = 3 единицы. Если у контроллера"
                + " много карт и панель прокручивается слишком медленно — увеличьте. По умолчанию 16, как в"
                + " остальных окнах; применяется сразу.");
        row.add(new JLabel("Прокрутка панели «Сигнал» колесом (px на единицу)"), java.awt.BorderLayout.CENTER);
        signalSideScrollSpinner.addChangeListener(e -> {
            if (!refreshingSchemaCombos) {
                settings.setSignalSideScrollUnitPx((Integer) signalSideScrollSpinner.getValue());
            }
        });
        row.add(signalSideScrollSpinner, java.awt.BorderLayout.EAST);
        body.add(row);

        return (JPanel) UiKit.section("Прокрутка", body);
    }

    private void refreshSchemaCombos() {
        refreshingSchemaCombos = true;
        schemaStylePresetCombo.setSelectedItem(settings.activeProfile().getSchemaStylePreset());
        opticalStyleCombo.setSelectedItem(settings.activeProfile().getOpticalLineStyle());
        schemaRenderModeCombo.setSelectedItem(settings.activeProfile().getSchemaRenderMode());
        signalSideScrollSpinner.setValue(settings.activeProfile().getSignalSideScrollUnitPx());
        refreshingSchemaCombos = false;
    }

    private JPanel buildColorsPanel() {
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        body.setAlignmentX(Component.LEFT_ALIGNMENT);

        phase1Swatch = swatch();
        phase2Swatch = swatch();
        phase3Swatch = swatch();
        phaseNoneSwatch = swatch();
        accentSwatch = swatch();
        receiverCardSwatch = swatch();

        body.add(colorRow("Фаза L1 (питание)", phase1Swatch));
        body.add(colorRow("Фаза L2 (питание)", phase2Swatch));
        body.add(colorRow("Фаза L3 (питание)", phase3Swatch));
        body.add(colorRow("Кабинет без фазы (цвет блока)", phaseNoneSwatch));
        body.add(colorRow("Акцент (выделение, активные элементы)", accentSwatch));
        body.add(colorRow("Приёмные карты (модульные экраны)", receiverCardSwatch));

        JPanel signalRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        for (int i = 0; i < Palette.defaultSignalColors().length; i++) {
            JButton sw = swatch();
            int idx = i;
            sw.addActionListener(e -> pickSignalColor(idx));
            signalSwatches.add(sw);
            signalRow.add(sw);
        }
        JPanel signalWrap = new JPanel(new java.awt.BorderLayout());
        signalWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
        signalWrap.add(new JLabel("Цвета цепочек сигнала:"), java.awt.BorderLayout.NORTH);
        signalWrap.add(signalRow, java.awt.BorderLayout.CENTER);
        body.add(signalWrap);

        JPanel roleRows = new JPanel();
        roleRows.setLayout(new BoxLayout(roleRows, BoxLayout.Y_AXIS));
        for (InterfaceRole role : InterfaceRole.values()) {
            JButton sw = swatch();
            sw.addActionListener(e -> pickSchemaRoleLineColor(role));
            schemaRoleLineSwatches.put(role, sw);
            roleRows.add(colorRow(role.getLabel(), sw));
        }
        JPanel roleWrap = new JPanel(new java.awt.BorderLayout());
        roleWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
        roleWrap.add(new JLabel("Цвета ролей связей общей схемы:"), java.awt.BorderLayout.NORTH);
        roleWrap.add(roleRows, java.awt.BorderLayout.CENTER);
        body.add(roleWrap);

        return (JPanel) UiKit.section("Цвета", body);
    }

    private JPanel colorRow(String title, JButton swatchBtn) {
        JPanel row = new JPanel(new java.awt.BorderLayout(8, 0));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        row.add(new JLabel(title), java.awt.BorderLayout.CENTER);
        row.add(swatchBtn, java.awt.BorderLayout.EAST);
        return row;
    }

    private JButton swatch() {
        JButton b = new JButton();
        b.setPreferredSize(new Dimension(36, 22));
        b.setBorder(BorderFactory.createLineBorder(Palette.BORDER, 1));
        return b;
    }

    private void pickSignalColor(int index) {
        Color current = Palette.SIGNAL[index % Palette.SIGNAL.length];
        Color picked = JColorChooser.showDialog(this, "Цвет цепочки сигнала №" + (index + 1), current);
        if (picked == null) {
            return;
        }
        List<Integer> cols = new ArrayList<>();
        for (Color c : Palette.SIGNAL) {
            cols.add(c.getRGB() & 0xFFFFFF);
        }
        while (cols.size() <= index) {
            cols.add(Palette.defaultSignalColors()[cols.size() % Palette.defaultSignalColors().length].getRGB() & 0xFFFFFF);
        }
        cols.set(index, picked.getRGB() & 0xFFFFFF);
        UserProfile p = settings.activeProfile();
        settings.updateActiveProfileColors(p.getPhase1Color(), p.getPhase2Color(), p.getPhase3Color(),
                p.getPhaseNoneColor(), p.getAccentColor(), cols);
        Palette.applyProfile(settings.activeProfile());
        refreshSwatches();
    }

    private void refreshProfileCombo() {
        DefaultComboBoxModel<UserProfile> m = new DefaultComboBoxModel<>();
        for (UserProfile p : settings.getSettings().getProfiles()) {
            m.addElement(p);
        }
        profileCombo.setModel(m);
        profileCombo.setSelectedItem(settings.activeProfile());
        refreshPreferencesViewCombo();
    }

    private void refreshSwatches() {
        phase1Swatch.setBackground(Palette.PHASE1);
        phase2Swatch.setBackground(Palette.PHASE2);
        phase3Swatch.setBackground(Palette.PHASE3);
        phaseNoneSwatch.setBackground(Palette.PHASE_NONE);
        accentSwatch.setBackground(Palette.ACCENT);
        receiverCardSwatch.setBackground(Palette.RECEIVER_CARD);
        for (int i = 0; i < signalSwatches.size(); i++) {
            signalSwatches.get(i).setBackground(Palette.signalColor(i));
        }
        for (InterfaceRole role : InterfaceRole.values()) {
            Color color = schemaRoleLineColor(role);
            schemaRoleLineSwatches.get(role).setBackground(color);
        }

        phase1Swatch.removeActionListener(phase1Listener);
        phase1Listener = e -> applySingle(1);
        phase1Swatch.addActionListener(phase1Listener);

        phase2Swatch.removeActionListener(phase2Listener);
        phase2Listener = e -> applySingle(2);
        phase2Swatch.addActionListener(phase2Listener);

        phase3Swatch.removeActionListener(phase3Listener);
        phase3Listener = e -> applySingle(3);
        phase3Swatch.addActionListener(phase3Listener);

        phaseNoneSwatch.removeActionListener(phaseNoneListener);
        phaseNoneListener = e -> applySingle(0);
        phaseNoneSwatch.addActionListener(phaseNoneListener);

        accentSwatch.removeActionListener(accentListener);
        accentListener = e -> applyAccent();
        accentSwatch.addActionListener(accentListener);

        receiverCardSwatch.removeActionListener(receiverCardListener);
        receiverCardListener = e -> applyReceiverCardColor();
        receiverCardSwatch.addActionListener(receiverCardListener);
    }

    private java.awt.event.ActionListener phase1Listener;
    private java.awt.event.ActionListener phase2Listener;
    private java.awt.event.ActionListener phase3Listener;
    private java.awt.event.ActionListener phaseNoneListener;
    private java.awt.event.ActionListener accentListener;
    private java.awt.event.ActionListener receiverCardListener;

    private void applySingle(int phase) {
        Color current = Palette.phaseColor(phase);
        Color picked = JColorChooser.showDialog(this,
                phase == 0 ? "Цвет блока без фазы" : "Цвет фазы L" + phase, current);
        if (picked == null) {
            return;
        }
        UserProfile p = settings.activeProfile();
        Integer p1 = phase == 1 ? rgb(picked) : p.getPhase1Color();
        Integer p2 = phase == 2 ? rgb(picked) : p.getPhase2Color();
        Integer p3 = phase == 3 ? rgb(picked) : p.getPhase3Color();
        Integer pn = phase == 0 ? rgb(picked) : p.getPhaseNoneColor();
        settings.updateActiveProfileColors(p1, p2, p3, pn, p.getAccentColor(), p.getSignalColors());
        Palette.applyProfile(settings.activeProfile());
        refreshSwatches();
    }

    private void applyAccent() {
        Color picked = JColorChooser.showDialog(this, "Акцентный цвет", Palette.ACCENT);
        if (picked == null) {
            return;
        }
        UserProfile p = settings.activeProfile();
        settings.updateActiveProfileColors(p.getPhase1Color(), p.getPhase2Color(), p.getPhase3Color(),
                p.getPhaseNoneColor(), rgb(picked), p.getSignalColors());
        Palette.applyProfile(settings.activeProfile());
        refreshSwatches();
    }

    /** Цвет карт на виде «Приёмные карты» (docs/receiver-cards/PLAN.md, 6.4): отдельный от цветов фаз и портов, чтобы
     *  карта читалась на экране рядом с цепочками. Хранится в профиле, применяется сразу. */
    private void applyReceiverCardColor() {
        Color picked = JColorChooser.showDialog(this, "Цвет приёмных карт", Palette.RECEIVER_CARD);
        if (picked == null) {
            return;
        }
        settings.setReceiverCardColor(rgb(picked));
        Palette.applyProfile(settings.activeProfile());
        refreshSwatches();
    }

    private Color schemaRoleLineColor(InterfaceRole role) {
        Integer rgb = settings.activeProfile().getSchemaRoleLineColor(role);
        Color fallback = SchemaStyle.defaultScreenRoleLineColors().get(role);
        return rgb != null ? new Color(rgb) : fallback != null ? fallback : Palette.MUTED;
    }

    private void pickSchemaRoleLineColor(InterfaceRole role) {
        Color picked = JColorChooser.showDialog(this, "Цвет связи: " + role.getLabel(), schemaRoleLineColor(role));
        if (picked != null) {
            settings.setSchemaRoleLineColor(role, rgb(picked));
            refreshSwatches();
        }
    }

    private static Integer rgb(Color c) {
        return c.getRGB() & 0xFFFFFF;
    }
}
