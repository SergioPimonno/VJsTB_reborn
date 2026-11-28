package com.vjstb.ledscheme.ui.stage;

import com.vjstb.ledscheme.i18n.UiText;

import static com.vjstb.ledscheme.ui.LibraryText.libraryText;

import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.CableLengthProfile;
import com.vjstb.ledscheme.model.CableType;
import com.vjstb.ledscheme.model.EquipmentPreset;
import com.vjstb.ledscheme.model.InterfaceRole;
import com.vjstb.ledscheme.model.InterfaceType;
import com.vjstb.ledscheme.model.NetworkDeviceType;
import com.vjstb.ledscheme.model.PowerConnectorPreset;
import com.vjstb.ledscheme.model.PowerSupplyType;
import com.vjstb.ledscheme.model.ReceiverCardType;
import com.vjstb.ledscheme.model.SchemaCard;
import com.vjstb.ledscheme.model.SchemaMode;
import com.vjstb.ledscheme.model.SchemaNodeType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.ui.AssembleCardsDialog;
import com.vjstb.ledscheme.ui.CabinetTypeDialog;
import com.vjstb.ledscheme.ui.CabinetTypeRenderer;
import com.vjstb.ledscheme.ui.CableLengthProfileDialog;
import com.vjstb.ledscheme.ui.CardsConfigDialog;
import com.vjstb.ledscheme.ui.EquipmentPresetDialog;
import com.vjstb.ledscheme.ui.ListSizing;
import com.vjstb.ledscheme.ui.NamedRenderer;
import com.vjstb.ledscheme.ui.NetworkDeviceTypeDialog;
import com.vjstb.ledscheme.ui.PowerConnectorsConfigDialog;
import com.vjstb.ledscheme.ui.PowerSupplyTypeDialog;
import com.vjstb.ledscheme.ui.ProposeDialog;
import com.vjstb.ledscheme.ui.ReceiverCardTypeDialog;
import com.vjstb.ledscheme.ui.UiKit;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.ListSelectionModel;

/**
 * Этап «Библиотеки»: общие для всех проектов справочники оборудования —
 * кабинеты, контроллеры (перенесены сюда из «Сетапа», не дублируются) и пресеты
 * оборудования (для быстрой вставки узлов общей схемы питания/сигнала, см.
 * {@link com.vjstb.ledscheme.ui.SchemaPanel}).
 */
public class LibrariesStagePanel extends JPanel implements com.vjstb.ledscheme.ui.StagePanel {

    /** Ширина зоны попадания по чекбоксу-тумблеру палитры в начале строки
     *  {@link #libList} (см. {@link CabinetPaletteCellRenderer}) — с запасом
     *  больше реального {@code JCheckBox.getPreferredSize()} (обычно ~20px),
     *  чтобы не мазать мимо на разных L&F/масштабах интерфейса. */
    private static final int CABINET_PALETTE_CHECK_WIDTH = 28;

    private final AppModel model;
    private final SettingsManager settings;

    private final DefaultListModel<CabinetType> libModel = new DefaultListModel<>();
    private final JList<CabinetType> libList = new JList<>(libModel);
    private final JScrollPane libScroll = new JScrollPane(libList);

    /** Категории пресетов оборудования — все значения SchemaNodeType, кроме SCREEN
     *  (тот зарезервирован под узел-ссылку на экран схемы, не под оборудование). */
    private static final SchemaNodeType[] EQUIPMENT_CATEGORIES = {
            SchemaNodeType.SOURCE, SchemaNodeType.DISTRO, SchemaNodeType.CONVERTER,
            SchemaNodeType.SERVER, SchemaNodeType.CONTROLLER, SchemaNodeType.MONITOR, SchemaNodeType.CUSTOM
    };

    private final DefaultListModel<Object> powerCategoryModel = new DefaultListModel<>();
    private final JList<Object> powerCategoryList = new JList<>(powerCategoryModel);
    private final JScrollPane powerCategoryScroll = new JScrollPane(powerCategoryList);

    private final DefaultListModel<EquipmentPreset> powerPresetModel = new DefaultListModel<>();
    private final JList<EquipmentPreset> powerPresetList = new JList<>(powerPresetModel);
    private final JScrollPane powerPresetScroll = new JScrollPane(powerPresetList);

    private final DefaultListModel<Object> signalCategoryModel = new DefaultListModel<>();
    private final JList<Object> signalCategoryList = new JList<>(signalCategoryModel);
    private final JScrollPane signalCategoryScroll = new JScrollPane(signalCategoryList);

    private final DefaultListModel<EquipmentPreset> signalPresetModel = new DefaultListModel<>();
    private final JList<EquipmentPreset> signalPresetList = new JList<>(signalPresetModel);
    private final JScrollPane signalPresetScroll = new JScrollPane(signalPresetList);

    private final DefaultListModel<SchemaCard> signalCardModel = new DefaultListModel<>();
    private final JList<SchemaCard> signalCardList = new JList<>(signalCardModel);
    private final JScrollPane signalCardScroll = new JScrollPane(signalCardList);
    private final javax.swing.JLabel signalSeriesInfo = new javax.swing.JLabel(" ");

    private final DefaultListModel<CableType> cableModel = new DefaultListModel<>();
    private final JList<CableType> cableList = new JList<>(cableModel);
    private final JScrollPane cableScroll = new JScrollPane(cableList);

    private final DefaultListModel<CableLengthProfile> cableLengthProfileModel = new DefaultListModel<>();
    private final JList<CableLengthProfile> cableLengthProfileList = new JList<>(cableLengthProfileModel);
    private final JScrollPane cableLengthProfileScroll = new JScrollPane(cableLengthProfileList);

    private final DefaultListModel<InterfaceType> interfaceTypeModel = new DefaultListModel<>();
    private final JList<InterfaceType> interfaceTypeList = new JList<>(interfaceTypeModel);
    private final JScrollPane interfaceTypeScroll = new JScrollPane(interfaceTypeList);

    private final DefaultListModel<NetworkDeviceType> networkDeviceModel = new DefaultListModel<>();
    private final JList<NetworkDeviceType> networkDeviceList = new JList<>(networkDeviceModel);
    private final JScrollPane networkDeviceScroll = new JScrollPane(networkDeviceList);

    private final DefaultListModel<ReceiverCardType> receiverCardModel = new DefaultListModel<>();
    private final JList<ReceiverCardType> receiverCardList = new JList<>(receiverCardModel);
    private final JScrollPane receiverCardScroll = new JScrollPane(receiverCardList);

    private final DefaultListModel<PowerSupplyType> powerSupplyModel = new DefaultListModel<>();
    private final JList<PowerSupplyType> powerSupplyList = new JList<>(powerSupplyModel);
    private final JScrollPane powerSupplyScroll = new JScrollPane(powerSupplyList);

    private final DefaultListModel<PowerConnectorPreset> powerConnectorPresetModel = new DefaultListModel<>();
    private final JList<PowerConnectorPreset> powerConnectorPresetList = new JList<>(powerConnectorPresetModel);
    private final JScrollPane powerConnectorPresetScroll = new JScrollPane(powerConnectorPresetList);

    private NamedRenderer<CabinetType> libRenderer;
    private NamedRenderer<EquipmentPreset> powerPresetRenderer;
    private NamedRenderer<CableType> cableRenderer;
    private NamedRenderer<CableLengthProfile> cableLengthProfileRenderer;
    private NamedRenderer<InterfaceType> interfaceTypeRenderer;
    private NamedRenderer<NetworkDeviceType> networkDeviceRenderer;
    private NamedRenderer<PowerConnectorPreset> powerConnectorPresetRenderer;
    private NamedRenderer<ReceiverCardType> receiverCardRenderer;
    private NamedRenderer<PowerSupplyType> powerSupplyRenderer;

    private javax.swing.JComponent exportImportSection;
    private javax.swing.JComponent cabinetsSection;
    private javax.swing.JComponent powerPresetsSection;
    private javax.swing.JComponent signalEquipmentSection;
    private javax.swing.JComponent cableSection;
    private javax.swing.JComponent cableLengthProfileSection;
    private javax.swing.JComponent interfaceTypeSection;
    private javax.swing.JComponent networkDeviceSection;
    private javax.swing.JComponent powerConnectorPresetSection;
    private javax.swing.JComponent receiverCardSection;
    private javax.swing.JComponent powerSupplySection;

    /** Ширина содержимого этапа (окно минус вертикальный скроллбар минус паддинг
     *  body) — пересчитывается живьём при ресайзе (см. конструктор), а не
     *  фиксируется один раз при первой сборке, иначе список либо "утекает" за
     *  край при узком окне, либо оставляет пустое место при широком (Task #100 —
     *  повторный баг-репорт после промежуточного фикса с жёстким capWidth=720). */
    private int contentWidth = 700;

    public LibrariesStagePanel(AppModel model, SettingsManager settings) {
        this.model = model;
        this.settings = settings;
        setLayout(new com.vjstb.ledscheme.ui.StageLayerLayout());

        JPanel body = UiKit.vbox();
        body.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        // Секции (UiKit.section) сами по себе НАМЕРЕННО безграничны по ширине
        // (см. UiKit.recapHeight — фиксирует только высоту), чтобы заголовок с
        // рамкой красиво тянулся во всю ширину этапа — оставляем как есть, но
        // ЖИВЬЁМ ограничиваем эту ширину реальной шириной вьюпорта этапа (за
        // вычетом вертикального скроллбара, который сам JViewport уже не считает
        // своей шириной) через applyContentWidth ниже, а не один раз фиксированным
        // числом при сборке — иначе при широком окне остаётся пустое место, а при
        // узком содержимое вылезает за край (Task #100, повторный баг-репорт).
        exportImportSection = (javax.swing.JComponent) UiKit.section(
                UiText.get("libraryForms", "library.transferTitle"),
                new com.vjstb.ledscheme.ui.LibraryExportImportPanel(model));
        cabinetsSection = buildLibrary();
        powerPresetsSection = buildEquipmentPresetSection(SchemaMode.POWER,
                UiText.get("libraryForms", "library.powerPresets"), powerPresetList, powerPresetScroll,
                powerCategoryList, powerCategoryScroll);
        signalEquipmentSection = buildSignalEquipmentSection();
        cableSection = buildCableLibrary();
        cableLengthProfileSection = buildCableLengthProfileLibrary();
        interfaceTypeSection = buildInterfaceTypeSection();
        networkDeviceSection = buildNetworkDeviceLibrary();
        receiverCardSection = buildReceiverCardLibrary();
        powerSupplySection = buildPowerSupplyLibrary();
        powerConnectorPresetSection = buildPowerConnectorPresetLibrary();
        body.add(exportImportSection);
        body.add(UiKit.vgap(10));
        body.add(cabinetsSection);
        body.add(UiKit.vgap(10));
        body.add(powerPresetsSection);
        body.add(UiKit.vgap(10));
        body.add(signalEquipmentSection);
        body.add(UiKit.vgap(10));
        body.add(cableSection);
        body.add(UiKit.vgap(10));
        body.add(cableLengthProfileSection);
        body.add(UiKit.vgap(10));
        body.add(interfaceTypeSection);
        body.add(UiKit.vgap(10));
        body.add(networkDeviceSection);
        body.add(UiKit.vgap(10));
        if (com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.RECEIVERS)) {
            body.add(receiverCardSection);
            body.add(UiKit.vgap(10));
            body.add(powerSupplySection);
            body.add(UiKit.vgap(10));
        }
        body.add(powerConnectorPresetSection);
        body.add(javax.swing.Box.createVerticalGlue());

        JScrollPane scroll = new JScrollPane(body);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);

        for (JScrollPane sp : new JScrollPane[]{libScroll, powerPresetScroll, cableScroll,
                cableLengthProfileScroll, interfaceTypeScroll, networkDeviceScroll, receiverCardScroll,
                powerSupplyScroll, powerConnectorPresetScroll}) {
            sp.setMinimumSize(new Dimension(200, 80));
            // ВСЕГДА показывать вертикальный скроллбар (даже когда все позиции
            // помещаются) — иначе два списка одинаковой ширины секции переносят
            // текст по-разному в зависимости от того, есть ли у НИХ КОНКРЕТНО
            // прокрутка прямо сейчас, и визуально расходятся по правому отступу
            // (баг-репорт: "оффсет окошка библиотеки кабинетов" против библиотеки
            // контроллеров) — см. rendererWidth()/SCROLLBAR_RESERVE выше.
            sp.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_ALWAYS);
        }

        // scroll.getViewport().getWidth() УЖЕ не включает ширину вертикального
        // скроллбара (она "снаружи" вьюпорта) — не нужно вычитать её вручную.
        scroll.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                applyContentWidth(scroll.getViewport().getWidth());
            }
        });

        model.addListener(this::refresh);
        refresh();
    }

    /** Пересчитывает ширину секций и вложенных списков под реальную ширину
     *  вьюпорта этапа — вызывается и живьём при ресайзе окна, и из refresh()
     *  (последним известным значением), чтобы обновление данных не сбрасывало
     *  подстроенную ширину обратно на дефолт. */
    private void applyContentWidth(int viewportWidth) {
        if (viewportWidth <= 0) {
            return;
        }
        contentWidth = Math.max(320, viewportWidth - 20 /* паддинг body */);
        if (exportImportSection != null) {
            // Статичное содержимое (без списков) — высота не меняется, capSectionWidth
            // здесь просто переустанавливает предыдущую высоту с новой шириной.
            Dimension current = exportImportSection.getMaximumSize();
            exportImportSection.setMaximumSize(new Dimension(contentWidth, current.height));
            exportImportSection.revalidate();
        }
        refresh();
    }

    private int listWidth() {
        // Заголовок секции + её внутренние отступы (см. UiKit.sectionPanel) съедают
        // часть ширины — запас, чтобы список не вылезал за рамку секции и не получал
        // свой собственный горизонтальный скроллбар из-за пары лишних пикселей.
        return Math.max(200, contentWidth - 60);
    }

    /** Ширина вертикального скроллбара, ВСЕГДА резервируемая под текст в
     *  NamedRenderer — намеренно не зависит от того, показан ли скроллбар у
     *  КОНКРЕТНОГО списка прямо сейчас. Если резервировать место только когда
     *  скроллбар реально есть, два списка с одинаковой шириной секции (например,
     *  «Библиотека кабинетов» с прокруткой и «Библиотека контроллеров» без неё)
     *  переносят текст по-разному и визуально расходятся по правому отступу —
     *  ровно баг-репорт "оффсет окошка библиотеки кабинетов". Постоянный отступ
     *  устраняет расхождение независимо от текущего количества позиций. */
    private static final int SCROLLBAR_RESERVE = 18;

    private int rendererWidth(int w) {
        return Math.max(160, w - SCROLLBAR_RESERVE);
    }

    /** Пересчитывает МАКСИМАЛЬНУЮ ширину (см. applyContentWidth) И высоту секции по
     *  ЖИВОМУ preferredSize (не setPreferredSize — тот бы заморозил значение и
     *  сломал пересчёт при следующем изменении числа строк списка внутри) — для
     *  секций со списком, чьё содержимое (число строк) меняется после сборки. */
    private void recapSection(javax.swing.JComponent section) {
        section.setMaximumSize(new Dimension(contentWidth, section.getPreferredSize().height));
    }

    /** Тело секции со списком: список в CENTER, остальные элементы (кнопки,
     *  подсказка) снизу в SOUTH — оба ВСЕГДА получают полную ширину секции
     *  безусловно (в отличие от BoxLayout.Y_AXIS, который делит "поперечную"
     *  ширину между детьми через SizeRequirements.calculateAlignedPositions;
     *  на практике это давало то одному, то другому ребёнку заметно МЕНЬШЕ
     *  положенной ширины при нескольких детях с разным maximumSize в одном
     *  BoxLayout-контейнере — подтверждено диагностикой с реальными числами:
     *  список с подсказкой-«муткой» снизу ужимался почти на 200px против
     *  списка без неё при абсолютно одинаковой ширине секции; баг-репорт
     *  "оффсет окошка библиотеки кабинетов", повторный). BorderLayout не
     *  занимается таким "дележом" — CENTER/SOUTH всегда получают 100% ширины
     *  родителя, поэтому переносим сюда всю "поперечную" геометрию целиком. */
    private static JPanel listSectionBody(java.awt.Component center, java.awt.Component... southParts) {
        JPanel body = new JPanel(new BorderLayout(0, 6));
        body.add(center, BorderLayout.CENTER);
        JPanel south = UiKit.vbox();
        for (java.awt.Component c : southParts) {
            south.add(c);
        }
        body.add(south, BorderLayout.SOUTH);
        return body;
    }

    // ---- библиотека кабинетов ----

    private String cabinetDetails(CabinetType type) {
        String company = type.getCompany();
        String details = UiText.get("cabinetControls", "library.dimensions",
                UiKit.fmt(type.getWidthMm()), UiKit.fmt(type.getHeightMm()),
                Integer.toString(type.getResolutionWidth()), Integer.toString(type.getResolutionHeight()),
                UiKit.displayPower(type.getPowerConsumptionW(), settings.activeProfile().isPowerUnitKw()),
                UiKit.fmt(type.getWeightKg()));
        return company == null || company.isEmpty() ? details : UiText.get("cabinetControls", "library.company", details, company);
    }

    private JPanel buildLibrary() {
        libList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        libRenderer = new NamedRenderer<CabinetType>(
                CabinetType::getName, this::cabinetDetails,
                ct -> model.isSharedCabinetType(ct.getId()));
        libList.setCellRenderer(new CabinetPaletteCellRenderer());
        // Быстрый тумблер видимости в палитре прямо в строке списка (запрос
        // пользователя) — без открытия формы редактирования, см.
        // CabinetPaletteCellRenderer (чекбокс слева) + этот клик-хэндлер
        // (JList не умеет собственные интерактивные ячейки, как JTable —
        // попадание по чекбоксу вычисляется вручную по границам ячейки).
        // Только для личных типов — общие редактируются исключительно через
        // синк/админ-консоль (см. блок ниже про edit/del.setEnabled(!shared)).
        libList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                int index = libList.locationToIndex(e.getPoint());
                if (index < 0) return;
                java.awt.Rectangle bounds = libList.getCellBounds(index, index);
                if (bounds == null || e.getX() - bounds.x > CABINET_PALETTE_CHECK_WIDTH) return;
                CabinetType ct = libModel.getElementAt(index);
                if (model.isSharedCabinetType(ct.getId())) return;
                CabinetType edited = ct.copy();
                edited.setVisibleInPalette(!ct.isVisibleInPalette());
                tryRun(() -> model.updateCabinetType(edited));
                e.consume();
            }
        });

        JPanel crud = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        JButton add = new JButton(libraryText("add"));
        add.addActionListener(e -> {
            CabinetType ct = new CabinetTypeDialog(topWindow(), model, null).showDialog();
            if (ct != null) tryRun(() -> model.addCabinetType(ct));
        });
        JButton edit = new JButton(libraryText("edit2"));
        edit.addActionListener(e -> {
            CabinetType sel = libList.getSelectedValue();
            if (sel == null) return;
            CabinetType ct = new CabinetTypeDialog(topWindow(), model, sel).showDialog();
            if (ct != null) tryRun(() -> model.updateCabinetType(ct));
        });
        Runnable deleteSelectedCabinetType = () -> {
            CabinetType sel = libList.getSelectedValue();
            if (sel != null && confirm(UiText.get("libraryForms", "library.deleteCabinet"))) tryRun(() -> model.deleteCabinetType(sel.getId()));
        };
        JButton del = new JButton(libraryText("delete"));
        del.addActionListener(e -> deleteSelectedCabinetType.run());
        UiKit.bindDeleteKey(libList, deleteSelectedCabinetType);
        JButton propose = new JButton(libraryText("propose"));
        propose.addActionListener(e -> {
            CabinetType sel = libList.getSelectedValue();
            if (sel != null) ProposeDialog.show(topWindow(), settings, "CABINET", sel.getName(), sel);
        });
        JButton copyEdit = new JButton(libraryText("copyAndEdit"));
        copyEdit.setToolTipText(libraryText("makeAPersonalCopyOfTheShared"));
        copyEdit.addActionListener(e -> {
            CabinetType sel = libList.getSelectedValue();
            if (sel == null || !model.isSharedCabinetType(sel.getId())) return;
            List<String> names = model.getCabinetTypes().stream().map(CabinetType::getName).toList();
            CabinetType result = copySharedAndEdit(sel.getId(), sel.getName(), "CABINET",
                    () -> {
                        CabinetType c = sel.copy();
                        c.setId(java.util.UUID.randomUUID().toString());
                        c.setName(uniqueCopyName(sel.getName(), names));
                        return c;
                    },
                    model::addCabinetType,
                    seed -> new CabinetTypeDialog(topWindow(), model, seed).showDialog(),
                    model::updateCabinetType,
                    CabinetType::getName);
            libList.setSelectedValue(result, true);
        });
        JButton enableAllInPalette = new JButton(libraryText("showAllInPalette"));
        enableAllInPalette.setToolTipText(libraryText("showAllPersonalCabinetTypesInThe"));
        enableAllInPalette.addActionListener(e -> tryRun(model::enableAllInPalette));
        crud.add(add);
        crud.add(edit);
        crud.add(del);
        crud.add(propose);
        crud.add(copyEdit);
        crud.add(enableAllInPalette);
        String sharedTip = UiText.get("libraryForms", "library.sharedHint");
        libList.addListSelectionListener(e -> {
            CabinetType sel = libList.getSelectedValue();
            boolean shared = sel != null && model.isSharedCabinetType(sel.getId());
            edit.setEnabled(sel != null && !shared);
            del.setEnabled(sel != null && !shared);
            propose.setEnabled(sel != null && !shared);
            copyEdit.setEnabled(shared);
            edit.setToolTipText(shared ? sharedTip : null);
            del.setToolTipText(shared ? sharedTip : null);
            propose.setToolTipText(shared ? sharedTip : null);
        });
        return (JPanel) UiKit.dynamicSection(libraryText("cabinetLibrary"), listSectionBody(libScroll, crud));
    }

    /** Оборачивает {@link #libRenderer} чекбоксом слева, отражающим {@code
     *  CabinetType#isVisibleInPalette()} — клик по нему ловит отдельный
     *  {@code MouseAdapter} на {@link #libList} (см. {@link #buildLibrary()}),
     *  сам чекбокс здесь только рисуется (стандартный для рендереров списков
     *  Swing приём "печати" одного переиспользуемого компонента — не настоящий
     *  интерактивный элемент внутри ячейки). */
    private final class CabinetPaletteCellRenderer implements javax.swing.ListCellRenderer<CabinetType> {
        private final javax.swing.JCheckBox check = new javax.swing.JCheckBox();
        private final JPanel row = new JPanel(new BorderLayout(2, 0));

        CabinetPaletteCellRenderer() {
            check.setOpaque(false);
            check.setFocusPainted(false);
            check.setToolTipText(libraryText("showThisCabinetInTheRadialOr"));
            row.setOpaque(true);
        }

        @Override
        public java.awt.Component getListCellRendererComponent(JList<? extends CabinetType> list, CabinetType value,
                int index, boolean isSelected, boolean cellHasFocus) {
            java.awt.Component label = libRenderer.getListCellRendererComponent(list, value, index, isSelected,
                    cellHasFocus);
            row.removeAll();
            row.add(check, BorderLayout.WEST);
            row.add(label, BorderLayout.CENTER);
            row.setBackground(label.getBackground());
            check.setBackground(label.getBackground());
            boolean shared = value != null && model.isSharedCabinetType(value.getId());
            check.setEnabled(!shared);
            check.setSelected(value != null && value.isVisibleInPalette());
            return row;
        }
    }

    // ---- пресеты оборудования (для схемы питания/сигнала) ----
    //      Контроллеры (бывшая отдельная "Библиотека контроллеров") слиты сюда как
    //      category == CONTROLLER, 2026-09-23 — см. buildSignalEquipmentSection ниже
    //      и AppModel.migrateControllerLibraryToEquipmentPresets для миграции старых
    //      сохранений.

    /** Общий рендерер категории (SchemaNodeType) — подпись через model.categoryLabel
     *  (учитывает админ-переименование встроенной категории, см. П.12), а не
     *  toString умолчальный DefaultListCellRenderer (значение и так уже toString==
     *  getLabel по умолчанию, если категория не переименована, но подпись должна
     *  идти через модель, иначе переименование не будет видно в этом дереве),
     *  переиспользуется для питания и сигнала одинаково. */
    @SuppressWarnings("rawtypes")
    private javax.swing.ListCellRenderer categoryRenderer() {
        return new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof SchemaNodeType t) {
                    setText(model.categoryDisplayLabel(t));
                }
                return this;
            }
        };
    }

    /** Категория, выделенная сейчас в дереве библиотеки — первая по списку, если
     *  выделения ещё нет (первая сборка) вместо неопределённого "ничего не показывать". */
    private static SchemaNodeType selectedOrFirstCategory(JList<Object> categoryList) {
        Object sel = categoryList.getSelectedValue();
        return sel instanceof SchemaNodeType type ? type : sel instanceof String ? SchemaNodeType.CUSTOM : EQUIPMENT_CATEGORIES[0];
    }

    // ---- пресеты оборудования питания: категории | пресеты этой категории ----

    private JPanel buildEquipmentPresetSection(SchemaMode mode, String title, JList<EquipmentPreset> presetList,
                                                JScrollPane presetScroll, JList<Object> categoryList,
                                                JScrollPane categoryScroll) {
        categoryList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        categoryList.setCellRenderer(categoryRenderer());
        for (SchemaNodeType t : EQUIPMENT_CATEGORIES) {
            ((DefaultListModel<Object>) categoryList.getModel()).addElement(t);
        }
        categoryList.setSelectedIndex(0);
        categoryScroll.setMinimumSize(new Dimension(160, 120));

        presetList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        NamedRenderer<EquipmentPreset> renderer = new NamedRenderer<EquipmentPreset>(
                EquipmentPreset::getName,
                p -> (p.getDescription() == null || p.getDescription().isEmpty() ? "" : p.getDescription() + " · ")
                        + (mode == SchemaMode.POWER
                                ? UiText.get("libraryForms", "library.connectorCount", p.getPowerConnectors().size())
                                : UiText.get("libraryForms", "library.cardCount", model.cardTemplatesOf(p).size()) + seriesSuffix(p))
                        + (p.getCompany() == null || p.getCompany().isEmpty() ? "" : UiText.get("libraryForms", "library.company", p.getCompany())),
                p -> model.isSharedEquipmentPreset(p.getId()));
        presetList.setCellRenderer(renderer);
        presetScroll.setMinimumSize(new Dimension(200, 120));

        JPanel crud = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        JButton add = new JButton(libraryText("add"));
        add.addActionListener(e -> {
            EquipmentPresetDialog.Result r = new EquipmentPresetDialog(topWindow(), model, null,
                    selectedOrFirstCategory(categoryList), mode).withCustomCategory(categoryList.getSelectedValue()).showDialog();
            if (r != null) {
                tryRun(() -> {
                    EquipmentPreset created = model.addEquipmentPreset(mode, r.category(), r.name(), r.description(),
                            null, r.customCategoryLabel(), r.company());
                    model.setEquipmentPresetSeries(created, r.seriesId(), r.maxInputCards(), r.maxOutputCards());
                    if (r.category() == SchemaNodeType.CONTROLLER) {
                        model.setControllerPresetFields(created, r.vendor(), r.portCount(), r.portBandwidthMbps(),
                                r.inputPortCount(), r.loopPort());
                    }
                });
            }
        });
        JButton edit = new JButton(libraryText("edit2"));
        edit.addActionListener(e -> {
            EquipmentPreset sel = presetList.getSelectedValue();
            if (sel == null) return;
            EquipmentPresetDialog.Result r = new EquipmentPresetDialog(topWindow(), model, sel).showDialog();
            if (r != null) {
                tryRun(() -> {
                    model.updateEquipmentPreset(sel, mode, r.category(), r.name(), r.description(),
                            r.customCategoryLabel(), r.company());
                    model.setEquipmentPresetSeries(sel, r.seriesId(), r.maxInputCards(), r.maxOutputCards());
                    if (r.category() == SchemaNodeType.CONTROLLER) {
                        model.setControllerPresetFields(sel, r.vendor(), r.portCount(), r.portBandwidthMbps(),
                                r.inputPortCount(), r.loopPort());
                    }
                });
            }
        });
        JButton cardsBtn = new JButton(mode == SchemaMode.POWER ? libraryText("connectors") : libraryText("cards"));
        cardsBtn.addActionListener(e -> {
            EquipmentPreset sel = presetList.getSelectedValue();
            if (sel == null) return;
            boolean shared = model.isSharedEquipmentPreset(sel.getId());
            if (shared) {
                Object[] options = {UiText.get("libraryForms", "library.viewOnly"), UiText.get("libraryForms", "library.editCopy"), UiText.get("libraryForms", "library.cancel")};
                int choice = JOptionPane.showOptionDialog(this, UiText.get("libraryForms", "library.openShared", sel.getName()),
                        libraryText("sharedItem"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null,
                        options, options[0]);
                if (choice == 1) {
                    List<String> names = model.getEquipmentPresets().stream().map(EquipmentPreset::getName).toList();
                    sel = model.addEquipmentPresetCopy(sel, uniqueCopyName(sel.getName(), names));
                    presetList.setSelectedValue(sel, true);
                    shared = false;
                } else if (choice != 0) {
                    return;
                }
            }
            String dlgTitle = sel.getName().isEmpty() ? model.categoryDisplayLabel(sel.getCategory()) : sel.getName();
            if (mode == SchemaMode.POWER) {
                PowerConnectorsConfigDialog dlg = new PowerConnectorsConfigDialog(topWindow(), dlgTitle,
                        PowerConnectorsConfigDialog.forPreset(model, sel), model, shared);
                dlg.setVisible(true);
            } else {
                CardsConfigDialog dlg = new CardsConfigDialog(topWindow(), dlgTitle,
                        CardsConfigDialog.forPreset(model, sel), model, shared);
                dlg.setVisible(true);
            }
        });
        Runnable deleteSelectedPreset = () -> {
            EquipmentPreset sel = presetList.getSelectedValue();
            if (sel != null && confirm(UiText.get("libraryForms", "library.deletePreset", sel.getName()))) {
                tryRun(() -> model.deleteEquipmentPreset(sel));
            }
        };
        JButton del = new JButton(libraryText("delete"));
        del.addActionListener(e -> deleteSelectedPreset.run());
        UiKit.bindDeleteKey(presetList, deleteSelectedPreset);
        JButton propose = new JButton(libraryText("propose"));
        propose.addActionListener(e -> {
            EquipmentPreset sel = presetList.getSelectedValue();
            if (sel != null) ProposeDialog.show(topWindow(), settings, "EQUIPMENT", sel.getName(), sel);
        });
        JButton copyEdit = new JButton(libraryText("copyAndEdit"));
        copyEdit.setToolTipText(libraryText("editAPersonalCopyOfThisPreset"));
        copyEdit.addActionListener(e -> {
            EquipmentPreset sel = presetList.getSelectedValue();
            if (sel == null || !model.isSharedEquipmentPreset(sel.getId())) return;
            List<String> names = model.getEquipmentPresets().stream().map(EquipmentPreset::getName).toList();
            EquipmentPreset copy = model.addEquipmentPresetCopy(sel, uniqueCopyName(sel.getName(), names));
            String generatedName = copy.getName();
            EquipmentPresetDialog.Result r = new EquipmentPresetDialog(topWindow(), model, copy).showDialog();
            if (r != null) {
                tryRun(() -> {
                    model.updateEquipmentPreset(copy, mode, r.category(), r.name(), r.description(),
                            r.customCategoryLabel(), r.company());
                    model.setEquipmentPresetSeries(copy, r.seriesId(), r.maxInputCards(), r.maxOutputCards());
                    if (r.category() == SchemaNodeType.CONTROLLER) {
                        model.setControllerPresetFields(copy, r.vendor(), r.portCount(), r.portBandwidthMbps(),
                                r.inputPortCount(), r.loopPort());
                    }
                });
            }
            if (settings.getSettings().getAuthToken() != null) {
                ProposeDialog.show(topWindow(), settings, "EQUIPMENT", copy.getName(),
                        proposalDraft(copy, sel.getId(), generatedName, sel.getName()), sel.getId());
            }
            presetList.setSelectedValue(copy, true);
        });
        crud.add(add);
        crud.add(edit);
        crud.add(cardsBtn);
        crud.add(del);
        crud.add(propose);
        crud.add(copyEdit);
        String presetSharedTip = UiText.get("libraryForms", "library.sharedHint");
        presetList.addListSelectionListener(e -> {
            EquipmentPreset sel = presetList.getSelectedValue();
            boolean shared = sel != null && model.isSharedEquipmentPreset(sel.getId());
            edit.setEnabled(sel != null && !shared);
            cardsBtn.setEnabled(sel != null);
            del.setEnabled(sel != null && !shared);
            propose.setEnabled(sel != null && !shared);
            copyEdit.setEnabled(shared);
            String tip = shared ? presetSharedTip : null;
            edit.setToolTipText(tip);
            cardsBtn.setToolTipText(shared ? libraryText("sharedItemReadOnly") : null);
            del.setToolTipText(tip);
            propose.setToolTipText(tip);
        });

        categoryList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                refreshPowerPresets();
            }
        });

        JPanel categoryPane = UiKit.vbox();
        categoryPane.add(UiKit.muted(UiText.get("libraryForms", "library.category")));
        categoryPane.add(categoryScroll);

        JPanel presetsPane = UiKit.vbox();
        presetsPane.add(UiKit.muted(UiText.get("libraryForms", "library.categoryPresets")));
        presetsPane.add(presetScroll);
        presetsPane.add(crud);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, categoryPane, presetsPane);
        split.setResizeWeight(0.28);
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setContinuousLayout(true);

        return (JPanel) UiKit.dynamicSection(title, listSectionBody(split));
    }

    // ---- библиотека кабелей/переходников (WireLabelDialog/PowerConnectorsConfigDialog) ----

    private JPanel buildCableLibrary() {
        cableList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        cableRenderer = new NamedRenderer<CableType>(
                c -> (c.getMode() == SchemaMode.POWER ? UiText.get("libraryForms", "library.powerTag") : UiText.get("libraryForms", "library.signalTag")) + c.getLabel(),
                c -> c.getFixedLengthM() != null ? UiText.get("libraryForms", "library.fixedLength", UiKit.fmt(c.getFixedLengthM())) : "",
                c -> model.isSharedCableType(c.getId()));
        cableList.setCellRenderer(cableRenderer);

        JPanel addRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        JButton add = new JButton(libraryText("addCable"));
        add.addActionListener(e -> {
            com.vjstb.ledscheme.ui.CableTypeDialog dlg = new com.vjstb.ledscheme.ui.CableTypeDialog(topWindow(), model);
            String label = dlg.showDialog();
            if (label != null) {
                tryRun(() -> model.addCableType(dlg.getMode(), label, dlg.getFixedLengthM()));
            }
        });
        Runnable deleteSelectedCable = () -> {
            CableType sel = cableList.getSelectedValue();
            if (sel != null && confirm(UiText.get("libraryForms", "library.deleteCable", sel.getLabel()))) {
                model.deleteCableType(sel);
            }
        };
        JButton del = new JButton(libraryText("delete"));
        del.addActionListener(e -> deleteSelectedCable.run());
        UiKit.bindDeleteKey(cableList, deleteSelectedCable);
        JButton propose = new JButton(libraryText("propose"));
        propose.addActionListener(e -> {
            CableType sel = cableList.getSelectedValue();
            if (sel != null) ProposeDialog.show(topWindow(), settings, "CABLE", sel.getLabel(), sel);
        });
        addRow.add(add);
        addRow.add(del);
        addRow.add(propose);
        String cableSharedTip = UiText.get("libraryForms", "library.sharedHint");
        cableList.addListSelectionListener(e -> {
            CableType sel = cableList.getSelectedValue();
            boolean shared = sel != null && model.isSharedCableType(sel.getId());
            del.setEnabled(sel != null && !shared);
            propose.setEnabled(sel != null && !shared);
            String tip = shared ? cableSharedTip : null;
            del.setToolTipText(tip);
            propose.setToolTipText(tip);
        });
        return (JPanel) UiKit.dynamicSection(libraryText("cables"), listSectionBody(cableScroll, addRow));
    }

    // ---- каталоги доступных длин катушек кабеля (для автоспецификации в "Выходных данных") ----

    private JPanel buildCableLengthProfileLibrary() {
        cableLengthProfileList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        cableLengthProfileRenderer = new NamedRenderer<CableLengthProfile>(
                p -> (p.getMode() == null ? "" : p.getMode() == SchemaMode.POWER ? UiText.get("libraryForms", "library.powerTag") : UiText.get("libraryForms", "library.signalTag"))
                        + p.getName(),
                p -> {
                    java.util.List<String> lens = new java.util.ArrayList<>();
                    for (Double len : p.getAvailableLengthsM()) {
                        lens.add(len == Math.floor(len) ? String.valueOf(len.intValue()) : String.valueOf(len));
                    }
                    String margin = p.getMarginPercent() == Math.floor(p.getMarginPercent())
                            ? String.valueOf((int) p.getMarginPercent()) : String.valueOf(p.getMarginPercent());
                    return UiText.get("libraryForms", "library.lengths", String.join(", ", lens), margin);
                },
                p -> model.isSharedCableLengthProfile(p.getId()));
        cableLengthProfileList.setCellRenderer(cableLengthProfileRenderer);

        JPanel addRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        JButton add = new JButton(libraryText("addCatalog"));
        add.addActionListener(e -> {
            CableLengthProfile created = new CableLengthProfileDialog(topWindow(), null).showDialog();
            if (created != null) {
                tryRun(() -> model.addCableLengthProfile(created));
            }
        });
        JButton edit = new JButton(libraryText("edit2"));
        edit.addActionListener(e -> {
            CableLengthProfile sel = cableLengthProfileList.getSelectedValue();
            if (sel != null) {
                CableLengthProfile edited = new CableLengthProfileDialog(topWindow(), sel).showDialog();
                if (edited != null) {
                    tryRun(() -> model.updateCableLengthProfile(edited));
                }
            }
        });
        Runnable deleteSelectedCableLengthProfile = () -> {
            CableLengthProfile sel = cableLengthProfileList.getSelectedValue();
            if (sel != null && confirm(UiText.get("libraryForms", "library.deleteLengthCatalog", sel.getName()))) {
                model.deleteCableLengthProfile(sel.getId());
            }
        };
        JButton del = new JButton(libraryText("delete"));
        del.addActionListener(e -> deleteSelectedCableLengthProfile.run());
        UiKit.bindDeleteKey(cableLengthProfileList, deleteSelectedCableLengthProfile);
        JButton propose = new JButton(libraryText("propose"));
        propose.addActionListener(e -> {
            CableLengthProfile sel = cableLengthProfileList.getSelectedValue();
            if (sel != null) ProposeDialog.show(topWindow(), settings, "CABLE_LENGTH_PROFILE", sel.getName(), sel);
        });
        JButton copyEdit = new JButton(libraryText("copyAndEdit"));
        copyEdit.setToolTipText(libraryText("editAPersonalCopyOfTheShared"));
        copyEdit.addActionListener(e -> {
            CableLengthProfile sel = cableLengthProfileList.getSelectedValue();
            if (sel == null || !model.isSharedCableLengthProfile(sel.getId())) return;
            List<String> names = model.getCableLengthProfiles().stream().map(CableLengthProfile::getName).toList();
            CableLengthProfile result = copySharedAndEdit(sel.getId(), sel.getName(), "CABLE_LENGTH_PROFILE",
                    () -> {
                        CableLengthProfile c = sel.copy();
                        c.setId(java.util.UUID.randomUUID().toString());
                        c.setName(uniqueCopyName(sel.getName(), names));
                        return c;
                    },
                    model::addCableLengthProfile,
                    seed -> new CableLengthProfileDialog(topWindow(), seed).showDialog(),
                    model::updateCableLengthProfile,
                    CableLengthProfile::getName);
            cableLengthProfileList.setSelectedValue(result, true);
        });
        addRow.add(add);
        addRow.add(edit);
        addRow.add(del);
        addRow.add(propose);
        addRow.add(copyEdit);
        String cableLengthSharedTip = UiText.get("libraryForms", "library.sharedHint");
        cableLengthProfileList.addListSelectionListener(e -> {
            CableLengthProfile sel = cableLengthProfileList.getSelectedValue();
            boolean shared = sel != null && model.isSharedCableLengthProfile(sel.getId());
            edit.setEnabled(sel != null && !shared);
            del.setEnabled(sel != null && !shared);
            propose.setEnabled(sel != null && !shared);
            copyEdit.setEnabled(shared);
            String tip = shared ? cableLengthSharedTip : null;
            edit.setToolTipText(tip);
            del.setToolTipText(tip);
            propose.setToolTipText(tip);
        });
        return (JPanel) UiKit.dynamicSection(libraryText("cableLengthCatalogs"), listSectionBody(cableLengthProfileScroll, addRow));
    }

    // ---- виды интерфейса (HDMI/DisplayPort/SDI/...) — общая справочная данные,
    //      добавление/изменение — только через отдельную админ-консоль
    //      (Task #135/v2.0); отсюда — просмотр, удаление СВОИХ личных записей
    //      (например, дублей/черновиков) и предложить новый вид ----

    /** Сентинел «роль не задана» в комбобоксе — сам JComboBox<InterfaceRole> с
     *  {@code null}-элементом работает штатно (см. renderer ниже), выделять
     *  отдельную строку-заглушку не нужно, в отличие от {@code NO_SUBCATEGORY}
     *  в EquipmentPresetDialog (там список — String, а не enum). */
    private static final InterfaceRole[] ROLE_OPTIONS_WITH_NONE;
    static {
        InterfaceRole[] values = InterfaceRole.values();
        ROLE_OPTIONS_WITH_NONE = new InterfaceRole[values.length + 1];
        System.arraycopy(values, 0, ROLE_OPTIONS_WITH_NONE, 1, values.length);
        // [0] остаётся null — «не задана».
    }

    private JPanel buildInterfaceTypeSection() {
        interfaceTypeList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        interfaceTypeRenderer = new NamedRenderer<InterfaceType>(
                InterfaceType::getName,
                t -> (t.getVersions().isEmpty() ? "" : String.join(", ", t.getVersions()) + " · ")
                        + UiText.get("libraryForms", "library.defaultRole",
                                t.getDefaultRole() == null ? UiText.get("libraryForms", "library.unset") : UiText.get("settingsChoices", "InterfaceRole." + t.getDefaultRole().name())),
                t -> model.isSharedInterfaceType(t.getId()));
        interfaceTypeList.setCellRenderer(interfaceTypeRenderer);

        JPanel addRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        Runnable deleteSelectedInterfaceType = () -> {
            InterfaceType sel = interfaceTypeList.getSelectedValue();
            if (sel != null && confirm(UiText.get("libraryForms", "library.deleteInterface", sel.getName()))) {
                model.deleteInterfaceType(sel.getId());
            }
        };
        JButton del = new JButton(libraryText("delete"));
        del.addActionListener(e -> deleteSelectedInterfaceType.run());
        UiKit.bindDeleteKey(interfaceTypeList, deleteSelectedInterfaceType);
        JButton propose = new JButton(libraryText("propose"));
        propose.addActionListener(e -> {
            InterfaceType sel = interfaceTypeList.getSelectedValue();
            if (sel != null) ProposeDialog.show(topWindow(), settings, "INTERFACE", sel.getName(), sel);
        });

        // Роль по умолчанию (docs/schema-ports-rework/PLAN.md, задача T5.1) — единственное
        // новое поле InterfaceType, которое стоит дать проставить прямо здесь, БЕЗ
        // отдельного диалога: у видов интерфейса в клиенте вообще нет полноценного
        // редактора — имя/версии добавляются/переименовываются ТОЛЬКО через
        // админ-консоль (Task #135/v2.0, см. комментарий у секции ниже) и полноценный
        // редактор роли по умолчанию для ОБЩЕЙ библиотеки — тоже её забота (T5.2). Но
        // ждать этого не нужно: личные (несинхронизированные) записи можно пометить
        // сразу же здесь — например, до предложения нового вида в общую библиотеку.
        JComboBox<InterfaceRole> defaultRoleCombo = new JComboBox<>(ROLE_OPTIONS_WITH_NONE);
        defaultRoleCombo.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> l, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(l, value, index, isSelected, cellHasFocus);
                setText(value == null ? libraryText("notSet") : UiText.get("settingsChoices", "InterfaceRole." + ((InterfaceRole) value).name()));
                return this;
            }
        });
        JButton applyRole = new JButton(libraryText("applyRole"));
        applyRole.addActionListener(e -> {
            InterfaceType sel = interfaceTypeList.getSelectedValue();
            if (sel == null || model.isSharedInterfaceType(sel.getId())) {
                return;
            }
            applyInterfaceTypeDefaultRole(sel, (InterfaceRole) defaultRoleCombo.getSelectedItem());
        });
        addRow.add(new JLabel(libraryText("defaultRole")));
        addRow.add(defaultRoleCombo);
        addRow.add(applyRole);
        addRow.add(del);
        addRow.add(propose);
        String sharedTip = UiText.get("libraryForms", "library.sharedHint");
        interfaceTypeList.addListSelectionListener(e -> {
            InterfaceType sel = interfaceTypeList.getSelectedValue();
            boolean shared = sel != null && model.isSharedInterfaceType(sel.getId());
            del.setEnabled(sel != null && !shared);
            propose.setEnabled(sel != null && !shared);
            defaultRoleCombo.setEnabled(sel != null && !shared);
            applyRole.setEnabled(sel != null && !shared);
            if (sel != null) {
                defaultRoleCombo.setSelectedItem(sel.getDefaultRole());
            }
            String tip = shared ? sharedTip : null;
            del.setToolTipText(tip);
            propose.setToolTipText(shared ? libraryText("alreadyInTheSharedLibrary") : null);
            defaultRoleCombo.setToolTipText(tip);
            applyRole.setToolTipText(tip);
        });
        return (JPanel) UiKit.dynamicSection(libraryText("interfaceTypes"), listSectionBody(interfaceTypeScroll, addRow));
    }

    /** Раньше роль писалась напрямую отдельным LibraryStore: во время T5.1 AppModel
     *  меняли параллельно. Теперь используем общий мутатор, чтобы сохранить
     *  уведомления и порядок фоновых записей библиотеки без конкурирующего writer. */
    private void applyInterfaceTypeDefaultRole(InterfaceType type, InterfaceRole role) {
        model.updateInterfaceTypeDefaultRole(type, role);
        refresh();
    }

    // ---- сетевое оборудование (каталог для Сетевого менеджера, ui.NetworkManagerPanel) ----
    //      Раньше был виден/редактируем ТОЛЬКО изнутри Сетевого менеджера (палитра
    //      каталога устройств, кнопка "+ Новый тип..." — только создание, без
    //      Изменить/Удалить/Предложить), хотя весь CRUD (add/update/delete,
    //      isSharedNetworkDeviceType) в AppModel уже был реализован — баг-репорт
    //      "сетевое оборудование не видно в библиотеках и недоступно для
    //      редактирования". Секция здесь — точная копия остальных (см. buildLibrary),
    //      просто даёт этому каталогу тот же полноценный доступ, что у CabinetType/
    //      ControllerType/CableType, вместо единственной точки входа через палитру.

    private JPanel buildNetworkDeviceLibrary() {
        networkDeviceList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        networkDeviceRenderer = new NamedRenderer<NetworkDeviceType>(
                NetworkDeviceType::getName,
                t -> com.vjstb.ledscheme.service.NetworkDeviceLabels.categoryLabel(t.getCategory()) + " · " + UiText.get("libraryForms", "library.ethernetPorts", Math.max(1, t.getEthernetPortCount()))
                        + (t.getOpticalPortCount() > 0 ? " · " + UiText.get("libraryForms", "library.opticalPorts", t.getOpticalPortCount()) : "")
                        + (t.getDescription() == null || t.getDescription().isEmpty() ? "" : " · " + t.getDescription())
                        + (t.getCompany() == null || t.getCompany().isEmpty() ? "" : UiText.get("libraryForms", "library.company", t.getCompany())),
                t -> model.isSharedNetworkDeviceType(t.getId()));
        networkDeviceList.setCellRenderer(networkDeviceRenderer);

        JPanel crud = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        JButton add = new JButton(libraryText("add"));
        add.addActionListener(e -> {
            NetworkDeviceType t = new NetworkDeviceTypeDialog(topWindow(), null).showDialog();
            if (t != null) tryRun(() -> model.addNetworkDeviceType(t));
        });
        JButton edit = new JButton(libraryText("edit2"));
        edit.addActionListener(e -> {
            NetworkDeviceType sel = networkDeviceList.getSelectedValue();
            if (sel == null) return;
            NetworkDeviceType t = new NetworkDeviceTypeDialog(topWindow(), sel).showDialog();
            if (t != null) tryRun(() -> model.updateNetworkDeviceType(t));
        });
        Runnable deleteSelectedNetworkDeviceType = () -> {
            NetworkDeviceType sel = networkDeviceList.getSelectedValue();
            if (sel != null && confirm(UiText.get("libraryForms", "library.deleteNetworkType", sel.getName()))) {
                tryRun(() -> model.deleteNetworkDeviceType(sel.getId()));
            }
        };
        JButton del = new JButton(libraryText("delete"));
        del.addActionListener(e -> deleteSelectedNetworkDeviceType.run());
        UiKit.bindDeleteKey(networkDeviceList, deleteSelectedNetworkDeviceType);
        JButton propose = new JButton(libraryText("propose"));
        propose.addActionListener(e -> {
            NetworkDeviceType sel = networkDeviceList.getSelectedValue();
            if (sel != null) ProposeDialog.show(topWindow(), settings, "NETWORK_DEVICE", sel.getName(), sel);
        });
        JButton copyEdit = new JButton(libraryText("copyAndEdit"));
        copyEdit.setToolTipText(libraryText("editAPersonalCopyOfTheShared2"));
        copyEdit.addActionListener(e -> {
            NetworkDeviceType sel = networkDeviceList.getSelectedValue();
            if (sel == null || !model.isSharedNetworkDeviceType(sel.getId())) return;
            List<String> names = model.getNetworkDeviceTypes().stream().map(NetworkDeviceType::getName).toList();
            NetworkDeviceType result = copySharedAndEdit(sel.getId(), sel.getName(), "NETWORK_DEVICE",
                    () -> {
                        NetworkDeviceType t = sel.copy();
                        t.setId(java.util.UUID.randomUUID().toString());
                        t.setName(uniqueCopyName(sel.getName(), names));
                        return t;
                    },
                    model::addNetworkDeviceType,
                    seed -> new NetworkDeviceTypeDialog(topWindow(), seed).showDialog(),
                    model::updateNetworkDeviceType,
                    NetworkDeviceType::getName);
            networkDeviceList.setSelectedValue(result, true);
        });
        crud.add(add);
        crud.add(edit);
        crud.add(del);
        crud.add(propose);
        crud.add(copyEdit);
        String sharedTip = UiText.get("libraryForms", "library.sharedHint");
        networkDeviceList.addListSelectionListener(e -> {
            NetworkDeviceType sel = networkDeviceList.getSelectedValue();
            boolean shared = sel != null && model.isSharedNetworkDeviceType(sel.getId());
            edit.setEnabled(sel != null && !shared);
            del.setEnabled(sel != null && !shared);
            propose.setEnabled(sel != null && !shared);
            copyEdit.setEnabled(shared);
            String tip = shared ? sharedTip : null;
            edit.setToolTipText(tip);
            del.setToolTipText(tip);
            propose.setToolTipText(tip);
        });
        return (JPanel) UiKit.dynamicSection(libraryText("networkEquipmentLibrary"),
                listSectionBody(networkDeviceScroll, crud));
    }

    // ---- приёмные карты и блоки питания модульных экранов (docs/receiver-cards/PLAN.md, раздел 8) ----
    //      Две секции по образцу сетевого оборудования: Добавить/Изменить/Удалить/Предложить/Скопировать и править.

    private static String optionalPart(String key, Number value) {
        return value == null ? "" : " · " + UiText.get("libraryForms", key, UiKit.fmt(value.doubleValue()));
    }

    private JPanel buildReceiverCardLibrary() {
        receiverCardList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        receiverCardRenderer = new NamedRenderer<ReceiverCardType>(
                ReceiverCardType::getName,
                t -> (t.getVendor() == null || t.getVendor().isEmpty() ? "" : t.getVendor() + " · ")
                        + (t.getModuleOutputs() == null ? UiText.get("libraryForms", "library.noOutputs") : UiText.get("libraryForms", "library.moduleOutputs", t.getModuleOutputs()))
                        + optionalPart("library.ribbon", t.getRibbonLengthMm())
                        + optionalPart("library.pixels", t.getMaxPixels())
                        + (t.getCompany() == null || t.getCompany().isEmpty() ? "" : UiText.get("libraryForms", "library.company", t.getCompany())),
                t -> model.isSharedReceiverCardType(t.getId()));
        receiverCardList.setCellRenderer(receiverCardRenderer);

        JPanel crud = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        JButton add = new JButton(libraryText("add"));
        add.addActionListener(e -> {
            ReceiverCardType t = new ReceiverCardTypeDialog(topWindow(), null).showDialog();
            if (t != null) tryRun(() -> model.addReceiverCardType(t));
        });
        JButton edit = new JButton(libraryText("edit2"));
        edit.addActionListener(e -> {
            ReceiverCardType sel = receiverCardList.getSelectedValue();
            if (sel == null) return;
            ReceiverCardType t = new ReceiverCardTypeDialog(topWindow(), sel).showDialog();
            if (t != null) tryRun(() -> model.updateReceiverCardType(t));
        });
        Runnable deleteSelected = () -> {
            ReceiverCardType sel = receiverCardList.getSelectedValue();
            if (sel != null && confirm(UiText.get("libraryForms", "library.deleteCard", sel.getName()))) {
                tryRun(() -> model.deleteReceiverCardType(sel.getId()));
            }
        };
        JButton del = new JButton(libraryText("delete"));
        del.addActionListener(e -> deleteSelected.run());
        UiKit.bindDeleteKey(receiverCardList, deleteSelected);
        JButton propose = new JButton(libraryText("propose"));
        propose.addActionListener(e -> {
            ReceiverCardType sel = receiverCardList.getSelectedValue();
            if (sel != null) ProposeDialog.show(topWindow(), settings, "RECEIVER_CARD", sel.getName(), sel);
        });
        JButton copyEdit = new JButton(libraryText("copyAndEdit"));
        copyEdit.setToolTipText(libraryText("editAPersonalCopyOfTheShared3"));
        copyEdit.addActionListener(e -> {
            ReceiverCardType sel = receiverCardList.getSelectedValue();
            if (sel == null || !model.isSharedReceiverCardType(sel.getId())) return;
            List<String> names = model.getReceiverCardTypes().stream().map(ReceiverCardType::getName).toList();
            ReceiverCardType result = copySharedAndEdit(sel.getId(), sel.getName(), "RECEIVER_CARD",
                    () -> {
                        ReceiverCardType t = sel.copy();
                        t.setId(java.util.UUID.randomUUID().toString());
                        t.setName(uniqueCopyName(sel.getName(), names));
                        return t;
                    },
                    model::addReceiverCardType,
                    seed -> new ReceiverCardTypeDialog(topWindow(), seed).showDialog(),
                    model::updateReceiverCardType,
                    ReceiverCardType::getName);
            receiverCardList.setSelectedValue(result, true);
        });
        crud.add(add);
        crud.add(edit);
        crud.add(del);
        crud.add(propose);
        crud.add(copyEdit);
        String sharedTip = UiText.get("libraryForms", "library.sharedHint");
        receiverCardList.addListSelectionListener(e -> {
            ReceiverCardType sel = receiverCardList.getSelectedValue();
            boolean shared = sel != null && model.isSharedReceiverCardType(sel.getId());
            edit.setEnabled(sel != null && !shared);
            del.setEnabled(sel != null && !shared);
            propose.setEnabled(sel != null && !shared);
            copyEdit.setEnabled(shared);
            String tip = shared ? sharedTip : null;
            edit.setToolTipText(tip);
            del.setToolTipText(tip);
            propose.setToolTipText(tip);
        });
        return (JPanel) UiKit.dynamicSection(libraryText("receivingCardsModularScreens"),
                listSectionBody(receiverCardScroll, crud));
    }

    private JPanel buildPowerSupplyLibrary() {
        powerSupplyList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        powerSupplyRenderer = new NamedRenderer<PowerSupplyType>(
                PowerSupplyType::getName,
                t -> (t.getVendor() == null || t.getVendor().isEmpty() ? "" : t.getVendor() + " · ")
                        + (t.getOutputs() == null ? UiText.get("libraryForms", "library.noLeads") : UiText.get("libraryForms", t.isCardOutput() ? "library.supplyWithCard" : "library.supplyOutputs", t.getOutputs()))
                        + optionalPart("library.watts", t.getRatedPowerW())
                        + optionalPart("library.cable", t.getCableLengthMm())
                        + (t.getCompany() == null || t.getCompany().isEmpty() ? "" : UiText.get("libraryForms", "library.company", t.getCompany())),
                t -> model.isSharedPowerSupplyType(t.getId()));
        powerSupplyList.setCellRenderer(powerSupplyRenderer);

        JPanel crud = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        JButton add = new JButton(libraryText("add"));
        add.addActionListener(e -> {
            PowerSupplyType t = new PowerSupplyTypeDialog(topWindow(), null).showDialog();
            if (t != null) tryRun(() -> model.addPowerSupplyType(t));
        });
        JButton edit = new JButton(libraryText("edit2"));
        edit.addActionListener(e -> {
            PowerSupplyType sel = powerSupplyList.getSelectedValue();
            if (sel == null) return;
            PowerSupplyType t = new PowerSupplyTypeDialog(topWindow(), sel).showDialog();
            if (t != null) tryRun(() -> model.updatePowerSupplyType(t));
        });
        Runnable deleteSelected = () -> {
            PowerSupplyType sel = powerSupplyList.getSelectedValue();
            if (sel != null && confirm(UiText.get("libraryForms", "library.deleteSupply", sel.getName()))) {
                tryRun(() -> model.deletePowerSupplyType(sel.getId()));
            }
        };
        JButton del = new JButton(libraryText("delete"));
        del.addActionListener(e -> deleteSelected.run());
        UiKit.bindDeleteKey(powerSupplyList, deleteSelected);
        JButton propose = new JButton(libraryText("propose"));
        propose.addActionListener(e -> {
            PowerSupplyType sel = powerSupplyList.getSelectedValue();
            if (sel != null) ProposeDialog.show(topWindow(), settings, "POWER_SUPPLY", sel.getName(), sel);
        });
        JButton copyEdit = new JButton(libraryText("copyAndEdit"));
        copyEdit.setToolTipText(libraryText("editAPersonalCopyOfTheShared4"));
        copyEdit.addActionListener(e -> {
            PowerSupplyType sel = powerSupplyList.getSelectedValue();
            if (sel == null || !model.isSharedPowerSupplyType(sel.getId())) return;
            List<String> names = model.getPowerSupplyTypes().stream().map(PowerSupplyType::getName).toList();
            PowerSupplyType result = copySharedAndEdit(sel.getId(), sel.getName(), "POWER_SUPPLY",
                    () -> {
                        PowerSupplyType t = sel.copy();
                        t.setId(java.util.UUID.randomUUID().toString());
                        t.setName(uniqueCopyName(sel.getName(), names));
                        return t;
                    },
                    model::addPowerSupplyType,
                    seed -> new PowerSupplyTypeDialog(topWindow(), seed).showDialog(),
                    model::updatePowerSupplyType,
                    PowerSupplyType::getName);
            powerSupplyList.setSelectedValue(result, true);
        });
        crud.add(add);
        crud.add(edit);
        crud.add(del);
        crud.add(propose);
        crud.add(copyEdit);
        String sharedTip = UiText.get("libraryForms", "library.sharedHint");
        powerSupplyList.addListSelectionListener(e -> {
            PowerSupplyType sel = powerSupplyList.getSelectedValue();
            boolean shared = sel != null && model.isSharedPowerSupplyType(sel.getId());
            edit.setEnabled(sel != null && !shared);
            del.setEnabled(sel != null && !shared);
            propose.setEnabled(sel != null && !shared);
            copyEdit.setEnabled(shared);
            String tip = shared ? sharedTip : null;
            edit.setToolTipText(tip);
            del.setToolTipText(tip);
            propose.setToolTipText(tip);
        });
        return (JPanel) UiKit.dynamicSection(libraryText("powerSuppliesModularScreens"),
                listSectionBody(powerSupplyScroll, crud));
    }

    // ---- каталог "Тип разъёма" в диалоге разъёмов питания распределения
    //      (PowerConnectorsConfigDialog) — баг-репорт 2026-09-30: раньше жёстко
    //      зашитый список без возможности редактирования. Только имя, поэтому без
    //      отдельного диалога-редактора (JOptionPane.showInputDialog, как у
    //      addProject/renameGroup). Пока без "Предложить…"/общих элементов — см.
    //      class-javadoc PowerConnectorPreset про синхронизацию с сервером позже. ----

    private JPanel buildPowerConnectorPresetLibrary() {
        powerConnectorPresetList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        powerConnectorPresetRenderer = new NamedRenderer<>(PowerConnectorPreset::getName, p -> "");
        powerConnectorPresetList.setCellRenderer(powerConnectorPresetRenderer);

        JPanel crud = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        JButton add = new JButton(libraryText("addConnector2"));
        add.addActionListener(e -> {
            String name = JOptionPane.showInputDialog(this, libraryText("connectorName"), "");
            if (name != null && !name.trim().isEmpty()) {
                tryRun(() -> {
                    PowerConnectorPreset p = model.addPowerConnectorPreset(name);
                    powerConnectorPresetList.setSelectedValue(p, true);
                });
            }
        });
        JButton rename = new JButton(libraryText("rename"));
        rename.addActionListener(e -> {
            PowerConnectorPreset sel = powerConnectorPresetList.getSelectedValue();
            if (sel == null) return;
            String name = JOptionPane.showInputDialog(this, libraryText("connectorName"), sel.getName());
            if (name != null && !name.trim().isEmpty() && !name.trim().equals(sel.getName())) {
                tryRun(() -> model.renamePowerConnectorPreset(sel, name));
            }
        });
        Runnable deleteSelectedPowerConnectorPreset = () -> {
            PowerConnectorPreset sel = powerConnectorPresetList.getSelectedValue();
            if (sel != null && confirm(UiText.get("libraryForms", "library.deleteConnector", sel.getName()))) {
                model.deletePowerConnectorPreset(sel);
            }
        };
        JButton del = new JButton(libraryText("delete"));
        del.addActionListener(e -> deleteSelectedPowerConnectorPreset.run());
        UiKit.bindDeleteKey(powerConnectorPresetList, deleteSelectedPowerConnectorPreset);
        crud.add(add);
        crud.add(rename);
        crud.add(del);
        powerConnectorPresetList.addListSelectionListener(e -> {
            boolean has = powerConnectorPresetList.getSelectedValue() != null;
            rename.setEnabled(has);
            del.setEnabled(has);
        });
        return (JPanel) UiKit.dynamicSection(libraryText("powerConnectorsConnectorTypeList"),
                listSectionBody(powerConnectorPresetScroll, crud));
    }

    // ---- оборудование сигнала: слева тип оборудования, справа его карты-шаблоны ----

    private JPanel buildSignalEquipmentSection() {
        signalCategoryList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        signalCategoryList.setCellRenderer(categoryRenderer());
        for (SchemaNodeType t : EQUIPMENT_CATEGORIES) {
            signalCategoryModel.addElement(t);
        }
        signalCategoryList.setSelectedIndex(0);
        signalCategoryScroll.setMinimumSize(new Dimension(150, 120));

        signalPresetList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        signalPresetList.setCellRenderer(new NamedRenderer<EquipmentPreset>(
                EquipmentPreset::getName,
                p -> (p.getDescription() == null || p.getDescription().isEmpty() ? "" : p.getDescription() + " · ")
                        + UiText.get("libraryForms", "library.cardCount", model.cardTemplatesOf(p).size()) + seriesSuffix(p)
                        + (p.getCompany() == null || p.getCompany().isEmpty() ? "" : UiText.get("libraryForms", "library.company", p.getCompany())),
                p -> model.isSharedEquipmentPreset(p.getId())));
        signalPresetScroll.setMinimumSize(new Dimension(180, 120));

        JPanel categoryPane = UiKit.vbox();
        categoryPane.add(UiKit.muted(UiText.get("libraryForms", "library.category")));
        categoryPane.add(signalCategoryScroll);

        JPanel left = UiKit.vbox();
        left.add(UiKit.muted(UiText.get("libraryForms", "library.categoryEquipment")));
        left.add(signalPresetScroll);
        JPanel leftCrud = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        JButton add = new JButton(libraryText("add"));
        add.addActionListener(e -> {
            EquipmentPresetDialog.Result r = new EquipmentPresetDialog(topWindow(), model, null,
                    selectedOrFirstCategory(signalCategoryList)).withCustomCategory(signalCategoryList.getSelectedValue()).showDialog();
            if (r != null) {
                tryRun(() -> {
                    EquipmentPreset created = model.addEquipmentPreset(SchemaMode.SIGNAL, r.category(), r.name(),
                            r.description(), null, r.customCategoryLabel(), r.company());
                    model.setEquipmentPresetSeries(created, r.seriesId(), r.maxInputCards(), r.maxOutputCards());
                    if (r.category() == SchemaNodeType.CONTROLLER) {
                        model.setControllerPresetFields(created, r.vendor(), r.portCount(), r.portBandwidthMbps(),
                                r.inputPortCount(), r.loopPort());
                    }
                });
            }
        });
        JButton edit = new JButton(libraryText("edit2"));
        edit.addActionListener(e -> {
            EquipmentPreset sel = signalPresetList.getSelectedValue();
            if (sel == null) return;
            EquipmentPresetDialog.Result r = new EquipmentPresetDialog(topWindow(), model, sel).showDialog();
            if (r != null) {
                tryRun(() -> {
                    model.updateEquipmentPreset(sel, SchemaMode.SIGNAL, r.category(), r.name(), r.description(),
                            r.customCategoryLabel(), r.company());
                    model.setEquipmentPresetSeries(sel, r.seriesId(), r.maxInputCards(), r.maxOutputCards());
                    if (r.category() == SchemaNodeType.CONTROLLER) {
                        model.setControllerPresetFields(sel, r.vendor(), r.portCount(), r.portBandwidthMbps(),
                                r.inputPortCount(), r.loopPort());
                    }
                });
            }
        });
        Runnable deleteSelectedSignalPreset = () -> {
            EquipmentPreset sel = signalPresetList.getSelectedValue();
            if (sel != null && confirm(UiText.get("libraryForms", "library.deleteEquipment", sel.getName()))) {
                tryRun(() -> model.deleteEquipmentPreset(sel));
            }
        };
        JButton del = new JButton(libraryText("delete"));
        del.addActionListener(e -> deleteSelectedSignalPreset.run());
        UiKit.bindDeleteKey(signalPresetList, deleteSelectedSignalPreset);
        JButton propose = new JButton(libraryText("propose"));
        propose.addActionListener(e -> {
            EquipmentPreset sel = signalPresetList.getSelectedValue();
            if (sel != null) ProposeDialog.show(topWindow(), settings, "EQUIPMENT", sel.getName(), sel);
        });
        JButton copyEdit = new JButton(libraryText("copyAndEdit"));
        copyEdit.setToolTipText(libraryText("editAPersonalCopyOfTheShared5"));
        copyEdit.addActionListener(e -> {
            EquipmentPreset sel = signalPresetList.getSelectedValue();
            if (sel == null || !model.isSharedEquipmentPreset(sel.getId())) return;
            List<String> names = model.getEquipmentPresets().stream().map(EquipmentPreset::getName).toList();
            EquipmentPreset copy = model.addEquipmentPresetCopy(sel, uniqueCopyName(sel.getName(), names));
            String generatedName = copy.getName();
            EquipmentPresetDialog.Result r = new EquipmentPresetDialog(topWindow(), model, copy).showDialog();
            if (r != null) {
                tryRun(() -> {
                    model.updateEquipmentPreset(copy, SchemaMode.SIGNAL, r.category(), r.name(),
                            r.description(), r.customCategoryLabel(), r.company());
                    model.setEquipmentPresetSeries(copy, r.seriesId(), r.maxInputCards(), r.maxOutputCards());
                    if (r.category() == SchemaNodeType.CONTROLLER) {
                        model.setControllerPresetFields(copy, r.vendor(), r.portCount(), r.portBandwidthMbps(),
                                r.inputPortCount(), r.loopPort());
                    }
                });
            }
            if (settings.getSettings().getAuthToken() != null) {
                ProposeDialog.show(topWindow(), settings, "EQUIPMENT", copy.getName(),
                        proposalDraft(copy, sel.getId(), generatedName, sel.getName()), sel.getId());
            }
            signalPresetList.setSelectedValue(copy, true);
        });
        leftCrud.add(add);
        leftCrud.add(edit);
        leftCrud.add(del);
        leftCrud.add(propose);
        leftCrud.add(copyEdit);
        left.add(leftCrud);

        signalCategoryList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                refreshSignalPresets();
            }
        });

        signalCardList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        signalCardList.setCellRenderer(new NamedRenderer<SchemaCard>(SchemaCard::getName, SchemaCard::portsSummary));
        signalCardScroll.setMinimumSize(new Dimension(200, 120));

        JPanel right = UiKit.vbox();
        right.add(UiKit.muted(UiText.get("libraryForms", "library.cardTemplates")));
        right.add(signalCardScroll);
        signalSeriesInfo.setForeground(com.vjstb.ledscheme.ui.Palette.MUTED);
        right.add(signalSeriesInfo);
        JPanel rightCrud = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        JButton cardAdd = new JButton(libraryText("addCard"));
        cardAdd.addActionListener(e -> {
            EquipmentPreset sel = signalPresetList.getSelectedValue();
            if (sel == null) {
                JOptionPane.showMessageDialog(this, libraryText("selectAnEquipmentTypeOnTheLeft"),
                        libraryText("cards"), JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            sel = editablePresetOrFork(sel, signalPresetList);
            if (sel == null) return;
            CardsConfigDialog dlg = new CardsConfigDialog(topWindow(), sel.getName(),
                    CardsConfigDialog.forPreset(model, sel), model);
            dlg.setVisible(true);
        });
        JButton cardCopy = new JButton(libraryText("copyFrom"));
        cardCopy.addActionListener(e -> {
            EquipmentPreset picked = signalPresetList.getSelectedValue();
            if (picked == null) {
                JOptionPane.showMessageDialog(this, libraryText("selectTheEquipmentTypeOnTheLeft"), libraryText("copyCards"), JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            copyCardsFromOtherEquipment(picked);
        });
        Runnable editSelectedSignalCard = () -> {
            EquipmentPreset picked = signalPresetList.getSelectedValue();
            SchemaCard card = signalCardList.getSelectedValue();
            if (picked == null || card == null) {
                JOptionPane.showMessageDialog(this, libraryText("selectACardTemplateOnTheRight"), libraryText("cards"),
                        JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            if (model.isSeriesCard(picked, card.getId())) {
                JOptionPane.showMessageDialog(this, UiText.get("libraryForms", "library.seriesCard", card.getName()), libraryText("cards"),
                        JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            EquipmentPreset target = editablePresetOrFork(picked, signalPresetList);
            if (target == null) return;
            CardsConfigDialog dlg = new CardsConfigDialog(topWindow(), target.getName(),
                    CardsConfigDialog.forPreset(model, target), model);
            dlg.editCard(card.getId(), card.getName());
            dlg.setVisible(true);
        };
        JButton cardEdit = new JButton(libraryText("editCard"));
        cardEdit.addActionListener(e -> editSelectedSignalCard.run());
        signalCardList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2 && javax.swing.SwingUtilities.isLeftMouseButton(e)
                        && signalCardList.locationToIndex(e.getPoint()) >= 0) {
                    editSelectedSignalCard.run();
                }
            }
        });
        Runnable deleteSelectedSignalCard = () -> {
            EquipmentPreset picked = signalPresetList.getSelectedValue();
            SchemaCard card = signalCardList.getSelectedValue();
            if (picked == null || card == null) return;
            if (model.isSeriesCard(picked, card.getId())) {
                JOptionPane.showMessageDialog(this, UiText.get("libraryForms", "library.seriesCard", card.getName()), libraryText("cards"),
                        JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            if (!confirm(UiText.get("libraryForms", "library.deleteTemplate", card.getName()))) return;
            EquipmentPreset sel = editablePresetOrFork(picked, signalPresetList);
            if (sel == null) return;
            tryRun(() -> model.removeCardFromPreset(sel, card.getId()));
        };
        JButton cardDel = new JButton(libraryText("deleteCard"));
        cardDel.addActionListener(e -> deleteSelectedSignalCard.run());
        UiKit.bindDeleteKey(signalCardList, deleteSelectedSignalCard);
        JButton defaultLoadoutBtn = new JButton(libraryText("default"));
        defaultLoadoutBtn.setToolTipText(libraryText("chooseTheInitialCardsForNewBlocks"));
        defaultLoadoutBtn.addActionListener(e -> {
            EquipmentPreset sel = signalPresetList.getSelectedValue();
            if (sel == null) {
                JOptionPane.showMessageDialog(this, libraryText("selectAnEquipmentTypeOnTheLeft"),
                        libraryText("defaultLoadout"), JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            if (model.cardTemplatesOf(sel).isEmpty()) {
                JOptionPane.showMessageDialog(this, libraryText("addAtLeastOneTemplateUsingAdd"), libraryText("defaultLoadout"),
                        JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            EquipmentPreset target = editablePresetOrFork(sel, signalPresetList);
            if (target == null) return;
            List<String> order = new AssembleCardsDialog(topWindow(), target, model.cardTemplatesOf(target),
                    target.getDefaultCardTemplateIds(),
                    UiText.get("libraryForms", "library.defaultConfiguration", target.getName()), UiText.get("libraryForms", "library.saveDefaults")).showDialog();
            if (order != null) {
                tryRun(() -> model.setDefaultCardLoadout(target, order));
            }
        });
        rightCrud.add(cardAdd);
        rightCrud.add(cardEdit);
        rightCrud.add(cardCopy);
        rightCrud.add(cardDel);
        rightCrud.add(defaultLoadoutBtn);
        right.add(rightCrud);
        right.add(UiKit.vgap(6));

        String signalPresetSharedTip = UiText.get("libraryForms", "library.sharedHint");
        signalPresetList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                refreshSignalCards();
            }
            EquipmentPreset sel = signalPresetList.getSelectedValue();
            boolean shared = sel != null && model.isSharedEquipmentPreset(sel.getId());
            edit.setEnabled(sel != null && !shared);
            del.setEnabled(sel != null && !shared);
            propose.setEnabled(sel != null && !shared);
            copyEdit.setEnabled(shared);
            cardAdd.setEnabled(sel != null);
            cardEdit.setEnabled(sel != null);
            cardCopy.setEnabled(sel != null);
            cardDel.setEnabled(sel != null);
            defaultLoadoutBtn.setEnabled(sel != null);
            String tip = shared ? signalPresetSharedTip : null;
            String forkTip = shared ? UiText.get("libraryForms", "library.createsCopy") : null;
            edit.setToolTipText(tip);
            del.setToolTipText(tip);
            propose.setToolTipText(tip);
            cardAdd.setToolTipText(forkTip);
            cardEdit.setToolTipText(forkTip != null ? forkTip : libraryText("openTheSelectedCardForEditingOr"));
            cardCopy.setToolTipText(forkTip != null ? forkTip
                    : libraryText("copyCardTemplatesFromOtherEquipmentTo"));
            cardDel.setToolTipText(forkTip);
            defaultLoadoutBtn.setToolTipText(forkTip != null ? forkTip
                    : libraryText("chooseTheInitialCardsForNewBlocks"));
        });

        JSplitPane presetsAndCards = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
        presetsAndCards.setResizeWeight(0.45);
        presetsAndCards.setBorder(BorderFactory.createEmptyBorder());
        presetsAndCards.setContinuousLayout(true);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, categoryPane, presetsAndCards);
        split.setResizeWeight(0.2);
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setContinuousLayout(true);
        // Раньше здесь был отдельный жёсткий предел ширины (Task #95/v1.5) — больше
        // не нужен: ширина уже ограничена на уровне секции (см. applyContentWidth),
        // а BorderLayout/BoxLayout сами передают эту фактическую ширину вниз до
        // split, не требуя дублирующего предела здесь же.

        return (JPanel) UiKit.dynamicSection(libraryText("signalEquipmentDiagramPresets"), listSectionBody(split));
    }

    /** «Копировать из…»: диалог «оборудование-источник + какие карты», копии добавляются в {@code picked}
     *  (общее оборудование — через личную копию, как и при остальной правке карт). */
    private void copyCardsFromOtherEquipment(EquipmentPreset picked) {
        List<EquipmentPreset> sources = new java.util.ArrayList<>();
        for (EquipmentPreset p : model.getEquipmentPresets()) {
            if (p.getMode() == SchemaMode.SIGNAL && p != picked && !model.cardTemplatesOf(p).isEmpty()) {
                sources.add(p);
            }
        }
        if (sources.isEmpty()) {
            JOptionPane.showMessageDialog(this, libraryText("noOtherEquipmentHasCardsToCopy"),
                    libraryText("copyCards"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JComboBox<EquipmentPreset> sourceBox = new JComboBox<>(sources.toArray(new EquipmentPreset[0]));
        sourceBox.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                    boolean sel, boolean focus) {
                EquipmentPreset p = (EquipmentPreset) value;
                String name = p == null ? "" : (p.getName() == null ? "" : p.getName())
                        + (p.getCompany() == null || p.getCompany().isBlank() ? "" : " (" + p.getCompany() + ")");
                return super.getListCellRendererComponent(list, name, index, sel, focus);
            }
        });
        DefaultListModel<SchemaCard> cardModel = new DefaultListModel<>();
        JList<SchemaCard> cardPick = new JList<>(cardModel);
        cardPick.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        cardPick.setCellRenderer(new NamedRenderer<SchemaCard>(SchemaCard::getName, SchemaCard::portsSummary));
        Runnable fill = () -> {
            cardModel.clear();
            EquipmentPreset src = (EquipmentPreset) sourceBox.getSelectedItem();
            if (src != null) {
                model.cardTemplatesOf(src).forEach(cardModel::addElement);
                cardPick.setSelectionInterval(0, cardModel.size() - 1);
            }
        };
        sourceBox.addActionListener(e -> fill.run());
        fill.run();

        JPanel content = new JPanel(new java.awt.BorderLayout(4, 4));
        JPanel top = new JPanel(new java.awt.BorderLayout(4, 4));
        top.add(new javax.swing.JLabel(libraryText("copyFrom2")), java.awt.BorderLayout.WEST);
        top.add(sourceBox, java.awt.BorderLayout.CENTER);
        content.add(top, java.awt.BorderLayout.NORTH);
        JScrollPane pickScroll = new JScrollPane(cardPick);
        pickScroll.setPreferredSize(new Dimension(420, 200));
        content.add(pickScroll, java.awt.BorderLayout.CENTER);
        content.add(new javax.swing.JLabel(UiText.get("libraryForms", "library.cardDestination", picked.getName())),
                java.awt.BorderLayout.SOUTH);
        if (JOptionPane.showConfirmDialog(this, content, libraryText("copyCardsFromOtherEquipment"),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        List<SchemaCard> chosen = cardPick.getSelectedValuesList();
        if (chosen.isEmpty()) {
            return;
        }
        EquipmentPreset target = editablePresetOrFork(picked, signalPresetList);
        if (target == null) {
            return;
        }
        tryRun(() -> model.copyCardsToPreset(target, chosen));
    }

    /** « · серия X» в строке списка пресетов (серия задана и есть в локальной библиотеке). */
    private String seriesSuffix(EquipmentPreset p) {
        com.vjstb.ledscheme.model.EquipmentSeries s = model.seriesOf(p);
        return s == null ? "" : UiText.get("libraryForms", "library.seriesSuffix", s.getName());
    }

    /** Строка под списком карт: серия модели и её лимиты входных/выходных карт (запрос 2026-10-02). */
    private String seriesInfoText(EquipmentPreset sel) {
        if (sel == null) {
            return " ";
        }
        com.vjstb.ledscheme.model.EquipmentSeries series = model.seriesOf(sel);
        if (series == null && sel.getSeriesId() == null && sel.getMaxInputCards() == null
                && sel.getMaxOutputCards() == null) {
            return " ";
        }
        StringBuilder sb = new StringBuilder();
        if (series == null && sel.getSeriesId() != null) {
            sb.append(UiText.get("libraryForms", "library.missingSeries"));
        }
        if (series != null) {
            sb.append(UiText.get("libraryForms", "library.series", series.getName()));
        }
        if (sel.getMaxInputCards() != null || sel.getMaxOutputCards() != null) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append(UiText.get("libraryForms", "library.seriesLimits",
                    sel.getMaxInputCards() == null ? "∞" : sel.getMaxInputCards().toString(),
                    sel.getMaxOutputCards() == null ? "∞" : sel.getMaxOutputCards().toString()));
        }
        return sb.toString();
    }

    private void refreshSignalCards() {
        EquipmentPreset sel = signalPresetList.getSelectedValue();
        List<SchemaCard> cards = sel == null ? List.of() : model.cardTemplatesOf(sel);
        syncList(signalCardModel, cards);
        signalSeriesInfo.setText(seriesInfoText(sel));
        // Внутри JSplitPane — ширина уже ограничена его долей (см. применение
        // contentWidth к секции в applyContentWidth), список сам растягивается
        // на выделенную ему часть (capWidth=false), а не на отдельно заданную ширину.
        ListSizing.fit(signalCardList, signalCardScroll, 2, 6, false);
    }

    /** Пересобирает список пресетов ПИТАНИЯ под текущую выбранную категорию (левая
     *  панель дерева библиотеки) — вызывается и из refresh(), и при смене категории. */
    private void refreshPowerPresets() {
        EquipmentPreset selPreset = powerPresetList.getSelectedValue();
        SchemaNodeType category = selectedOrFirstCategory(powerCategoryList);
        List<EquipmentPreset> presets = presetsForModeAndCategory(SchemaMode.POWER, category).stream()
                .filter(p -> !(powerCategoryList.getSelectedValue() instanceof String label) || label.equals(p.getCustomCategoryLabel())).toList();
        syncList(powerPresetModel, presets);
        ListSizing.fit(powerPresetList, powerPresetScroll, 2, 8, false);
        if (selPreset != null && presets.contains(selPreset)) {
            powerPresetList.setSelectedValue(selPreset, false);
        }
    }

    /** То же для СИГНАЛА — плюс пересобирает список карт справа (см. refreshSignalCards),
     *  т.к. смена категории обычно меняет и текущий выбранный пресет (карты — его). */
    private void refreshSignalPresets() {
        EquipmentPreset selPreset = signalPresetList.getSelectedValue();
        SchemaNodeType category = selectedOrFirstCategory(signalCategoryList);
        List<EquipmentPreset> presets = presetsForModeAndCategory(SchemaMode.SIGNAL, category).stream()
                .filter(p -> !(signalCategoryList.getSelectedValue() instanceof String label) || label.equals(p.getCustomCategoryLabel())).toList();
        syncList(signalPresetModel, presets);
        ListSizing.fit(signalPresetList, signalPresetScroll, 2, 8, false);
        if (selPreset != null && presets.contains(selPreset)) {
            signalPresetList.setSelectedValue(selPreset, false);
        }
        refreshSignalCards();
    }

    private void refreshCategories(JList<Object> list, DefaultListModel<Object> entries) {
        var values = new java.util.ArrayList<Object>();
        for (SchemaNodeType type : EQUIPMENT_CATEGORIES) {
            values.add(type);
            if (type == SchemaNodeType.CUSTOM) values.addAll(model.getCustomEquipmentCategories());
        }
        if (java.util.Collections.list(entries.elements()).equals(values)) return;
        Object selected = list.getSelectedValue();
        entries.clear(); for (Object value : values) entries.addElement(value);
        if (values.contains(selected)) list.setSelectedValue(selected, false); else list.setSelectedIndex(0);
    }

    private void refresh() {
        refreshCategories(powerCategoryList, powerCategoryModel);
        refreshCategories(signalCategoryList, signalCategoryModel);
        int w = listWidth();
        int rw = rendererWidth(w);
        libRenderer.setFixedWidth(rw);
        syncList(libModel, model.getCabinetTypes());
        ListSizing.fit(libList, libScroll, 2, 8, w);
        recapSection(cabinetsSection);
        ListSizing.fit(powerCategoryList, powerCategoryScroll, EQUIPMENT_CATEGORIES.length,
                EQUIPMENT_CATEGORIES.length, false);
        refreshPowerPresets();
        recapSection(powerPresetsSection);

        ListSizing.fit(signalCategoryList, signalCategoryScroll, EQUIPMENT_CATEGORIES.length,
                EQUIPMENT_CATEGORIES.length, false);
        refreshSignalPresets();
        recapSection(signalEquipmentSection);

        cableRenderer.setFixedWidth(rw);
        syncList(cableModel, model.getCableTypes());
        ListSizing.fit(cableList, cableScroll, 2, 6, w);
        recapSection(cableSection);

        cableLengthProfileRenderer.setFixedWidth(rw);
        syncList(cableLengthProfileModel, model.getCableLengthProfiles());
        ListSizing.fit(cableLengthProfileList, cableLengthProfileScroll, 2, 6, w);
        recapSection(cableLengthProfileSection);

        interfaceTypeRenderer.setFixedWidth(rw);
        syncList(interfaceTypeModel, model.getInterfaceTypes());
        ListSizing.fit(interfaceTypeList, interfaceTypeScroll, 2, 6, w);
        recapSection(interfaceTypeSection);

        networkDeviceRenderer.setFixedWidth(rw);
        syncList(networkDeviceModel, model.getNetworkDeviceTypes());
        ListSizing.fit(networkDeviceList, networkDeviceScroll, 2, 6, w);
        recapSection(networkDeviceSection);

        receiverCardRenderer.setFixedWidth(rw);
        syncList(receiverCardModel, model.getReceiverCardTypes());
        ListSizing.fit(receiverCardList, receiverCardScroll, 2, 6, w);
        recapSection(receiverCardSection);

        powerSupplyRenderer.setFixedWidth(rw);
        syncList(powerSupplyModel, model.getPowerSupplyTypes());
        ListSizing.fit(powerSupplyList, powerSupplyScroll, 2, 6, w);
        recapSection(powerSupplySection);

        powerConnectorPresetRenderer.setFixedWidth(rw);
        syncList(powerConnectorPresetModel, model.getPowerConnectorPresets());
        ListSizing.fit(powerConnectorPresetList, powerConnectorPresetScroll, 2, 6, w);
        recapSection(powerConnectorPresetSection);
    }

    private List<EquipmentPreset> presetsForModeAndCategory(SchemaMode mode, SchemaNodeType category) {
        List<EquipmentPreset> result = new java.util.ArrayList<>();
        for (EquipmentPreset p : model.getEquipmentPresets()) {
            if (p.getMode() == mode && p.getCategory() == category) {
                result.add(p);
            }
        }
        return result;
    }

    private static <T> void syncList(DefaultListModel<T> lm, List<T> items) {
        lm.clear();
        for (T i : items) {
            lm.addElement(i);
        }
    }

    private java.awt.Window topWindow() {
        return javax.swing.SwingUtilities.getWindowAncestor(this);
    }

    private boolean confirm(String msg) {
        return JOptionPane.showConfirmDialog(this, msg, libraryText("confirm"), JOptionPane.OK_CANCEL_OPTION)
                == JOptionPane.OK_OPTION;
    }

    /** Имя для личной копии общего элемента библиотеки, гарантированно не
     *  совпадающее (без учёта регистра) ни с одним из {@code existingNames} — все
     *  типы библиотеки здесь требуют уникальное имя при добавлении (см.
     *  requireUniqueXxxName в AppModel), а копия по умолчанию называется как
     *  оригинал. */
    private static String uniqueCopyName(String baseName, List<String> existingNames) {
        java.util.Set<String> taken = new java.util.HashSet<>();
        for (String n : existingNames) {
            taken.add(n.toLowerCase());
        }
        String candidate = UiText.get("libraryForms", "library.copyName", baseName);
        int n = 2;
        while (taken.contains(candidate.toLowerCase())) {
            candidate = UiText.get("libraryForms", "library.numberedCopy", baseName, n);
            n++;
        }
        return candidate;
    }

    /** «Скопировать и править…» для общего (расшаренного) элемента библиотеки — тех
     *  видов, где редактор возвращает готовый отредактированный объект целиком
     *  (CABINET/CONTROLLER/CABLE_LENGTH_PROFILE/NETWORK_DEVICE; у EQUIPMENT редактор
     *  отдаёт только часть полей отдельным Result — там копия и правка собраны
     *  прямо в месте вызова, без этого общего метода). Раньше правка общего элемента
     *  либо не давала выполнить, либо (только "Предложить…") сразу пыталась уйти на
     *  сервер и требовала входа в аккаунт, теряя правки при отказе — см. обсуждение
     *  в чате 2026-09-23. Теперь: 1) сразу делает независимую личную копию
     *  {@code makeCopy} (новый id/имя — оригинал не трогаем, правило 4 CLAUDE.md),
     *  2) сохраняет её через {@code addCopy}, 3) тут же открывает обычный редактор
     *  {@code editCopy} НАД копией — можно отменить, копия при этом остаётся с
     *  исходными значениями, 4) если правки сохранены — применяет их через
     *  {@code saveEdit}, 5) если пользователь авторизован — параллельно (не вместо
     *  локальной копии) предлагает те же правки как патч исходного общего элемента
     *  через {@link ProposeDialog} с {@code targetItemId = sharedId}. Возвращает
     *  живую ссылку на копию (её и нужно выделить в списке — {@code editCopy} может
     *  вернуть другой объект-черновик с тем же id, но реально в библиотеке остаётся
     *  {@code copy}, отредактированный на месте через saveEdit). */
    private <T> T copySharedAndEdit(String sharedId, String sharedName, String kind,
                                     java.util.function.Supplier<T> makeCopy,
                                     java.util.function.Consumer<T> addCopy,
                                     java.util.function.Function<T, T> editCopy,
                                     java.util.function.Consumer<T> saveEdit,
                                     java.util.function.Function<T, String> nameOf) {
        T copy = makeCopy.get();
        String generatedName = nameOf.apply(copy);
        tryRun(() -> addCopy.accept(copy));
        T edited = editCopy.apply(copy);
        if (edited != null) {
            tryRun(() -> saveEdit.accept(edited));
        }
        if (settings.getSettings().getAuthToken() != null) {
            ProposeDialog.show(topWindow(), settings, kind, nameOf.apply(copy),
                    proposalDraft(copy, sharedId, generatedName, sharedName), sharedId);
        }
        return copy;
    }

    /** Общий (серверный) пресет напрямую править нельзя — после подтверждения делает
     *  его личную копию (карты/разъёмы копируются целиком, см. {@code
     *  AppModel#addEquipmentPresetCopy}), выделяет её в {@code list} и возвращает;
     *  для личного пресета возвращает его же без вопросов. {@code null} — пользователь
     *  отказался. Запрос пользователя (чат 2026-09-24): карты/комплектацию по
     *  умолчанию/разъёмы записей с сервера нельзя было править вообще — теперь правка
     *  общего элемента прозрачно уходит в личную копию, оригинал не меняется. */
    private EquipmentPreset editablePresetOrFork(EquipmentPreset preset, JList<EquipmentPreset> list) {
        if (!model.isSharedEquipmentPreset(preset.getId())) {
            return preset;
        }
        int r = JOptionPane.showConfirmDialog(this, UiText.get("libraryForms", "library.confirmCopy", preset.getName()),
                libraryText("sharedItem"), JOptionPane.OK_CANCEL_OPTION);
        if (r != JOptionPane.OK_OPTION) {
            return null;
        }
        List<String> names = model.getEquipmentPresets().stream().map(EquipmentPreset::getName).toList();
        EquipmentPreset copy = model.addEquipmentPresetCopy(preset, uniqueCopyName(preset.getName(), names));
        list.setSelectedValue(copy, true);
        return copy;
    }

    /** Черновик правки для сервера (EDIT_EXISTING заменяет payload ОБЩЕЙ записи
     *  целиком, см. ProposalController.approve на сервере): id — оригинала, а не
     *  личной копии, и название — оригинала, если пользователь не переименовывал
     *  копию сам (иначе одобрение переименовало бы общую запись в "X (копия)"). */
    private static com.fasterxml.jackson.databind.node.ObjectNode proposalDraft(Object copy, String sharedId,
            String generatedName, String sharedName) {
        com.fasterxml.jackson.databind.node.ObjectNode node =
                new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(copy);
        node.put("id", sharedId);
        com.fasterxml.jackson.databind.JsonNode name = node.get("name");
        if (name != null && generatedName != null && generatedName.equals(name.asText())) {
            node.put("name", sharedName);
        }
        return node;
    }

    private void tryRun(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), libraryText("error"), JOptionPane.ERROR_MESSAGE);
        }
    }

    @Override
    public String stageId() {
        return com.vjstb.ledscheme.ui.StageSwitcher.LIBRARIES;
    }
    @Override public boolean isOptimizedDrawingEnabled() {
        return !com.vjstb.ledscheme.ui.StageLayerLayout.hasLayers(this);
    }
}
