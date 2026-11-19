package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.WireHopStyle;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Window;
import java.io.File;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Диалог «Предпочтения»: поведенческие переключатели интерфейса, не связанные
 * с цветом или горячими клавишами (см. {@link PersonalizationDialog} — цвета/
 * профили, {@link HotkeysDialog} — горячие клавиши) — вынесены в отдельное
 * окошко, чтобы каждый раздел персонализации открывался и настраивался
 * независимо от остальных.
 *
 * <p>Одни и те же настройки показываются в одной из двух РАСКЛАДОК; выбор —
 * профильный флаг {@code UserProfile.preferencesMatrixView}, который
 * переключается ВЫПАДАЮЩИМ СПИСКОМ в окне «цвета и профили»
 * ({@link PersonalizationDialog}), не здесь:</p>
 *
 * <ul>
 *   <li><b>Список по этапам</b> (по умолчанию) — группы «Общие», «Сигнал»,
 *   «Питание», «Генерация масок», «Синхронизация» стопкой сверху вниз. Внутри
 *   «Сигнал»/«Питание» — зеркальные пары одних и тех же переключателей; название
 *   группы уже задаёт этап, поэтому подписи чекбоксов НЕ повторяют «Сигнал:»/
 *   «Питание:» в начале.</li>
 *   <li><b>Матрица «функция × этап»</b> — таблица: строка = настройка, колонки
 *   «Общие»/«Сигнал»/«Питание», в ячейке либо чекбокс, либо «—» там, где этап к
 *   настройке неприменим. Зеркальные пары сигнал/питание физически стоят в одной
 *   строке — сразу видно, что это одна настройка дважды, а не два разных вопроса.
 *   «Сквозные» настройки (защита от дурака, узел-как-схема, форма мостиков
 *   дропдауном, форма экрана окном) занимают строку целиком; настройки со своей
 *   кнопкой/полем (логотип масок, папка экспорта, адрес сервера) — строками-span
 *   внизу.</li>
 * </ul>
 *
 * <p>Матрица может не вмещаться в стандартную ширину окна — окно тогда просто
 * растягивается под неё ({@link #pack()} после смены раскладки).</p>
 */
public class PreferencesDialog extends JDialog {

    /** Ширина колонок этапов в матрице — чтобы «—» и чекбоксы стояли ровными столбцами. */
    private static final int STAGE_COL_W = 74;
    /** Маркер ячейки матрицы «этот этап к настройке неприменим» — рисуется как «—». */
    private static final Object DASH = new Object();

    private final SettingsManager settings;

    // Переключатели создаются один раз в createControls() и живут в обеих раскладках.
    JCheckBox previewWidgetCheck;
    JCheckBox canvasSnapToCenterCheck;
    JCheckBox stageVizGizmoCheck;
    JSpinner snapThresholdSpinner;
    JSpinner snapStrengthSpinner;
    JCheckBox foolProofWiringCheck;
    JCheckBox schemaScreensAsWiringCheck;
    JComboBox<com.vjstb.ledscheme.settings.ScreenEntrySide> signalScreenEntryCombo;
    JComboBox<com.vjstb.ledscheme.settings.ScreenEntrySide> powerScreenEntryCombo;
    JComboBox<WireHopStyle> wireHopStyleCombo;
    /** Гасит слушатель комбобокса на время программной установки значения в
     *  {@link #refresh()} — иначе {@code setSelectedItem} сам дёрнул бы сеттер
     *  настроек (у {@code JComboBox}, в отличие от {@code JCheckBox.setSelected},
     *  это событие летит). */
    private boolean refreshingWireHop;
    JSpinner schemaRouteStubSpinner;
    JSpinner schemaLabelPaddingSpinner;
    JLabel exportRootFolderLabel;
    JCheckBox signalSocketWiringCheck;
    JCheckBox signalChainEndpointSocketsCheck;
    JCheckBox signalSchemaAutoPopulateCheck;
    JCheckBox signalSceneStatsCheck;
    JCheckBox powerSocketWiringCheck;
    JCheckBox powerChainEndpointSocketsCheck;
    JCheckBox powerSchemaAutoPopulateCheck;
    JCheckBox powerSceneStatsCheck;
    JCheckBox loadTrackingCheck;
    JCheckBox powerUnitKwCheck;
    JCheckBox exportLoadRingsCheck;
    JLabel maskLogoPathLabel;
    JTextField syncServerUrlField;

    // Ориентация узла по умолчанию/раскрытие незанятых групп (docs/schema-ports-
    // rework/PLAN.md, задача T3.3) — заменяют собой прежние signalConnectorsVertical
    // Check/signalConnectorDisplayModeCheck (см. UserProfile — те теперь только
    // СОВМЕСТИМЫЙ фасад поверх этих настоящих полей, читать/писать напрямую).
    JComboBox<com.vjstb.ledscheme.model.NodeOrientation> signalOrientationCombo;
    JComboBox<com.vjstb.ledscheme.model.NodeOrientation> powerOrientationCombo;
    JComboBox<com.vjstb.ledscheme.settings.GroupDisplayMode> signalGroupDisplayCombo;
    JComboBox<com.vjstb.ledscheme.settings.GroupDisplayMode> powerGroupDisplayCombo;

    // Модульные экраны (docs/receiver-cards/PLAN.md, 6.4, D14/D15): шаблон обозначения номера модуля и порядок
    // нумерации приёмных карт (им же нумеруются блоки питания). Только «Сигнал»: вид «Приёмные карты» живёт там.
    JComboBox<String> moduleNumberFormatCombo;
    JComboBox<com.vjstb.ledscheme.model.ReceiverCardNumbering> receiverCardNumberingCombo;
    private boolean refreshingReceiverPrefs;

    // Строки-панели (кнопки/спиннеры/поле/дропдаун) — тоже общие для обеих раскладок.
    JPanel snapRow;
    JPanel wireHopRow;
    JPanel schemaRouteStubRow;
    JPanel schemaLabelPaddingRow;
    JPanel exportRow;
    JPanel logoRow;
    JPanel syncRow;

    /** Все чекбоксы разом — для {@link #restoreLabels()} / {@link #stripLabels()}. */
    private JCheckBox[] allChecks;

    private JPanel bodyHost;
    /** Раскладка, под которую сейчас собрано тело окна — чтобы пересобирать только при смене. */
    private boolean lastMatrixView;

    /** Режим «встроенных элементов»: окно не показывается и не собирает своё тело, его элементы управления забирает
     *  единое окно {@link SettingsDialog} (ветка dev_settings, docs/dev-settings/PLAN.md). */
    private final boolean embedded;

    public PreferencesDialog(Window owner, SettingsManager settings) {
        this(owner, settings, false);
    }

    PreferencesDialog(Window owner, SettingsManager settings, boolean embedded) {
        super(owner, UiText.get("preferencesDialog", "prefs.title"), ModalityType.MODELESS);
        this.settings = settings;
        this.embedded = embedded;
        // Реагируем на внешние изменения настроек: смену активного профиля, правку
        // тех же чекбоксов из другого окна персонализации И смену раскладки
        // список/матрица дропдауном в окне «цвета и профили».
        settings.addListener(this::onSettingsChanged);

        createControls();
        if (embedded) {
            stripLabels();
            applySocketDependentEnablement();
            refresh();
            return;
        }

        bodyHost = new JPanel(new BorderLayout());
        bodyHost.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));

        JPanel closeRow = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton close = new JButton(UiText.get("preferencesDialog", "close"));
        close.addActionListener(e -> dispose());
        closeRow.add(close);

        JPanel root = new JPanel(new BorderLayout());
        root.add(bodyHost, BorderLayout.CENTER);
        root.add(closeRow, BorderLayout.SOUTH);
        setContentPane(root);

        rebuildBody();
        setLocationRelativeTo(owner);
    }

    // ==================================================================
    //  Создание элементов управления (один раз)
    // ==================================================================

    private void createControls() {
        previewWidgetCheck = check(UiText.get("preferencesDialog", "prefs.overview"),
                settings.activeProfile().isPreviewWidgetEnabled(),
                UiText.get("preferencesDialog", "prefs.overview.tip"),
                settings::setPreviewWidgetEnabled);

        canvasSnapToCenterCheck = check(UiText.get("preferencesDialog", "prefs.snap"),
                settings.activeProfile().isCanvasSnapToCenter(),
                UiText.get("preferencesDialog", "prefs.snap.tip"),
                settings::setCanvasSnapToCenter);

        stageVizGizmoCheck = check(UiText.get("preferencesDialog", "prefs.gizmo"),
                settings.activeProfile().isStageVizGizmo(),
                UiText.get("preferencesDialog", "prefs.gizmo.tip"),
                settings::setStageVizGizmo);

        snapRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        snapRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        snapRow.setToolTipText(UiText.get("preferencesDialog", "prefs.snapControls.tip"));
        snapRow.add(new JLabel(UiText.get("preferencesDialog", "prefs.snapDistance")));
        snapThresholdSpinner = new JSpinner(
                new SpinnerNumberModel(settings.activeProfile().getSnapThresholdPx(), 2, 40, 1));
        snapThresholdSpinner.addChangeListener(e ->
                settings.setSnapThresholdPx((Integer) snapThresholdSpinner.getValue()));
        MathFields.enableExpressions(snapThresholdSpinner);
        snapRow.add(snapThresholdSpinner);
        snapRow.add(new JLabel(UiText.get("preferencesDialog", "prefs.snapStrength")));
        snapStrengthSpinner = new JSpinner(
                new SpinnerNumberModel(settings.activeProfile().getSnapStrengthPercent(), 10, 100, 5));
        snapStrengthSpinner.addChangeListener(e ->
                settings.setSnapStrengthPercent((Integer) snapStrengthSpinner.getValue()));
        MathFields.enableExpressions(snapStrengthSpinner);
        snapRow.add(snapStrengthSpinner);

        foolProofWiringCheck = check(UiText.get("preferencesDialog", "prefs.guard"),
                settings.activeProfile().isFoolProofWiringEnabled(),
                UiText.get("preferencesDialog", "prefs.guard.tip"),
                settings::setFoolProofWiringEnabled);

        schemaScreensAsWiringCheck = check(UiText.get("preferencesDialog", "prefs.screenNode"),
                settings.activeProfile().isSchemaScreensAsWiringDiagram(),
                UiText.get("preferencesDialog", "prefs.screenNode.tip"),
                settings::setSchemaScreensAsWiringDiagram);

        String entryTip = UiText.get("preferencesDialog", "prefs.entry.tip");
        signalScreenEntryCombo = screenEntryCombo(
                settings.activeProfile().getSchemaScreenEntrySide(com.vjstb.ledscheme.model.SchemaMode.SIGNAL), entryTip,
                side -> settings.setSchemaScreenEntrySide(com.vjstb.ledscheme.model.SchemaMode.SIGNAL, side));
        powerScreenEntryCombo = screenEntryCombo(
                settings.activeProfile().getSchemaScreenEntrySide(com.vjstb.ledscheme.model.SchemaMode.POWER), entryTip,
                side -> settings.setSchemaScreenEntrySide(com.vjstb.ledscheme.model.SchemaMode.POWER, side));

        wireHopRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        wireHopRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        wireHopRow.setToolTipText(UiText.get("preferencesDialog", "prefs.crossing.tip"));
        wireHopRow.add(new JLabel(UiText.get("preferencesDialog", "prefs.crossing")));
        wireHopStyleCombo = SettingsChoices.combo(WireHopStyle.values());
        wireHopStyleCombo.setSelectedItem(settings.activeProfile().getSchemaWireHopStyle());
        wireHopStyleCombo.addActionListener(e -> {
            if (!refreshingWireHop) {
                settings.setSchemaWireHopStyle((WireHopStyle) wireHopStyleCombo.getSelectedItem());
            }
        });
        wireHopRow.add(wireHopStyleCombo);

        // «Оформление общей схемы» и «Способ отрисовки общей схемы» переехали в
        // Персонализация → «Цвета и профили…» (пожелание пользователя 2026-09-18)
        // — см. PersonalizationDialog#buildSchemaAppearanceRow: это, как и цвета,
        // выбор ВНЕШНЕГО ВИДА, логично держать рядом с остальной персонализацией
        // профиля, а не в поведенческих переключателях. Само значение всё ещё в
        // UserProfile (schemaStylePreset/schemaRenderMode) — переехало только окно.

        // Длина уса связи общей схемы (пожелание пользователя 2026-09-18: раньше
        // была жёстко зашита в OrthogonalRouter (12px), из-за чего последний
        // поворот перед гнездом визуально "жался" к самому блоку) — тот же паттерн
        // спиннера, что и snapRow выше.
        schemaRouteStubRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        schemaRouteStubRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        schemaRouteStubRow.setToolTipText(UiText.get("preferencesDialog", "prefs.stub.tip"));
        schemaRouteStubRow.add(new JLabel(UiText.get("preferencesDialog", "prefs.stub")));
        schemaRouteStubSpinner = new JSpinner(
                new SpinnerNumberModel(settings.activeProfile().getSchemaRouteStubPx(), 0, 200, 2));
        schemaRouteStubSpinner.addChangeListener(e ->
                settings.setSchemaRouteStubPx((Integer) schemaRouteStubSpinner.getValue()));
        MathFields.enableExpressions(schemaRouteStubSpinner);
        schemaRouteStubRow.add(schemaRouteStubSpinner);

        // Отступ текста от края блока/гнезда на общей схеме (запрос пользователя
        // "добавь параметр этих отступов в предпочтения") — тот же паттерн
        // спиннера, что и schemaRouteStubRow выше; используется и в MODERN
        // (SchemaCanvasPanel#drawBay/#drawPin), и в CLASSIC режиме отрисовки.
        schemaLabelPaddingRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        schemaLabelPaddingRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        schemaLabelPaddingRow.setToolTipText(UiText.get("preferencesDialog", "prefs.padding.tip"));
        schemaLabelPaddingRow.add(new JLabel(UiText.get("preferencesDialog", "prefs.padding")));
        schemaLabelPaddingSpinner = new JSpinner(
                new SpinnerNumberModel(settings.activeProfile().getSchemaLabelPaddingPx(), 0, 20, 1));
        schemaLabelPaddingSpinner.addChangeListener(e ->
                settings.setSchemaLabelPaddingPx((Integer) schemaLabelPaddingSpinner.getValue()));
        MathFields.enableExpressions(schemaLabelPaddingSpinner);
        schemaLabelPaddingRow.add(schemaLabelPaddingSpinner);

        exportRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        exportRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        exportRow.setToolTipText(UiText.get("preferencesDialog", "prefs.exportFolder.tip"));
        JButton exportChooseBtn = new JButton(UiText.get("preferencesDialog", "exportFolder"));
        exportChooseBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            fc.setDialogTitle(UiText.get("preferencesDialog", "prefs.exportFolder.choose"));
            String current = settings.activeProfile().getExportRootFolder();
            if (current != null && !current.isBlank()) {
                fc.setCurrentDirectory(new File(current));
            }
            if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
                settings.setExportRootFolder(fc.getSelectedFile().getAbsolutePath());
            }
        });
        JButton exportClearBtn = new JButton(UiText.get("preferencesDialog", "reset.action"));
        exportClearBtn.addActionListener(e -> settings.setExportRootFolder(null));
        exportRootFolderLabel = new JLabel();
        exportRow.add(exportChooseBtn);
        exportRow.add(exportClearBtn);
        exportRow.add(exportRootFolderLabel);

        signalSocketWiringCheck = check(
                UiText.get("preferencesDialog", "prefs.socket"),
                settings.activeProfile().isSignalSocketWiringEnabled(),
                UiText.get("preferencesDialog", "prefs.socket.tip"),
                v -> {
                    settings.setSignalSocketWiringEnabled(v);
                    applySocketDependentEnablement();
                });

        signalOrientationCombo = orientationCombo(settings.activeProfile().getSignalDefaultOrientation(),
                UiText.get("preferencesDialog", "prefs.orientation.tip"),
                settings::setSignalDefaultOrientation);
        signalGroupDisplayCombo = groupDisplayCombo(settings.activeProfile().getSignalGroupDisplay(),
                UiText.get("preferencesDialog", "prefs.groups.tip"),
                settings::setSignalGroupDisplay);

        signalChainEndpointSocketsCheck = check(
                UiText.get("preferencesDialog", "prefs.endpoints"),
                settings.activeProfile().isSignalChainEndpointSocketsEnabled(),
                UiText.get("preferencesDialog", "prefs.endpoints.tip"),
                settings::setSignalChainEndpointSocketsEnabled);

        signalSchemaAutoPopulateCheck = check(
                UiText.get("preferencesDialog", "prefs.signalPopulate"),
                settings.activeProfile().isSignalSchemaAutoPopulateEnabled(),
                UiText.get("preferencesDialog", "prefs.signalPopulate.tip"),
                settings::setSignalSchemaAutoPopulateEnabled);

        signalSceneStatsCheck = check(UiText.get("preferencesDialog", "prefs.stats"),
                settings.activeProfile().isSignalSceneStatsEnabled(),
                UiText.get("preferencesDialog", "prefs.stats.tip"),
                settings::setSignalSceneStatsEnabled);

        powerSocketWiringCheck = check(
                UiText.get("preferencesDialog", "prefs.socket"),
                settings.activeProfile().isPowerSocketWiringEnabled(),
                UiText.get("preferencesDialog", "prefs.powerSocket.tip"),
                v -> {
                    settings.setPowerSocketWiringEnabled(v);
                    applySocketDependentEnablement();
                });

        powerOrientationCombo = orientationCombo(settings.activeProfile().getPowerDefaultOrientation(),
                UiText.get("preferencesDialog", "prefs.powerCopy.tip"),
                settings::setPowerDefaultOrientation);
        powerGroupDisplayCombo = groupDisplayCombo(settings.activeProfile().getPowerGroupDisplay(),
                UiText.get("preferencesDialog", "prefs.powerCopy.tip"),
                settings::setPowerGroupDisplay);

        powerChainEndpointSocketsCheck = check(
                UiText.get("preferencesDialog", "prefs.endpoints"),
                settings.activeProfile().isPowerChainEndpointSocketsEnabled(),
                UiText.get("preferencesDialog", "prefs.powerEndpoints.tip"),
                settings::setPowerChainEndpointSocketsEnabled);

        powerSchemaAutoPopulateCheck = check(
                UiText.get("preferencesDialog", "prefs.powerPopulate"),
                settings.activeProfile().isPowerSchemaAutoPopulateEnabled(),
                UiText.get("preferencesDialog", "prefs.powerPopulate.tip"),
                settings::setPowerSchemaAutoPopulateEnabled);

        powerSceneStatsCheck = check(UiText.get("preferencesDialog", "prefs.stats"),
                settings.activeProfile().isPowerSceneStatsEnabled(),
                UiText.get("preferencesDialog", "prefs.powerStats.tip"),
                settings::setPowerSceneStatsEnabled);

        loadTrackingCheck = check(UiText.get("preferencesDialog", "prefs.load"),
                settings.activeProfile().isLoadTrackingEnabled(),
                UiText.get("preferencesDialog", "prefs.load.tip"),
                settings::setLoadTrackingEnabled);

        exportLoadRingsCheck = check(UiText.get("preferencesDialog", "prefs.rings"),
                settings.activeProfile().isExportLoadRingsEnabled(),
                UiText.get("preferencesDialog", "prefs.rings.tip"),
                settings::setExportLoadRingsEnabled);

        powerUnitKwCheck = check(UiText.get("preferencesDialog", "prefs.kilowatts"),
                settings.activeProfile().isPowerUnitKw(),
                UiText.get("preferencesDialog", "prefs.kilowatts.tip"),
                settings::setPowerUnitKw);

        buildReceiverCardPrefs();

        logoRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        logoRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        logoRow.setToolTipText(UiText.get("preferencesDialog", "prefs.logo.tip"));
        JButton logoBtn = new JButton(UiText.get("preferencesDialog", "logo"));
        logoBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setDialogTitle(UiText.get("preferencesDialog", "prefs.logo.choose"));
            fc.setFileFilter(new FileNameExtensionFilter(UiText.get("preferencesDialog", "prefs.logo.filter"),
                    "png", "jpg", "jpeg", "gif", "bmp"));
            String current = settings.activeProfile().getMaskLogoImagePath();
            if (current != null) {
                fc.setSelectedFile(new File(current));
            }
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                settings.setMaskLogoImagePath(fc.getSelectedFile().getAbsolutePath());
            }
        });
        JButton logoClearBtn = new JButton(UiText.get("preferencesDialog", "remove"));
        logoClearBtn.addActionListener(e -> settings.setMaskLogoImagePath(null));
        maskLogoPathLabel = new JLabel();
        logoRow.add(logoBtn);
        logoRow.add(logoClearBtn);
        logoRow.add(maskLogoPathLabel);

        syncRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        syncRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        syncRow.setToolTipText(UiText.get("preferencesDialog", "prefs.server.tip"));
        syncRow.add(new JLabel(UiText.get("preferencesDialog", "prefs.server")));
        syncServerUrlField = new JTextField(24);
        Runnable commit = () -> {
            String text = syncServerUrlField.getText().trim();
            settings.setSyncServerUrlOverride(text.isEmpty() ? null : text);
        };
        syncServerUrlField.addActionListener(e -> commit.run());
        syncServerUrlField.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                commit.run();
            }
        });
        syncRow.add(syncServerUrlField);

        allChecks = new JCheckBox[] {
                previewWidgetCheck, canvasSnapToCenterCheck, stageVizGizmoCheck, foolProofWiringCheck,
                schemaScreensAsWiringCheck, signalSocketWiringCheck,
                signalChainEndpointSocketsCheck,
                signalSchemaAutoPopulateCheck, signalSceneStatsCheck, powerSocketWiringCheck,
                powerChainEndpointSocketsCheck,
                powerSchemaAutoPopulateCheck, powerSceneStatsCheck, loadTrackingCheck, exportLoadRingsCheck,
                powerUnitKwCheck,
        };
    }

    /**
     * Настройки вида «Приёмные карты». «Обозначение номера модуля» — редактируемый список шаблонов: {@code {n}} —
     * номер выхода карты, {@code {card}} — её имя («К3»); в списке показан пример результата, а свой текст можно
     * вписать вручную («J{n}», «Вых. {n}»). Шаблон без {@code {n}} дал бы всем модулям одну и ту же подпись, поэтому
     * такой не сохраняется. «Нумерация приёмных карт» — порядок имён К1…КN (тем же порядком нумеруются БП1…БПn).
     */
    private void buildReceiverCardPrefs() {
        moduleNumberFormatCombo = new JComboBox<>(new String[]{"{n}", "J{n}", "P{n}", "{card}.{n}"});
        moduleNumberFormatCombo.setEditable(true);
        moduleNumberFormatCombo.setSelectedItem(settings.activeProfile().getModuleNumberFormat());
        moduleNumberFormatCombo.setToolTipText(UiText.get("preferencesDialog", "prefs.moduleFormat.tip"));
        moduleNumberFormatCombo.setAlignmentX(Component.LEFT_ALIGNMENT);
        moduleNumberFormatCombo.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index,
                                                          boolean sel, boolean focus) {
                String f = String.valueOf(value);
                String shown = f + "   →   " + com.vjstb.ledscheme.service.ModuleNumbering.label(f, UiText.get("preferencesDialog", "prefs.cardExample"), 1) + ", "
                        + com.vjstb.ledscheme.service.ModuleNumbering.label(f, UiText.get("preferencesDialog", "prefs.cardExample"), 2) + ", …";
                return super.getListCellRendererComponent(list, shown, index, sel, focus);
            }
        });
        Runnable commit = () -> {
            if (refreshingReceiverPrefs) {
                return;
            }
            Object item = moduleNumberFormatCombo.getEditor().getItem();
            String text = item == null ? "" : item.toString().trim();
            if (text.isEmpty()) {
                text = com.vjstb.ledscheme.settings.UserProfile.DEFAULT_MODULE_NUMBER_FORMAT;
            }
            if (!text.contains("{n}")) {
                JOptionPane.showMessageDialog(this, UiText.get("preferencesDialog", "prefs.moduleFormat.invalid"), UiText.get("preferencesDialog", "moduleFormat"), JOptionPane.WARNING_MESSAGE);
                refreshingReceiverPrefs = true;
                moduleNumberFormatCombo.setSelectedItem(settings.activeProfile().getModuleNumberFormat());
                refreshingReceiverPrefs = false;
                return;
            }
            if (!text.equals(settings.activeProfile().getModuleNumberFormat())) {
                settings.setModuleNumberFormat(text);
            }
        };
        moduleNumberFormatCombo.addActionListener(e -> commit.run());
        moduleNumberFormatCombo.getEditor().getEditorComponent().addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                commit.run();
            }
        });

        receiverCardNumberingCombo = SettingsChoices.combo(com.vjstb.ledscheme.model.ReceiverCardNumbering.values());
        receiverCardNumberingCombo.setSelectedItem(settings.activeProfile().getReceiverCardNumbering());
        receiverCardNumberingCombo.setToolTipText(UiText.get("preferencesDialog", "prefs.numbering.tip"));
        receiverCardNumberingCombo.setAlignmentX(Component.LEFT_ALIGNMENT);
        receiverCardNumberingCombo.addActionListener(e -> {
            if (!refreshingReceiverPrefs) {
                settings.setReceiverCardNumbering(
                        (com.vjstb.ledscheme.model.ReceiverCardNumbering) receiverCardNumberingCombo.getSelectedItem());
            }
        });
    }

    /** Общий конструктор чекбокса: подпись хранится в client-property, чтобы матрица
     *  могла её временно снять (текст уходит в первую колонку таблицы), а список —
     *  вернуть. */
    private JCheckBox check(String text, boolean selected, String tooltip, Consumer<Boolean> apply) {
        JCheckBox c = new JCheckBox(text, selected);
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        c.setToolTipText(tooltip);
        c.putClientProperty("fullText", text);
        c.addActionListener(e -> apply.accept(c.isSelected()));
        return c;
    }

    /** Тот же приём гашения слушателя на программную установку, что {@link
     *  #refreshingWireHop} — один общий флаг на
     *  все четыре новых дропдауна ({@link #signalOrientationCombo}/{@link
     *  #powerOrientationCombo}/{@link #signalGroupDisplayCombo}/{@link
     *  #powerGroupDisplayCombo}), т.к. {@link #refresh()} всегда переустанавливает
     *  их все разом (docs/schema-ports-rework/PLAN.md, задача T3.3). */
    private boolean refreshingSchemaLayoutCombos;

    private JComboBox<com.vjstb.ledscheme.model.NodeOrientation> orientationCombo(
            com.vjstb.ledscheme.model.NodeOrientation selected, String tooltip,
            Consumer<com.vjstb.ledscheme.model.NodeOrientation> apply) {
        JComboBox<com.vjstb.ledscheme.model.NodeOrientation> combo =
                new JComboBox<>(com.vjstb.ledscheme.model.NodeOrientation.values());
        combo.setSelectedItem(selected);
        combo.setToolTipText(tooltip);
        combo.setAlignmentX(Component.LEFT_ALIGNMENT);
        combo.addActionListener(e -> {
            if (!refreshingSchemaLayoutCombos) {
                apply.accept((com.vjstb.ledscheme.model.NodeOrientation) combo.getSelectedItem());
            }
        });
        return combo;
    }

    private JComboBox<com.vjstb.ledscheme.settings.GroupDisplayMode> groupDisplayCombo(
            com.vjstb.ledscheme.settings.GroupDisplayMode selected, String tooltip,
            Consumer<com.vjstb.ledscheme.settings.GroupDisplayMode> apply) {
        JComboBox<com.vjstb.ledscheme.settings.GroupDisplayMode> combo =
                SettingsChoices.combo(com.vjstb.ledscheme.settings.GroupDisplayMode.values());
        combo.setSelectedItem(selected);
        combo.setToolTipText(tooltip);
        combo.setAlignmentX(Component.LEFT_ALIGNMENT);
        combo.addActionListener(e -> {
            if (!refreshingSchemaLayoutCombos) {
                apply.accept((com.vjstb.ledscheme.settings.GroupDisplayMode) combo.getSelectedItem());
            }
        });
        return combo;
    }

    private JComboBox<com.vjstb.ledscheme.settings.ScreenEntrySide> screenEntryCombo(com.vjstb.ledscheme.settings.ScreenEntrySide selected, String tooltip,
            Consumer<com.vjstb.ledscheme.settings.ScreenEntrySide> apply) {
        JComboBox<com.vjstb.ledscheme.settings.ScreenEntrySide> combo = SettingsChoices.combo(com.vjstb.ledscheme.settings.ScreenEntrySide.values());
        combo.setSelectedItem(selected);
        combo.setToolTipText(tooltip);
        combo.setAlignmentX(Component.LEFT_ALIGNMENT);
        combo.addActionListener(e -> {
            if (!refreshingSchemaLayoutCombos) {
                apply.accept((com.vjstb.ledscheme.settings.ScreenEntrySide) combo.getSelectedItem());
            }
        });
        return combo;
    }

    /** Строка «подпись + дропдаун» для списка по этапам — сам дропдаун (см. {@link
     *  #orientationCombo}/{@link #groupDisplayCombo}) переиспользуется и в матрице
     *  ({@link #buildMatrixBody()}), там БЕЗ подписи (у ячейки уже есть своя, см.
     *  {@link #triple}) — тот же приём, что {@link #wireHopRow}, только строится
     *  заново при каждой пересборке списка, а не хранится полем, т.к. подпись тут
     *  не нужна матрице. */
    private JPanel comboRow(String label, JComponent combo) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.add(new JLabel(label));
        row.add(combo);
        return row;
    }

    private void restoreLabels() {
        for (JCheckBox c : allChecks) {
            c.setText((String) c.getClientProperty("fullText"));
        }
    }

    void stripLabels() {
        for (JCheckBox c : allChecks) {
            c.setText("");
        }
    }

    // ==================================================================
    //  Пересборка тела окна при смене раскладки
    // ==================================================================

    private void onSettingsChanged() {
        if (embedded) {
            refresh();
            return;
        }
        if (settings.activeProfile().isPreferencesMatrixView() != lastMatrixView) {
            rebuildBody();
        } else {
            refresh();
        }
    }

    private void rebuildBody() {
        lastMatrixView = settings.activeProfile().isPreferencesMatrixView();
        bodyHost.removeAll();
        bodyHost.add(lastMatrixView ? buildMatrixBody() : buildListBody(), BorderLayout.CENTER);
        refresh();
        bodyHost.revalidate();
        bodyHost.repaint();
        pack();
    }

    // ==================================================================
    //  Раскладка 1 — список по этапам
    // ==================================================================

    private JComponent buildListBody() {
        restoreLabels();
        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));

        content.add(UiKit.section(UiText.get("preferencesDialog", "general.plural"), stack(previewWidgetCheck, canvasSnapToCenterCheck, stageVizGizmoCheck, snapRow,
                foolProofWiringCheck, schemaScreensAsWiringCheck, wireHopRow,
                schemaRouteStubRow, schemaLabelPaddingRow, exportRow)));
        content.add(Box.createVerticalStrut(8));
        content.add(UiKit.section(UiText.get("preferencesDialog", "signal"), stack(signalSocketWiringCheck,
                comboRow(UiText.get("preferencesDialog", "prefs.orientation"), signalOrientationCombo),
                comboRow(UiText.get("preferencesDialog", "prefs.groups"), signalGroupDisplayCombo),
                comboRow(UiText.get("preferencesDialog", "prefs.entry"), signalScreenEntryCombo),
                signalChainEndpointSocketsCheck, signalSchemaAutoPopulateCheck,
                signalSceneStatsCheck,
                comboRow(UiText.get("preferencesDialog", "prefs.moduleFormat"), moduleNumberFormatCombo),
                comboRow(UiText.get("preferencesDialog", "prefs.numbering"), receiverCardNumberingCombo))));
        content.add(Box.createVerticalStrut(8));
        content.add(UiKit.section(UiText.get("preferencesDialog", "power"), stack(powerSocketWiringCheck,
                comboRow(UiText.get("preferencesDialog", "prefs.orientation"), powerOrientationCombo),
                comboRow(UiText.get("preferencesDialog", "prefs.groups"), powerGroupDisplayCombo),
                comboRow(UiText.get("preferencesDialog", "prefs.entry"), powerScreenEntryCombo),
                powerChainEndpointSocketsCheck, powerSchemaAutoPopulateCheck,
                powerSceneStatsCheck, loadTrackingCheck, exportLoadRingsCheck, powerUnitKwCheck)));
        content.add(Box.createVerticalStrut(8));
        content.add(UiKit.section(UiText.get("preferencesDialog", "masks"), stack(logoRow)));
        content.add(Box.createVerticalStrut(8));
        content.add(UiKit.section(UiText.get("preferencesDialog", "sync.section"), stack(syncRow)));

        return content;
    }

    /** Вертикальный бокс из переданных компонентов, все выровнены по левому краю. */
    private JPanel stack(JComponent... items) {
        JPanel body = UiKit.vbox();
        body.setAlignmentX(Component.LEFT_ALIGNMENT);
        for (JComponent c : items) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            body.add(c);
        }
        return body;
    }

    // ==================================================================
    //  Раскладка 2 — матрица «функция × этап»
    // ==================================================================

    private JComponent buildMatrixBody() {
        stripLabels();
        // Верхнюю и левую линию сетки рисует контейнер, нижнюю и правую — каждая
        // ячейка (см. cellBorder): двойных линий на стыках не возникает.
        JPanel g = new JPanel(new GridBagLayout());
        g.setBorder(BorderFactory.createMatteBorder(1, 1, 0, 0, gridColor()));
        int[] row = {0};

        g.add(headCell(UiText.get("preferencesDialog", "prefs.setting"), FlowLayout.LEFT), cellGbc(0, row[0], 1));
        g.add(headCell(UiText.get("preferencesDialog", "general.plural"), FlowLayout.CENTER), cellGbc(1, row[0], 1));
        g.add(headCell(UiText.get("preferencesDialog", "signal"), FlowLayout.CENTER), cellGbc(2, row[0], 1));
        g.add(headCell(UiText.get("preferencesDialog", "power"), FlowLayout.CENTER), cellGbc(3, row[0], 1));
        row[0]++;

        category(g, row, UiText.get("preferencesDialog", "prefs.canvas"));
        triple(g, row, UiText.get("preferencesDialog", "prefs.overview.short"), null,
                previewWidgetCheck, DASH, DASH);
        triple(g, row, UiText.get("preferencesDialog", "prefs.snap.short"), null,
                canvasSnapToCenterCheck, DASH, DASH);
        triple(g, row, UiText.get("preferencesDialog", "prefs.gizmo.short"), null,
                stageVizGizmoCheck, DASH, DASH);
        span(g, row, UiText.get("preferencesDialog", "prefs.snapControls"), snapRow);

        category(g, row, UiText.get("preferencesDialog", "prefs.shared"));
        span(g, row, UiText.get("preferencesDialog", "prefs.guard.short"), foolProofWiringCheck);
        span(g, row, UiText.get("preferencesDialog", "prefs.screenNode.short"), schemaScreensAsWiringCheck);
        span(g, row, UiText.get("preferencesDialog", "prefs.crossing.short"), wireHopRow);
        span(g, row, UiText.get("preferencesDialog", "prefs.stub.short"), schemaRouteStubRow);
        span(g, row, UiText.get("preferencesDialog", "prefs.padding.short"), schemaLabelPaddingRow);

        category(g, row, UiText.get("preferencesDialog", "prefs.socketGroup"));
        triple(g, row, UiText.get("preferencesDialog", "prefs.socket.short"), UiText.get("preferencesDialog", "prefs.master"),
                DASH, signalSocketWiringCheck, powerSocketWiringCheck);
        triple(g, row, UiText.get("preferencesDialog", "orientation"), null,
                DASH, signalOrientationCombo, powerOrientationCombo);
        triple(g, row, UiText.get("preferencesDialog", "groups"), null,
                DASH, signalGroupDisplayCombo, powerGroupDisplayCombo);
        triple(g, row, UiText.get("preferencesDialog", "entry"), UiText.get("preferencesDialog", "prefs.orthogonal"),
                DASH, signalScreenEntryCombo, powerScreenEntryCombo);
        triple(g, row, UiText.get("preferencesDialog", "prefs.endpoints"), null,
                DASH, signalChainEndpointSocketsCheck, powerChainEndpointSocketsCheck);
        triple(g, row, UiText.get("preferencesDialog", "prefs.populate.short"), null,
                DASH, signalSchemaAutoPopulateCheck, powerSchemaAutoPopulateCheck);
        triple(g, row, UiText.get("preferencesDialog", "prefs.stats.short"), null,
                DASH, signalSceneStatsCheck, powerSceneStatsCheck);

        category(g, row, UiText.get("preferencesDialog", "prefs.modular"));
        triple(g, row, UiText.get("preferencesDialog", "moduleFormat"), UiText.get("preferencesDialog", "prefs.formatExamples"),
                DASH, moduleNumberFormatCombo, DASH);
        triple(g, row, UiText.get("preferencesDialog", "numbering"), UiText.get("preferencesDialog", "prefs.numbering.short"),
                DASH, receiverCardNumberingCombo, DASH);

        category(g, row, UiText.get("preferencesDialog", "prefs.powerOnly"));
        triple(g, row, UiText.get("preferencesDialog", "prefs.load.short"), null,
                DASH, DASH, loadTrackingCheck);
        triple(g, row, UiText.get("preferencesDialog", "prefs.rings.short"), null,
                DASH, DASH, exportLoadRingsCheck);
        triple(g, row, UiText.get("preferencesDialog", "prefs.kilowatts.short"), null,
                DASH, DASH, powerUnitKwCheck);

        category(g, row, UiText.get("preferencesDialog", "prefs.other"));
        span(g, row, UiText.get("preferencesDialog", "prefs.logo.short"), logoRow);
        span(g, row, UiText.get("preferencesDialog", "prefs.exportFolder.short"), exportRow);
        span(g, row, UiText.get("preferencesDialog", "prefs.server.short"), syncRow);

        GridBagConstraints glue = new GridBagConstraints();
        glue.gridx = 0;
        glue.gridy = row[0];
        glue.gridwidth = 4;
        glue.weighty = 1;
        glue.fill = GridBagConstraints.BOTH;
        JPanel filler = new JPanel();
        filler.setOpaque(false);
        g.add(filler, glue);

        return g;
    }

    /** Цвет линий сетки матрицы — берём тот же, чем LaF рисует границы компонентов. */
    private static java.awt.Color gridColor() {
        java.awt.Color c = UIManager.getColor("Component.borderColor");
        if (c == null) {
            c = UIManager.getColor("Separator.foreground");
        }
        return c != null ? c : java.awt.Color.GRAY;
    }

    /** Нижняя + правая граница ячейки (верхняя и левая — на контейнере таблицы). */
    private static javax.swing.border.Border cellBorder(int bottomThickness) {
        return BorderFactory.createMatteBorder(0, 0, bottomThickness, 1, gridColor());
    }

    private GridBagConstraints cellGbc(int x, int y, int width) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = x;
        c.gridy = y;
        c.gridwidth = width;
        c.fill = GridBagConstraints.BOTH;
        c.weightx = (x == 0) ? 1.0 : 0.0;
        return c;
    }

    private JComponent headCell(String text, int align) {
        JPanel p = new JPanel(new FlowLayout(align, 6, 5));
        p.setOpaque(false);
        p.setBorder(cellBorder(2));
        if (align != FlowLayout.LEFT) {
            p.setPreferredSize(new Dimension(STAGE_COL_W, 26));
            p.setMinimumSize(new Dimension(STAGE_COL_W, 26));
        }
        JLabel l = new JLabel(text);
        l.setFont(l.getFont().deriveFont(Font.BOLD));
        p.add(l);
        return p;
    }

    /** Строка-заголовок раздела: одна ячейка на всю ширину таблицы, с фоновой заливкой. */
    private void category(JPanel g, int[] row, String text) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
        p.setOpaque(true);
        p.setBackground(categoryBackground());
        p.setBorder(BorderFactory.createMatteBorder(1, 0, 1, 1, gridColor()));
        JLabel l = new JLabel(text.toUpperCase());
        l.setFont(l.getFont().deriveFont(Font.BOLD, l.getFont().getSize2D() - 1f));
        l.setForeground(UIManager.getColor("Label.disabledForeground"));
        p.add(l);
        g.add(p, cellGbc(0, row[0]++, 4));
    }

    private static java.awt.Color categoryBackground() {
        java.awt.Color base = UIManager.getColor("Panel.background");
        if (base == null) {
            return new java.awt.Color(128, 128, 128, 32);
        }
        int d = 10;
        return new java.awt.Color(Math.max(0, base.getRed() - d),
                Math.max(0, base.getGreen() - d), Math.max(0, base.getBlue() - d));
    }

    /** Строка с ячейкой на каждый этап: компонент, {@link #DASH} («—») или {@code null} (пусто). */
    private void triple(JPanel g, int[] row, String name, String meta, Object general, Object signal, Object power) {
        int y = row[0]++;
        g.add(nameCell(name, meta), cellGbc(0, y, 1));
        g.add(stageCell(general), cellGbc(1, y, 1));
        g.add(stageCell(signal), cellGbc(2, y, 1));
        g.add(stageCell(power), cellGbc(3, y, 1));
    }

    /** Строка общего пункта: колонка-подпись + одна КРУПНАЯ ячейка на все три этапа. */
    private void span(JPanel g, int[] row, String name, JComponent comp) {
        int y = row[0]++;
        g.add(nameCell(name, null), cellGbc(0, y, 1));
        JPanel big = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        big.setOpaque(false);
        big.setBorder(cellBorder(1));
        big.add(comp);
        g.add(big, cellGbc(1, y, 3));
    }

    private JComponent nameCell(String name, String meta) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.setBorder(BorderFactory.createCompoundBorder(cellBorder(1),
                BorderFactory.createEmptyBorder(4, 6, 4, 6)));
        JPanel col = new JPanel();
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setOpaque(false);
        JLabel n = new JLabel(name);
        n.setAlignmentX(Component.LEFT_ALIGNMENT);
        col.add(n);
        if (meta != null) {
            JLabel m = new JLabel(meta);
            m.setAlignmentX(Component.LEFT_ALIGNMENT);
            m.setFont(m.getFont().deriveFont(m.getFont().getSize2D() - 2f));
            m.setForeground(UIManager.getColor("Label.disabledForeground"));
            col.add(m);
        }
        p.add(col, BorderLayout.CENTER);
        return p;
    }

    private JComponent stageCell(Object what) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        p.setOpaque(false);
        p.setBorder(cellBorder(1));
        p.setPreferredSize(new Dimension(STAGE_COL_W, 28));
        p.setMinimumSize(new Dimension(STAGE_COL_W, 28));
        if (what == DASH) {
            JLabel dash = new JLabel("—");
            dash.setForeground(UIManager.getColor("Label.disabledForeground"));
            p.add(dash);
        } else if (what instanceof Component c) {
            p.add(c);
        }
        return p;
    }

    // ==================================================================
    //  Общее для обеих раскладок
    // ==================================================================

    /** signalChainEndpointSocketsCheck/signalSchemaAutoPopulateCheck работают только
     *  вместе со СВОИМ signalSocketWiringCheck (без него общая схема сигнала не
     *  различает конкретные гнёзда/порты вообще) — и точно так же power-варианты со
     *  своим powerSocketWiringCheck — недоступны для включения, пока их мастер
     *  выключен, чтобы не создавать видимость рабочей настройки там, где она молча
     *  ничего не даёт. Уже включённое состояние при выключении мастер-переключателя
     *  не сбрасывается автоматически — только становится недоступным для изменения,
     *  пока мастер снова не включат. */
    private void applySocketDependentEnablement() {
        boolean signalEnabled = signalSocketWiringCheck.isSelected();
        signalChainEndpointSocketsCheck.setEnabled(signalEnabled);
        signalSchemaAutoPopulateCheck.setEnabled(signalEnabled);
        boolean powerEnabled = powerSocketWiringCheck.isSelected();
        powerChainEndpointSocketsCheck.setEnabled(powerEnabled);
        powerSchemaAutoPopulateCheck.setEnabled(powerEnabled);
    }

    void refresh() {
        previewWidgetCheck.setSelected(settings.activeProfile().isPreviewWidgetEnabled());
        canvasSnapToCenterCheck.setSelected(settings.activeProfile().isCanvasSnapToCenter());
        snapThresholdSpinner.setValue(settings.activeProfile().getSnapThresholdPx());
        snapStrengthSpinner.setValue(settings.activeProfile().getSnapStrengthPercent());
        foolProofWiringCheck.setSelected(settings.activeProfile().isFoolProofWiringEnabled());
        schemaScreensAsWiringCheck.setSelected(settings.activeProfile().isSchemaScreensAsWiringDiagram());
        refreshingWireHop = true;
        wireHopStyleCombo.setSelectedItem(settings.activeProfile().getSchemaWireHopStyle());
        refreshingWireHop = false;
        schemaRouteStubSpinner.setValue(settings.activeProfile().getSchemaRouteStubPx());
        schemaLabelPaddingSpinner.setValue(settings.activeProfile().getSchemaLabelPaddingPx());
        signalSocketWiringCheck.setSelected(settings.activeProfile().isSignalSocketWiringEnabled());
        powerSocketWiringCheck.setSelected(settings.activeProfile().isPowerSocketWiringEnabled());
        signalChainEndpointSocketsCheck.setSelected(settings.activeProfile().isSignalChainEndpointSocketsEnabled());
        powerChainEndpointSocketsCheck.setSelected(settings.activeProfile().isPowerChainEndpointSocketsEnabled());
        signalSchemaAutoPopulateCheck.setSelected(settings.activeProfile().isSignalSchemaAutoPopulateEnabled());
        powerSchemaAutoPopulateCheck.setSelected(settings.activeProfile().isPowerSchemaAutoPopulateEnabled());
        applySocketDependentEnablement();
        refreshingSchemaLayoutCombos = true;
        signalScreenEntryCombo.setSelectedItem(settings.activeProfile().getSchemaScreenEntrySide(com.vjstb.ledscheme.model.SchemaMode.SIGNAL));
        powerScreenEntryCombo.setSelectedItem(settings.activeProfile().getSchemaScreenEntrySide(com.vjstb.ledscheme.model.SchemaMode.POWER));
        signalOrientationCombo.setSelectedItem(settings.activeProfile().getSignalDefaultOrientation());
        powerOrientationCombo.setSelectedItem(settings.activeProfile().getPowerDefaultOrientation());
        signalGroupDisplayCombo.setSelectedItem(settings.activeProfile().getSignalGroupDisplay());
        powerGroupDisplayCombo.setSelectedItem(settings.activeProfile().getPowerGroupDisplay());
        refreshingSchemaLayoutCombos = false;
        refreshingReceiverPrefs = true;
        if (!settings.activeProfile().getModuleNumberFormat().equals(moduleNumberFormatCombo.getEditor().getItem())) {
            moduleNumberFormatCombo.setSelectedItem(settings.activeProfile().getModuleNumberFormat());
        }
        receiverCardNumberingCombo.setSelectedItem(settings.activeProfile().getReceiverCardNumbering());
        refreshingReceiverPrefs = false;
        signalSceneStatsCheck.setSelected(settings.activeProfile().isSignalSceneStatsEnabled());
        powerSceneStatsCheck.setSelected(settings.activeProfile().isPowerSceneStatsEnabled());
        loadTrackingCheck.setSelected(settings.activeProfile().isLoadTrackingEnabled());
        exportLoadRingsCheck.setSelected(settings.activeProfile().isExportLoadRingsEnabled());
        powerUnitKwCheck.setSelected(settings.activeProfile().isPowerUnitKw());
        String logoPath = settings.activeProfile().getMaskLogoImagePath();
        maskLogoPathLabel.setText(logoPath != null ? new File(logoPath).getName() : UiText.get("preferencesDialog", "prefs.logo.none"));
        String exportRoot = settings.activeProfile().getExportRootFolder();
        exportRootFolderLabel.setText(exportRoot != null && !exportRoot.isBlank()
                ? exportRoot : UiText.get("preferencesDialog", "prefs.exportFolder.none"));
        String urlOverride = settings.getSyncServerUrlOverride();
        if (!syncServerUrlField.getText().equals(urlOverride != null ? urlOverride : "")) {
            syncServerUrlField.setText(urlOverride != null ? urlOverride : "");
        }
    }
}
