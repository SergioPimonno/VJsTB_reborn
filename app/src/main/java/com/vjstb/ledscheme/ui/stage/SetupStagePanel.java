package com.vjstb.ledscheme.ui.stage;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.ui.OutputPaths;

import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.model.ProjectionSurface;
import com.vjstb.ledscheme.model.SurfaceGroup;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.ScreenGroup;
import com.vjstb.ledscheme.model.ScreenTagColor;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.ProjectionSurfaces;
import com.vjstb.ledscheme.service.SceneStats;
import com.vjstb.ledscheme.ui.CabinetTypeRenderer;
import com.vjstb.ledscheme.ui.MathFields;
import com.vjstb.ledscheme.ui.Palette;
import com.vjstb.ledscheme.ui.UiKit;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import com.vjstb.ledscheme.theme.VisualTheme.PanelOption;
import com.vjstb.ledscheme.ui.StartupTheme;
import com.vjstb.ledscheme.ui.ThemeDockPanel;
import javax.swing.JTextField;
import javax.swing.JTree;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;

/**
 * Этап «Сетап»: состав проекта (проекты → сцены → экраны), библиотека кабинетов,
 * параметры сетки экрана и базовая сводка прерига (вес/мощность по сцене).
 */
public class SetupStagePanel extends JPanel implements com.vjstb.ledscheme.ui.StagePanel {

    private final AppModel model;
    private final com.vjstb.ledscheme.settings.SettingsManager settings;
    private boolean refreshing;
    private final SetupInspectorLayers inspectorLayers = new SetupInspectorLayers(this);

    public void setInspectorLayers(List<com.vjstb.ledscheme.theme.VisualTheme.InspectorLayer> layers) {
        if (openInspectorLevel != null && layers.stream().anyMatch(layer -> layer.mode().equals(openInspectorLevel)))
            hideInspector();
        inspectorLayers.configure(layers);
    }

    @Override public boolean isOptimizedDrawingEnabled() {
        return (inspectorLayers == null || !inspectorLayers.hasSlots()) && !com.vjstb.ledscheme.ui.StageLayerLayout.hasLayers(this);
    }

    String inspectorPrerequisite(String mode) {
        if (model.getCurrentScene() == null) return "layer.scene";
        if ("defaults".equals(mode)) return null;
        if ("surface".equals(mode)) return currentSurface() == null ? "layer.surface" : null;
        Screen screen = model.getCurrentScreen();
        if (screen == null) return "layer.screen";
        if ("screen".equals(mode)) return screenParamsDialog != null && screenParamsDialog.isShowing() ? "layer.dialog" : null;
        var mount = screen.getMountType();
        boolean matches = switch (mode) {
            case "rigging" -> mount == com.vjstb.ledscheme.model.ScreenMountType.RIGGED;
            case "structure" -> mount == com.vjstb.ledscheme.model.ScreenMountType.STRUCTURE;
            case "floor" -> mount == com.vjstb.ledscheme.model.ScreenMountType.FLOOR;
            default -> false;
        };
        return matches ? null : "layer." + mode;
    }

    // Единое дерево Проекты → Сцены → Экраны (2026-09-14, было — три отдельных
    // JList в цепочке JSplitPane, см. git-историю SetupStagePanel — постоянно
    // ломалась пропорция разделителей при схлопывании пустых уровней, баг-репорт
    // "граница окна дерева проекта неисправна"). Один JTree в одном JScrollPane —
    // без вложенных сплитов внутри навигации, схлопывать нечего.
    private final DefaultMutableTreeNode navRoot = new DefaultMutableTreeNode();
    private final DefaultTreeModel navTreeModel = new DefaultTreeModel(navRoot);
    /** Дерево проекта следует ширине окна прокрутки (без горизонтальной полосы): длинные подписи переносятся на следующую
     *  строку, а не обрезаются (To-Do v3.0, п. 19). */
    private final JTree navTree = new JTree(navTreeModel) {
        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    /** Одна кнопка вместо трёх раздельных элементов добавления (текстовое поле +
     *  «+» для проекта/сцены, отдельная «+ Добавить экран» — баг-репорт 2026-09-15
     *  "пусть кнопка добавить проект/сцену/экран заменяется"): подпись и действие
     *  меняются по текущему выбору в {@link #syncTree} — см. {@link
     *  #addContextualNode}. */
    private final JButton addNodeBtn = new JButton();
    /** «+ Поверхность» — проекционная плоскость (поверхность под проектор, не экран) в текущей сцене; см. {@link
     *  #addSurface}. */
    private final JButton addSurfaceBtn = new JButton(UiText.get("stageSetup", "surface.addShort"));
    private final JButton arrangeScreensBtn = new JButton(UiText.get("stageSetup", "screen.arrange"));
    private final JButton exportScreensOverviewBtn = new JButton(UiText.get("stageSetup", "screen.export"));
    private final JButton deleteNodeBtn = new JButton(UiText.get("stageSetup", "delete.selected"));
    /** Кнопка «+ Проект» на плашке над деревом (в отличие от контекстной {@link
     *  #addNodeBtn} всегда создаёт именно проект). */
    private final JButton addProjectBtn = new JButton(UiText.get("stageSetup", "project.addShort"));
    /** «Удалить проект» на плашке над деревом — только ТЕКУЩИЙ проект; удаление
     *  выделенных в дереве сцен/экранов/групп — нижняя {@link #deleteNodeBtn}. */
    private final JButton deleteProjectBtn = new JButton(UiText.get("stageSetup", "project.deleteShort"));
    /** «Особое» выделение дерева, которое модель выразить не может: несколько
     *  узлов (Shift/Ctrl+клик) или выделенная группа. Пусто — выделение
     *  определяется моделью (текущий проект/сцена/экран), см. {@link
     *  #syncTree}/{@link #restoreSpecialSelection}. Объекты — Screen/ScreenGroup
     *  одной сцены. */
    private final List<Object> navSel = new ArrayList<>();
    /** Внутренний буфер обмена для Ctrl+C/Ctrl+V в дереве: копируются не сами
     *  экраны, а «какие экраны создать» (см. {@link AppModel.ScreenTemplate}) —
     *  вставка создаёт свежие экраны с параметрами по умолчанию сцены. */
    private List<AppModel.ScreenTemplate> screenClipboard = new ArrayList<>();

    private final JPanel prerigSection;
    private final JLabel prerigScreens = new JLabel();
    private final JLabel prerigCabinets = new JLabel();
    private final JLabel prerigPower = new JLabel();
    private final JLabel prerigWeight = new JLabel();
    private final com.vjstb.ledscheme.ui.SceneCanvasPanel prerigPreview;
    /** Панель группового редактирования кабинетов (ветка вариантов управления), {@code null} — выключено. */
    private javax.swing.JComponent selectionToolbar;
    private com.vjstb.ledscheme.ui.CabinetSelectionEditor selectionEditor;
    private final JButton calcRiggingBtn = new JButton(UiText.get("stageSetup", "rigging.calculate"));
    private final JButton alignCabinetsBtn = new JButton(UiText.get("stageSetup", "cabinet.align"));

    // Явное число колонок (а не пустой конструктор) — предпочтительная ширина поля
    // тогда предсказуема и небольшая; иначе GridLayout(0,2) в узком окне раздувал
    // всю секцию «Параметры экрана» шире доступного места (поля обрезались, у
    // секции появлялся горизонтальный скролл).
    private final JTextField pName = new JTextField(10);
    private final JComboBox<CabinetType> pType = new JComboBox<>();
    private final JSpinner pCols = new JSpinner(new SpinnerNumberModel(3, 1, 200, 1));
    private final JSpinner pRows = new JSpinner(new SpinnerNumberModel(5, 1, 200, 1));
    private final JTextField pX = new JTextField(8);
    private final JTextField pY = new JTextField(8);
    private final JComboBox<com.vjstb.ledscheme.model.ScreenMountType> pMountType =
            new JComboBox<>(com.vjstb.ledscheme.model.ScreenMountType.values());
    private final JComboBox<com.vjstb.ledscheme.model.ScreenTagColor> pTagColor =
            new JComboBox<>(com.vjstb.ledscheme.model.ScreenTagColor.values());
    /** Свободные примечания к экрану (см. {@link Screen#getNotes()}) — в отличие от
     *  {@link #pRiggingNotes} видно ВСЕГДА, не только при монтаже подвесом
     *  (баг-репорт: "для экранов сейчас негде писать примечания"). */
    private final javax.swing.JTextArea pScreenNotes = new javax.swing.JTextArea(3, 10);
    private final JSpinner pRiggingPoints = new JSpinner(new SpinnerNumberModel(0, 0, 500, 1));
    private final JTextField pRiggingNotes = new JTextField(10);
    private final JSpinner pRiggingSafetyFactor = new JSpinner(new SpinnerNumberModel(5.0, 1.0, 20.0, 0.5));
    /** Пусто — грузоподъёмность лебёдки не указана (см. Screen#getRiggingHoistCapacityKg). */
    private final JTextField pRiggingHoistCapacity = new JTextField(10);
    /** Библиотечная модель лебёдки (см. HoistType/Screen#getRiggingHoistTypeId) —
     *  {@code null} = «Ввести вручную», тогда действует {@link #pRiggingHoistCapacity}. */
    private final JComboBox<com.vjstb.ledscheme.model.HoistType> pRiggingHoistType = new JComboBox<>();

    // ---- ферма подвеса (см. service.TrussCalc, RIGGING_CALC_NOTES.md) ----
    /** {@code null} = профиль фермы не выбран — BOM не считается, но геометрия
     *  (длина/отступы) всё равно влияет на расстановку точек подвеса. */
    private final JComboBox<com.vjstb.ledscheme.model.TrussProfile> pRiggingTrussProfile = new JComboBox<>();
    /** Пусто — длина фермы не переопределена, действует авто (см. TrussCalc#suggestTrussLengthMm). */
    private final JTextField pRiggingTrussLength = new JTextField(10);
    private final javax.swing.JCheckBox pRiggingTrussSymmetric =
            new javax.swing.JCheckBox(UiText.get("stageSetup", "truss.center"), true);
    /** Действует только когда {@link #pRiggingTrussSymmetric} снят. */
    private final JTextField pRiggingTrussManualOffset = new JTextField(10);
    private final JTextField pRiggingTrussNotes = new JTextField(10);
    private final JButton calcTrussBtn = new JButton(UiText.get("stageSetup", "truss.calculate"));
    private final JButton buildTrussSpecBtn = new JButton(UiText.get("stageSetup", "spec.build"));
    private final JButton buildTrussSpecSceneBtn = new JButton(UiText.get("stageSetup", "spec.scene"));

    private final JComboBox<Integer> pRefreshHz = new JComboBox<>(new Integer[]{50, 60, 120, 144, 240});
    private final JComboBox<Integer> pBitDepth = new JComboBox<>(new Integer[]{8, 10, 12});

    // ---- наземный конструктив (см. service.StructureCalc, STRUCTURE_CALC_NOTES.md) ----
    // Round (баг-репорт: "убирай эти параметры, они только мешают и не помогают") -- пять
    // номинальных счётчиков сетки (башен/сегментов переднего-заднего ряда/уровней перемычек/
    // секций выноса) убраны из UI целиком: реальная детальная расстановка правится поячеечно
    // прямо в 3D-превью (клик по существующей детали/призраку, см. Structure3DPanel), эти
    // спиннеры лишь дублировали то же самое числом и путались с ним при повторном расчёте.
    // Кнопка теперь строит только СТАРТОВУЮ сетку по формулам-подсказкам (см.
    // calculateStructure) -- отсюда и новое название.
    private final JButton calcStructureBtn = new JButton(UiText.get("stageSetup", "structure.calculate"));
    private final JButton buildStructureSpecBtn = new JButton(UiText.get("stageSetup", "spec.build"));
    private final JSpinner pStructureTowerHeight = new JSpinner(new SpinnerNumberModel(3000.0, 0.0, 50_000.0, 100.0));
    /** «Вынос базы под балласт, мм» — заменил бывший «Шаг башен» (2026-08-19, тот ни на что не
     *  влиял в итоговой ведомости материалов, см. StructureCalc.DEFAULT_TOWER_SPACING_MM):
     *  насколько дополнительно база выступает под балласт, инженер вводит вручную — формула
     *  оказалась ненадёжной ("аппаратно не получается его просчитывать эффективно"). Round 25
     *  (2026-10-01): шаг стрелок — 500 мм (каталожный модуль рамы основания), т.к. глубина базы
     *  всё равно округляется вверх до целых модулей (StructureCalc#totalBaseSections). */
    private final JSpinner pStructureBaseExtension = new JSpinner(new SpinnerNumberModel(500.0, 0.0, 50_000.0, 500.0));
    /** Интервал авто-расстановки перемычек, мм (запрос 2026-10-22): «Предварительный расчёт» ставит
     *  перемычки через этот шаг по высоте, каждую — на ближайшую перекладину рамы. Руками — на любую. */
    private final JSpinner pStructurePeremychkaInterval = new JSpinner(new SpinnerNumberModel(
            Screen.DEFAULT_PEREMYCHKA_INTERVAL_MM, Screen.MIN_PEREMYCHKA_INTERVAL_MM, 10_000.0, 100.0));
    /** Коэффициент отношения требуемого веса балласта к весу экрана (2026-08-19) — раньше
     *  жёстко 1:1, теперь редактируемый (дефолт 0.6 — "в реальности хорошо если 6:10"). */
    private final JSpinner pStructureBallastRatio = new JSpinner(new SpinnerNumberModel(0.6, 0.05, 5.0, 0.05));
    private final JComboBox<com.vjstb.ledscheme.model.StructureFrameType> pStructureFrameType = new JComboBox<>();
    private final JComboBox<com.vjstb.ledscheme.model.StructureFrameType> pStructureCupType = new JComboBox<>();
    private final JComboBox<com.vjstb.ledscheme.model.StructureFrameType> pStructureBallastType = new JComboBox<>();
    /** 0 = экран стоит на земле. */
    private final JTextField pStructureScreenElevation = new JTextField(6);
    private final JTextField pStructureNotes = new JTextField(10);
    // ---- изогнутые экраны (запрос 2026-10-01, service.StructureCurveMath) ----
    // Форма экрана и раздельные башни. Как и остальные поля блока, сохраняются в Screen по
    // «Предварительному расчёту»; подсказка ниже пересчитывается сразу при правке полей.
    private static final String CURVE_BY_RADIUS = UiText.get("stageSetup", "curve.byRadius");
    private static final String CURVE_BY_ANGLE = UiText.get("stageSetup", "curve.byAngle");
    private final JComboBox<com.vjstb.ledscheme.model.ScreenCurveType> pStructureCurveType =
            new JComboBox<>(com.vjstb.ledscheme.model.ScreenCurveType.values());
    private final JComboBox<String> pStructureCurveMode = new JComboBox<>(new String[]{CURVE_BY_RADIUS, CURVE_BY_ANGLE});
    /** Значение изгиба в единицах {@link #pStructureCurveMode}: радиус (мм) или угол (°). */
    private final JSpinner pStructureCurveValue = new JSpinner(new SpinnerNumberModel(10_000.0, 0.1, 1_000_000.0, 500.0));
    private final JSpinner pStructureTowerGap = new JSpinner(new SpinnerNumberModel(0.0, 0.0, 50_000.0, 100.0));
    private final JSpinner pStructureSeparateTowers = new JSpinner(new SpinnerNumberModel(0, 0, 200, 1));
    private final JLabel structureCurveHint = new JLabel();
    /** Режим, в котором сейчас показано {@link #pStructureCurveValue} — чтобы при смене способа
     *  ввода пересчитать уже введённое число, а не потерять его. */
    private String shownCurveMode = CURVE_BY_RADIUS;
    private final JButton toggle3DBtn = new JButton(UiText.get("stageSetup", "structure.show3d"));
    /** Спецификация конструктива ГРУППЫ экранов (запрос 2026-10-22): видна, пока текущий экран входит в
     *  группу из нескольких экранов с монтажом «конструктив». */
    private final JButton groupSpecBtn = new JButton(UiText.get("stageSetup", "spec.group"));
    /** Отдельное всплывающее окно (не встроенная панель — баг-репорт "вынеси в отдельное
     *  окно, как калькулятор видеотайминга", см. {@code ui.Structure3DDialog}), ленивое —
     *  GL-контекст создаётся только по первому нажатию {@link #toggle3DBtn}. {@code null} —
     *  ещё не открывалось в этой сессии редактора экрана. */
    private com.vjstb.ledscheme.ui.Structure3DDialog structure3DDialog;

    // ---- напольный каркас (см. service.FloorCalc, STRUCTURE_CALC_NOTES.md «Напольный каркас») ----
    // Своя карточка «Напольный каркас» (кнопка «Пол…»), видна только при mountType == FLOOR —
    // отдельная от «Конструктив…», чтобы не трогать блок наземного конструктива. Рама/стакан
    // сохраняются в те же Screen.structureFrameTypeId/structureCupTypeId (см. javadoc
    // Screen#floorTeethPerCabinet), но комбобоксы свои: иначе один Swing-компонент пришлось
    // бы делить между двумя карточками.
    private final JComboBox<com.vjstb.ledscheme.model.StructureFrameType> pFloorFrameType = new JComboBox<>();
    private final JComboBox<com.vjstb.ledscheme.model.StructureFrameType> pFloorCupType = new JComboBox<>();
    private final JSpinner pFloorTeeth = new JSpinner(new SpinnerNumberModel(
            com.vjstb.ledscheme.service.FloorCalc.DEFAULT_TEETH_PER_CABINET,
            com.vjstb.ledscheme.service.FloorCalc.MIN_TEETH_PER_CABINET,
            com.vjstb.ledscheme.service.FloorCalc.MAX_TEETH_PER_CABINET, 1));
    private final JButton calcFloorBtn = new JButton(UiText.get("stageSetup", "floor.calculate"));
    private final JButton showFloorPlanBtn = new JButton(UiText.get("stageSetup", "floor.plan"));
    private JPanel floorCard;
    private JButton floorQuickBtn;
    /** Открытое окно плана пола (2D/3D, запрос 2026-10-01) — см. {@link #openFloorPlanDialog}. */
    private com.vjstb.ledscheme.ui.FloorPlanDialog floorPlanDialog;

    // ---- «Параметры по умолчанию» сцены (см. model.ScreenDefaults) ----
    // Стартовые значения для НОВЫХ экранов ЭТОЙ сцены — отдельная карточка
    // инспектора, СЦЕНОВОГО, а не поэкранного уровня (не привязана к
    // model.getCurrentScreen()). Каждое поле — свой комбобокс/текст-филд с
    // ведущим "не задано" (null) вместо значения по умолчанию Screen, см.
    // populateScreenDefaultsFields()/buildScreenDefaultsCard().
    // Комбобоксы ниже строятся ПУСТЫМИ здесь и заполняются моделью с ведущим
    // null-элементом ("не задано") в buildScreenDefaultsCard() — тот же приём,
    // что уже используют pRiggingHoistType/pRiggingTrussProfile/pStructureFrameType
    // (DefaultComboBoxModel + addElement(null)), не конструктор из массива.
    private final JComboBox<CabinetType> dCabinetType = new JComboBox<>();
    private final JComboBox<com.vjstb.ledscheme.model.ScreenMountType> dMountType = new JComboBox<>();
    private final JComboBox<Integer> dRefreshHz = new JComboBox<>(new Integer[]{null, 50, 60, 120, 144, 240});
    private final JComboBox<Integer> dBitDepth = new JComboBox<>(new Integer[]{null, 8, 10, 12});
    private final JComboBox<com.vjstb.ledscheme.model.MaskColorPreset> dBackground = new JComboBox<>();
    private final JComboBox<com.vjstb.ledscheme.model.ScreenTagColor> dTagColor = new JComboBox<>();
    private final JTextField dRiggingSafetyFactor = new JTextField(10);
    private final JComboBox<com.vjstb.ledscheme.model.HoistType> dRiggingHoistType = new JComboBox<>();
    private final JComboBox<com.vjstb.ledscheme.model.TrussProfile> dRiggingTrussProfile = new JComboBox<>();
    private final JTextField dStructureTowerHeight = new JTextField(10);
    private final JTextField dStructureBaseExtension = new JTextField(10);
    private final JTextField dStructureBallastRatio = new JTextField(10);
    private final JComboBox<com.vjstb.ledscheme.model.StructureFrameType> dStructureFrameType = new JComboBox<>();
    private final JComboBox<com.vjstb.ledscheme.model.StructureFrameType> dStructureCupType = new JComboBox<>();
    private final JComboBox<com.vjstb.ledscheme.model.StructureFrameType> dStructureBallastType = new JComboBox<>();

    /** Поля подвеса и поля конструктива показываются ТОЛЬКО для своего способа монтажа
     *  (см. refresh()/{@link #applyMountTypeVisibility}) — баг-репорт: с обоими блоками
     *  видимыми одновременно всегда «Прериг сцены» разрасталась настолько, что кнопки
     *  расчёта уезжали за пределы окна без прокрутки, а сам способ монтажа экрана делает
     *  осмысленным ровно ОДИН из двух блоков за раз. */
    private JPanel riggingFieldsPanel;
    private JPanel trussFieldsPanel;
    private JPanel structureFieldsPanel;

    /** v3.0: «Прериг сцены» больше не делит высоту с постоянно видимым блоком полей —
     *  холст ({@link #prerigLayered}) занимает всю секцию целиком, а {@link
     *  #riggingFieldsPanel}/{@link #trussFieldsPanel}/{@link #structureFieldsPanel}
     *  (построены как раньше, без изменений) показываются ПО ЗАПРОСУ — либо плавающей
     *  карточкой поверх холста ({@link #floatingCard}, слой {@code PALETTE_LAYER} в
     *  {@link #prerigLayered}), либо, если пользователь перетащил карточку к правому
     *  краю ({@link #inspectorDocked}), закреплённой колонкой ({@link #dockPanel},
     *  {@code BorderLayout.EAST} в {@link #prerigCanvasHost}). Открывается кликом по
     *  экрану на холсте ({@link com.vjstb.ledscheme.ui.SceneCanvasPanel.RigLevelListener})
     *  или кнопкой в верхней панели ({@link #riggingQuickBtn}/{@link
     *  #structureQuickBtn}) — см. {@link #showInspector}/{@link #hideInspector}/
     *  {@link #dockCurrentInspector}/{@link #undockCurrentInspector}. <b>Одна карточка "Подвес" на лебёдки+ферму
     *  вместе</b> (не две отдельных, как в первой версии v3.0) — баг-репорт
     *  2026-09-14: экран должен быть единственным помеченным элементом сцены,
     *  лебёдки/ферма — его зависимые атрибуты, не самостоятельные "метки" со своими
     *  отдельными карточками. Тот же механизм карточек (2026-09-14, отдельный
     *  баг-репорт «дерево слева — только проект/сцена/экраны, параметры экрана — в
     *  инспектор») несёт и {@link #screenCard} — левая колонка теперь только
     *  навигация (см. {@link #buildScreens}), базовые параметры экрана (имя,
     *  кабинет, сетка, X/Y, способ монтажа, метка, герцовка/бит) открываются
     *  кнопкой {@link #screenParamsQuickBtn} тем же {@link #showInspector}. */
    private javax.swing.JLayeredPane prerigLayered;
    private JPanel prerigCanvasHost;
    private JPanel dockPanel;
    private JPanel dockZoneIndicator;
    private JPanel floatingCard;
    private JPanel screenCard;
    /** Карточка «Параметры поверхности» (уровень "surface") — как {@link #screenCard}, но правит выбранную в дереве
     *  проекционную плоскость; у модели «текущей поверхности» нет (она не экран), поэтому выбор живёт здесь, в
     *  {@link #selectedSurfaceId} (id, а не объект: после отмены модель подменяет объекты снимком). */
    private JPanel surfaceCard;
    private SurfaceInspectorPanel surfacePanel;
    private String selectedSurfaceId;
    private JPanel riggingCard;
    private JPanel structureCard;
    /** «Параметры по умолчанию» сцены (см. model.ScreenDefaults) — в отличие от
     *  screenCard/riggingCard/structureCard, СЦЕНОВЫЙ уровень, не завязан на
     *  {@link AppModel#getCurrentScreen()}: валиден, пока выбрана хоть какая-то
     *  сцена, вне зависимости от выбора конкретного экрана — см. {@link
     *  #applyMountTypeVisibility}. */
    private JPanel defaultsCard;
    private String openInspectorLevel;
    private boolean inspectorDocked;
    private JButton screenParamsQuickBtn;
    private JButton riggingQuickBtn;
    private JButton structureQuickBtn;
    private JButton defaultsQuickBtn;
    /** Последние размер/положение плавающей карточки — общие для ВСЕХ карточек
     *  (screenCard/riggingCard/structureCard — разные инстансы), не пер-карточные.
     *  Баг-репорт 2026-09-15: «переключение типа инспектора дёргает его в верхний
     *  левый угол» — {@link #showInspector} раньше подставлял фиксированные (16,16)
     *  КАЖДЫЙ раз, когда конкретно ЭТА карточка добавлялась в {@link #prerigLayered}
     *  впервые, так что смена типа (тот же клик — другая карточка, ещё не
     *  показывавшаяся) выглядела как прыжок в угол, даже если предыдущую
     *  пользователь уже передвинул. {@code null} — ещё не двигали/не меняли
     *  размер, используется дефолт из {@link #showInspector}. */
    private java.awt.Rectangle floatingCardBounds;
    private JPanel resizeGrip;

    // ---- облики «Маршрут»/«Столы»: вместо дерева — чипы экранов, инспектор закреплён справа ----
    private JSplitPane outerSplit;
    private JPanel navPanel;
    private JScrollPane mainScroll;
    private JPanel chipsBar;
    private javax.swing.JPopupMenu navPopup;
    private javax.swing.JTabbedPane prerigViews;
    private JPanel routeNavHost;
    private JSplitPane routeSplit;
    private javax.swing.JCheckBox pinProjectTree;
    private boolean routeLayout;
    private JPanel prerigStats;
    private javax.swing.JCheckBox cabinetsCheck;
    /** Ширина закреплённого инспектора: в обликах шире, чтобы подписи полей помещались. */
    private int dockWidth = 280;
    private final PanelOption treeRule;
    private final PanelOption inspectorRule;
    private ThemeDockPanel themeDocks;
    private JPanel themeCenter;
    private JPanel themeToolbar;

    public SetupStagePanel(AppModel model, com.vjstb.ledscheme.settings.SettingsManager settings) {
        this(model, settings, StartupTheme.active() == null ? java.util.Map.of() : StartupTheme.active().panelOptions());
    }

    SetupStagePanel(AppModel model, com.vjstb.ledscheme.settings.SettingsManager settings,
                    java.util.Map<String, PanelOption> rules) {
        treeRule = rules.get("tree");
        inspectorRule = rules.get("inspector");
        this.model = model;
        this.settings = settings;
        // Восстанавливаем закреплённое/плавающее состояние инспектора из профиля —
        // баг-репорт 2026-09-15, см. javadoc com.vjstb.ledscheme.settings.UserProfile#isInspectorDocked.
        this.inspectorDocked = settings.activeProfile().isInspectorDocked();
        setLayout(inspectorLayers);

        // Левая колонка — ТОЛЬКО навигация: единое дерево Проекты → Сцены → Экраны
        // (2026-09-14, было — три отдельных JList в цепочке JSplitPane, постоянно
        // ломавшихся при схлопывании пустых уровней). Один JTree в одном
        // JScrollPane — не нужно ни одного вложенного JSplitPane внутри навигации,
        // схлопывать нечего, растягивание высоты работает через обычный BorderLayout.
        // Параметры выбранного экрана (2026-09-14, было — постоянный блок под
        // списком экранов) — в инспекторе правой колонки, см. {@link #screenCard}/
        // {@link #buildScreenParams}.
        buildScreenParams();
        surfacePanel = new SurfaceInspectorPanel(model, settings);
        surfaceCard = wrapAsInspectorCard(UiText.get("stageSetup", "surface.settings"), surfacePanel);
        JPanel left = buildNav();
        navPanel = left;
        navPanel.setName("projectNavigation");

        // v3.0: правая колонка — теперь только "Прериг сцены" целиком, без соседней
        // «Формы экрана» (та функция переехала в сам холст — ПКМ по кабинету в
        // режиме «Кабинеты по отдельности» открывает то же радиальное меню, что
        // раньше показывал отдельный редактор, см. SceneCanvasPanel — баг-репорт
        // 2026-09-14 "избавляемся от отдельного окна"). Разделитель между "Прериг
        // сцены" и чем-то ещё больше не нужен — секция одна.
        prerigPreview = new com.vjstb.ledscheme.ui.SceneCanvasPanel(model, settings);
        prerigPreview.setShowRiggingPoints(true);
        navTree.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.CAPABILITY, "setup.tree");
        prerigPreview.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.CAPABILITY, "setup.canvas");
        // Этап Сетап показывает сетку кабинетов только для перестановки/масштаба
        // (режим "Кабинеты по отдельности" ниже), а не для прописи цепочек — рендер
        // цепочек копировался "как есть" с этапа Питание (см. setDetailMode(detail,
        // true, ...) ниже), из-за чего на этапе Сетап рисовались силовые цепочки,
        // хотя они здесь ещё физически не расставлены осмысленно — баг-репорт
        // 2026-09-16 "в сетапе не показывать цепочки расключения".
        prerigPreview.setShowChains(false);
        // Проекционные плоскости (v3.0) рисуются только здесь: клик по ним выбирает их в дереве и открывает инспектор.
        prerigPreview.setShowSurfaces(true);
        prerigPreview.setSurfaceListener(this::selectSurface);
        prerigSection = buildPrerig();

        // Без обёртки в ещё один JScrollPane вокруг left (было — вложенный скролл
        // вокруг дерева JSplitPane'ов, до 2026-09-14): navTree скроллится сам, а
        // тулбар под ним закреплён обычным BorderLayout.SOUTH — вложенный скролл
        // внутри скролла только путал колёсико мыши и был лишним слоем.
        // stretchToViewport(prerigSection) -- см. javadoc метода: без этой обёртки
        // JPanel не растягивается на высоту окна внутри JScrollPane (сам не
        // Scrollable), из-за чего «Прериг сцены» вычисляла начальную высоту от
        // заниженного значения и появлялась крошечной (баг-репорт).
        JScrollPane rightScroll = new JScrollPane(UiKit.stretchToViewport(prerigSection));
        rightScroll.setBorder(null);
        rightScroll.getVerticalScrollBar().setUnitIncrement(16);

        mainScroll = rightScroll;
        dockPanel.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.CAPABILITY, "setup.inspector");
        if (treeRule == null) {
            outerSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, rightScroll);
            outerSplit.setContinuousLayout(true);
            UiKit.persistentDivider(settings, "setup.outer", outerSplit, 0.28);
        }
        if (treeRule == null && inspectorRule == null) {
            add(outerSplit, BorderLayout.CENTER);
        } else {
            themeCenter = new JPanel(new BorderLayout());
            themeCenter.add(treeRule == null ? outerSplit : mainScroll);
            JButton panels = new JButton(UiText.get("themeDock", "panels"));
            themeToolbar = new JPanel(new BorderLayout());
            themeToolbar.add(panels, BorderLayout.LINE_END);
            add(themeToolbar, BorderLayout.NORTH);
            themeDocks = new ThemeDockPanel(themeCenter, panels);
            add(themeDocks, BorderLayout.CENTER);
            if (treeRule != null) {
                navPanel.setPreferredSize(new Dimension(300, navPanel.getPreferredSize().height));
                themeDocks.addDock("tree", UiText.get("stageSetup", "tree.projects"), navPanel, BorderLayout.WEST, treeRule);
            }
            if (inspectorRule != null) {
                dockPanel.setPreferredSize(new Dimension(dockWidth, 200));
                themeDocks.addDock("inspector", UiText.get("themeDock", "inspector"), dockPanel,
                        BorderLayout.EAST, inspectorRule);
                themeDocks.setDockAvailable("inspector", false);
            }
        }

        if (StartupTheme.active() != null) setInspectorLayers(StartupTheme.active().inspectors());
        model.addListener(this::rebuild);
        // Переключатель Вт/кВт (Персонализация) не меняет модель — без этого подписчика
        // prerigPower оставался бы со старым текстом до следующего model-триггерного
        // rebuild (баг-репорт: галочка включена, но «Мощность сцены» не поменялась).
        settings.addListener(this::rebuild);
        rebuild();
    }

    // ---- навигация (дерево Проекты → Сцены → Экраны) ----

    /** Единственная точка сборки левой колонки — компактная плашка «+ Проект» /
     *  «✕ Удалить проект» над деревом, само дерево и тулбар под ним. Добавление
     *  сцены/экрана контекстно зависит от текущего выбора модели (см. {@link
     *  #addContextualNode}), удаление и Delete/Backspace работают с узлами,
     *  выделенными СЕЙЧАС в дереве (см. {@link #deleteSelectedNodes}).
     *
     *  <p>Выделение (2026-09-24): дерево допускает мультивыбор (Shift — диапазон,
     *  Ctrl — по одному) экранов и групп ОДНОЙ сцены; ПКМ открывает контекстное
     *  меню (см. {@link #maybeShowNavPopup}), Esc снимает выделение целиком (раньше
     *  выделение снималось ПКМ по уже выбранному узлу), Ctrl+D/Ctrl+C/Ctrl+V —
     *  дублирование/копирование/вставка экранов (см. {@link #bindNavKeys}). */
    private JPanel buildNav() {
        navTree.setRootVisible(false);
        navTree.setShowsRootHandles(true);
        navTree.setRowHeight(0); // высота строки по содержимому: длинные подписи переносятся
        navTree.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                navTree.treeDidChange(); // ширина изменилась — перенос подписей пересчитывается
            }
        });
        navTree.getSelectionModel().setSelectionMode(TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);
        navTree.setCellRenderer(new NavTreeCellRenderer());
        navTree.addTreeSelectionListener(e -> onNavSelectionChanged());
        // Свёрнутость группы — часть проекта (см. ScreenGroup#collapsed): пользовательское
        // сворачивание/разворачивание сразу сохраняется; программные (в syncTree, под
        // refreshing) — нет, там дерево лишь приводится к уже сохранённому состоянию.
        navTree.addTreeExpansionListener(new javax.swing.event.TreeExpansionListener() {
            @Override
            public void treeExpanded(javax.swing.event.TreeExpansionEvent e) {
                onGroupExpansion(e.getPath(), false);
            }

            @Override
            public void treeCollapsed(javax.swing.event.TreeExpansionEvent e) {
                onGroupExpansion(e.getPath(), true);
            }
        });
        enableScreenReorder();
        UiKit.bindDeleteKey(navTree, this::deleteSelectedNodes);
        bindNavKeys();
        // ПКМ по узлу — контекстное меню. Раньше ПКМ на уже выбранном узле снимал
        // выделение (баг-репорт 2026-09-15), теперь это делает Esc (запрос
        // 2026-09-24). Стандартный BasicTreeUI по ПКМ узел НЕ выделяет — делаем сами,
        // но только если узел ещё не в выделении (иначе ПКМ по одному из выделенных
        // экранов сломал бы мультивыбор).
        navTree.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                maybeShowNavPopup(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                maybeShowNavPopup(e);
            }
        });

        JScrollPane treeScroll = new JScrollPane(navTree);
        treeScroll.setBorder(null);
        treeScroll.getVerticalScrollBar().setUnitIncrement(16);
        treeScroll.setMinimumSize(new Dimension(160, 120));

        // Плашка над деревом: «+ Проект» создаёт именно проект (в отличие от
        // нижние кнопки работают с выделением в дереве (сцены/экраны/группы).
        // клавиша Delete.
        addProjectBtn.setToolTipText(UiText.get("stageSetup", "project.addTip"));
        addProjectBtn.addActionListener(e -> addProject());
        deleteProjectBtn.setToolTipText(UiText.get("stageSetup", "project.deleteTip"));
        deleteProjectBtn.addActionListener(e -> deleteCurrentProject());
        deleteNodeBtn.setToolTipText(UiText.get("stageSetup", "tree.deleteTip"));
        deleteNodeBtn.addActionListener(e -> deleteSelectedNodes());
        java.awt.Insets compact = new java.awt.Insets(2, 8, 2, 8);
        addProjectBtn.setMargin(compact);
        deleteProjectBtn.setMargin(compact);
        JPanel topBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 3));
        topBar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Palette.BORDER));
        topBar.add(addProjectBtn);
        topBar.add(deleteProjectBtn);

        JPanel toolbar = UiKit.vbox();
        addNodeBtn.addActionListener(e -> addContextualNode());
        toolbar.add(addNodeBtn);

        toolbar.add(UiKit.vgap());
        addSurfaceBtn.setToolTipText(UiText.get("stageSetup", "surface.addTip"));
        addSurfaceBtn.addActionListener(e -> addSurface());
        toolbar.add(addSurfaceBtn);

        toolbar.add(UiKit.vgap());
        arrangeScreensBtn.setToolTipText(
                UiText.get("stageSetup", "screen.arrangeTip"));
        arrangeScreensBtn.addActionListener(e -> model.autoArrangeScreensInScene());
        toolbar.add(arrangeScreensBtn);

        toolbar.add(UiKit.vgap());
        exportScreensOverviewBtn.setToolTipText(UiText.get("stageSetup", "screen.exportTip"));
        exportScreensOverviewBtn.addActionListener(e -> exportScreensOverview());
        toolbar.add(exportScreensOverviewBtn);

        toolbar.add(UiKit.vgap());
        toolbar.add(deleteNodeBtn);

        toolbar.add(UiKit.vgap());
        JLabel hint = UiKit.muted(UiText.get("stageSetup", "tree.help"));
        toolbar.add(hint);

        JPanel body = new JPanel(new BorderLayout());
        body.add(topBar, BorderLayout.NORTH);
        body.add(treeScroll, BorderLayout.CENTER);
        body.add(toolbar, BorderLayout.SOUTH);
        return (JPanel) UiKit.dynamicSection(UiText.get("stageSetup", "tree.title"), body);
    }

    // ---- выделение в дереве ----

    private static Object userObj(TreePath p) {
        return ((DefaultMutableTreeNode) p.getLastPathComponent()).getUserObject();
    }

    private static <T> T ancestorOfType(TreePath p, Class<T> type) {
        Object[] comps = p.getPath();
        for (Object c : comps) {
            Object o = ((DefaultMutableTreeNode) c).getUserObject();
            if (type.isInstance(o)) {
                return type.cast(o);
            }
        }
        return null;
    }

    /** Мультивыбор допустим только для экранов/групп ОДНОЙ сцены — иначе групповые
     *  операции (группировка, дублирование) не имели бы смысла. */
    private static boolean isValidMultiSelection(TreePath[] paths) {
        Scene scene = null;
        for (TreePath p : paths) {
            Object o = userObj(p);
            if (!(o instanceof Screen) && !(o instanceof ScreenGroup) && !(o instanceof ProjectionSurface)
                    && !(o instanceof SurfaceGroup)) {
                return false;
            }
            Scene s = ancestorOfType(p, Scene.class);
            if (s == null || (scene != null && s != scene)) {
                return false;
            }
            scene = s;
        }
        return true;
    }

    private void onNavSelectionChanged() {
        if (refreshing) return;
        TreePath[] paths = navTree.getSelectionPaths();
        if (paths == null || paths.length == 0) {
            navSel.clear();
            updateNavButtons();
            return;
        }
        TreePath lead = navTree.getLeadSelectionPath();
        if (lead == null || !navTree.isPathSelected(lead)) {
            lead = paths[paths.length - 1];
        }
        if (paths.length > 1 && !isValidMultiSelection(paths)) {
            navTree.setSelectionPath(lead); // повторно войдёт сюда уже с одним путём
            return;
        }
        Object leadObj = userObj(lead);
        // «Особое» выделение (несколько узлов или группа) модель выразить не может —
        // запоминаем его отдельно, чтобы syncTree не схлопнул его до одного экрана
        // (см. navSel).
        navSel.clear();
        if (paths.length > 1 || leadObj instanceof ScreenGroup || leadObj instanceof SurfaceGroup) {
            for (TreePath p : paths) {
                navSel.add(userObj(p));
            }
        }
        // Проекционная плоскость — не экран: модель её «текущей» не знает, выбор помним сами (по id).
        selectedSurfaceId = leadObj instanceof ProjectionSurface ps ? ps.getId() : null;
        selectInModel(lead);
        updateNavButtons();
        if (leadObj instanceof ScreenGroup || leadObj instanceof ProjectionSurface || leadObj instanceof SurfaceGroup) {
            // «Выбрана группа/плоскость» = ни один экран не активен (инспектор экрана закрывается)
            if (model.getCurrentScreen() != null) {
                model.selectScreen(null);
            }
        }
        syncSurfaceSelection(leadObj instanceof ProjectionSurface);
    }

    /** Выбранная в дереве проекционная плоскость — живой объект текущей сцены или {@code null}. */
    private ProjectionSurface currentSurface() {
        return selectedSurfaceId == null ? null : ProjectionSurfaces.byId(model.getCurrentScene(), selectedSurfaceId);
    }

    /** Плоскости выделения: явно выделенные + члены выделенных групп плоскостей. */
    private List<ProjectionSurface> selectedSurfaces() {
        List<ProjectionSurface> out = new ArrayList<>();
        TreePath[] paths = navTree.getSelectionPaths();
        if (paths != null) {
            for (TreePath p : paths) {
                Object o = userObj(p);
                if (o instanceof ProjectionSurface s && !out.contains(s)) {
                    out.add(s);
                } else if (o instanceof SurfaceGroup g) {
                    Scene scene = ancestorOfType(p, Scene.class);
                    if (scene != null) {
                        for (ProjectionSurface s : scene.surfacesOf(g)) {
                            if (!out.contains(s)) {
                                out.add(s);
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    private List<SurfaceGroup> selectedSurfaceGroups() {
        List<SurfaceGroup> out = new ArrayList<>();
        TreePath[] paths = navTree.getSelectionPaths();
        if (paths != null) {
            for (TreePath p : paths) {
                if (userObj(p) instanceof SurfaceGroup g) {
                    out.add(g);
                }
            }
        }
        return out;
    }

    /** Приводит инспектор и холст в соответствие с выбранной плоскостью: карточка получает её (или пустое состояние),
     *  холст подсвечивает рамку. {@code open} — открыть карточку (явный выбор плоскости), иначе карточка только
     *  закрывается, если показывать стало нечего. */
    private void syncSurfaceSelection(boolean open) {
        ProjectionSurface s = currentSurface();
        if (s == null) {
            selectedSurfaceId = null;
        }
        surfacePanel.setSurface(s);
        prerigPreview.setSelectedSurfaceId(s != null ? s.getId() : null);
        if (s != null && open) {
            showInspector("surface");
        } else if (s == null && "surface".equals(openInspectorLevel)) {
            hideInspector();
        }
    }

    /** Открывает инспектор проекционной плоскости (кнопка «Параметры экрана…» этапа «3D-сцена» для поверхности). */
    public void showSurfaceParams(ProjectionSurface s) {
        selectSurface(s);
    }

    /** Выбор плоскости не из дерева (клик по ней на холсте, кнопка «+ Поверхность»): отражаем его в дереве и модели. */
    private void selectSurface(ProjectionSurface s) {
        if (s == null) {
            return;
        }
        selectedSurfaceId = s.getId();
        navSel.clear();
        if (model.getCurrentScreen() != null) {
            model.selectScreen(null); // сама вызовет перестройку дерева
        } else {
            rebuild();
        }
        syncSurfaceSelection(true);
    }

    /** «+ Поверхность» — новая проекционная плоскость в текущей сцене. Ставится правее всего, что уже лежит на плане
     *  (иначе по умолчанию легла бы поверх первого экрана в нуле координат), одной записью отмены. */
    private void addSurface() {
        Scene scene = model.getCurrentScene();
        if (scene == null) {
            JOptionPane.showMessageDialog(this, UiText.get("stageSetup", "scene.select"), UiText.get("stageSetup", "scene.missing"),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        try {
            ProjectionSurface s = model.runBatch(UiText.get("stageSetup", "surface.new"), () -> {
                ProjectionSurface created = model.addProjectionSurface("");
                double x = freeXRightOfPlan(scene, created);
                if (x > created.getPosXMm()) {
                    created.setPosXMm(x);
                }
                return created;
            });
            selectSurface(s);
        } catch (RuntimeException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), UiText.get("stageSetup", "error"), JOptionPane.ERROR_MESSAGE);
        }
    }

    /** X (мм) правее самого правого экрана сцены и уже стоящих плоскостей — для новой плоскости. */
    private double freeXRightOfPlan(Scene scene, ProjectionSurface except) {
        double right = 0;
        boolean any = false;
        for (Screen scr : scene.getScreens()) {
            CabinetType t = model.typeOf(scr);
            if (t == null) {
                continue;
            }
            double[] size = com.vjstb.ledscheme.service.ScreenLogic.physicalSizeMm(scr, t, model.getWorkspace());
            right = Math.max(right, scr.getPosXMm() + size[0]);
            any = true;
        }
        for (ProjectionSurface ps : scene.getProjectionSurfaces()) {
            if (ps != except) {
                right = Math.max(right, ps.getPosXMm() + ps.getWidthMm());
                any = true;
            }
        }
        return any ? right + 500 : except.getPosXMm();
    }

    /** Приводит текущий проект/сцену/экран модели в соответствие с узлом дерева
     *  (узел может лежать в НЕ текущем проекте/сцене — тогда сначала переключаем их).
     *
     * <p>Баг-репорт 2026-09-30: ПКМ по узлу проекта → «+ Добавить сцену…» открывал диалог
     *  «Добавить экран». Причина — выбор узла ПРОЕКТА (в том же, уже текущем, проекте) не
     *  сбрасывал {@code model.getCurrentScene()} (сцена оставалась той, что была выбрана
     *  раньше), а {@link #addContextualNode} решает, что добавлять, именно по этому полю:
     *  видит непустую текущую сцену и добавляет экран. {@code selectProject(project)} ниже
     *  сцену/экран сбрасывает, но вызывается только когда меняется САМ проект — для узла
     *  проекта сброс сцены/экрана нужен отдельно, независимо от того, сменился проект или
     *  нет. */
    private void selectInModel(TreePath path) {
        Object obj = userObj(path);
        Project project = ancestorOfType(path, Project.class);
        Scene scene = ancestorOfType(path, Scene.class);
        if (project != null && project != model.getCurrentProject()) {
            model.selectProject(project);
        }
        if (obj instanceof Project) {
            if (model.getCurrentScene() != null) {
                model.selectScene(null);
            }
            return;
        }
        if (scene != null && scene != model.getCurrentScene()) {
            model.selectScene(scene);
        }
        if (obj instanceof Screen scr && scr != model.getCurrentScreen()) {
            model.selectScreen(scr);
        }
    }

    private void updateNavButtons() {
        deleteNodeBtn.setEnabled(navTree.getSelectionCount() > 0);
        deleteProjectBtn.setEnabled(model.getCurrentProject() != null);
    }

    private void onGroupExpansion(TreePath path, boolean collapsed) {
        if (refreshing) return;
        if (userObj(path) instanceof ScreenGroup g) {
            model.setGroupCollapsed(g, collapsed);
        } else if (userObj(path) instanceof SurfaceGroup sg) {
            model.setSurfaceGroupCollapsed(sg, collapsed);
        }
    }

    /** Экраны выделения: явно выделенные + члены выделенных групп, в порядке сцены. */
    private List<Screen> selectedScreens() {
        List<Screen> out = new ArrayList<>();
        TreePath[] paths = navTree.getSelectionPaths();
        if (paths == null) {
            return out;
        }
        Scene scene = null;
        Set<Screen> set = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (TreePath p : paths) {
            Object o = userObj(p);
            if (o instanceof Screen s) {
                set.add(s);
                scene = ancestorOfType(p, Scene.class);
            } else if (o instanceof ScreenGroup g) {
                scene = ancestorOfType(p, Scene.class);
                if (scene != null) {
                    set.addAll(scene.screensOf(g));
                }
            }
        }
        if (scene == null) {
            return out;
        }
        for (Screen s : scene.getScreens()) {
            if (set.contains(s)) {
                out.add(s);
            }
        }
        return out;
    }

    private List<ScreenGroup> selectedGroups() {
        List<ScreenGroup> out = new ArrayList<>();
        TreePath[] paths = navTree.getSelectionPaths();
        if (paths != null) {
            for (TreePath p : paths) {
                if (userObj(p) instanceof ScreenGroup g) {
                    out.add(g);
                }
            }
        }
        return out;
    }

    private Scene selectionScene() {
        TreePath lead = navTree.getLeadSelectionPath();
        return lead == null ? null : ancestorOfType(lead, Scene.class);
    }

    /** После создания экранов (Ctrl+D/Ctrl+V) выделяет их в дереве. */
    private void selectCreatedScreens(List<Screen> created) {
        if (created.isEmpty()) {
            return;
        }
        navSel.clear();
        if (created.size() > 1) {
            navSel.addAll(created);
        }
        model.selectScreen(created.get(created.size() - 1));
    }

    // ---- клавиши дерева ----

    private void bindNavKeys() {
        javax.swing.InputMap im = navTree.getInputMap(JComponent.WHEN_FOCUSED);
        javax.swing.ActionMap am = navTree.getActionMap();
        int menuMask = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        bindNavKey(im, am, javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0),
                "ledScheme.nav.clear", this::clearNavSelection);
        bindNavKey(im, am, javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_D, menuMask),
                "ledScheme.nav.duplicate", this::duplicateSelectedScreens);
        bindNavKey(im, am, javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_C, menuMask),
                "ledScheme.nav.copy", this::copySelectedScreens);
        bindNavKey(im, am, javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_V, menuMask),
                "ledScheme.nav.paste", this::pasteScreensFromClipboard);
    }

    private static void bindNavKey(javax.swing.InputMap im, javax.swing.ActionMap am, javax.swing.KeyStroke ks,
                                   String key, Runnable action) {
        im.put(ks, key);
        am.put(key, new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                action.run();
            }
        });
    }

    /** Esc в дереве — снять выделение целиком. selectProject(null) каскадом обнуляет
     *  и сцену, и экран — то же самое, что «ничего не выбрано» при старте, не
     *  частичный откат на уровень выше. */
    private void clearNavSelection() {
        navSel.clear();
        navTree.clearSelection();
        model.selectProject(null);
    }

    // ---- дублирование / копирование / вставка экранов ----

    private void duplicateSelectedScreens() {
        List<Screen> screens = selectedScreens();
        Scene scene = selectionScene();
        if (screens.isEmpty() && !selectedSurfaces().isEmpty()) {
            duplicateSelectedSurfaces();
            return;
        }
        if (screens.isEmpty() || scene == null || scene != model.getCurrentScene()) {
            return;
        }
        tryRun(() -> selectCreatedScreens(model.duplicateScreens(scene, screens)));
    }

    private void copySelectedScreens() {
        List<Screen> screens = selectedScreens();
        if (screens.isEmpty()) {
            return;
        }
        screenClipboard = new ArrayList<>();
        for (Screen s : screens) {
            screenClipboard.add(AppModel.ScreenTemplate.of(s));
        }
    }

    /** Вставка — в выделенную группу (или в группу выделенного экрана), иначе на
     *  выделенную сцену без группы. */
    private void pasteScreensFromClipboard() {
        Scene scene = selectionScene();
        TreePath lead = navTree.getLeadSelectionPath();
        if (screenClipboard.isEmpty() || scene == null || lead == null || scene != model.getCurrentScene()) {
            return;
        }
        Object leadObj = userObj(lead);
        ScreenGroup target = leadObj instanceof ScreenGroup g ? g
                : leadObj instanceof Screen s ? scene.groupOf(s) : null;
        tryRun(() -> selectCreatedScreens(model.pasteScreens(scene, screenClipboard, target)));
    }

    // ---- контекстное меню ----

    private void maybeShowNavPopup(java.awt.event.MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        TreePath at = navTree.getClosestPathForLocation(e.getX(), e.getY());
        java.awt.Rectangle rb = at != null ? navTree.getPathBounds(at) : null;
        if (rb == null || e.getY() < rb.y || e.getY() >= rb.y + rb.height) {
            return;
        }
        navTree.requestFocusInWindow();
        if (!navTree.isPathSelected(at)) {
            navTree.setSelectionPath(at);
        }
        javax.swing.JPopupMenu menu = buildNavMenu(at);
        if (menu.getComponentCount() > 0) {
            menu.show(navTree, e.getX(), e.getY());
        }
    }

    private javax.swing.JPopupMenu buildNavMenu(TreePath at) {
        javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
        List<ScreenGroup> groups = selectedGroups();
        List<Screen> screens = selectedScreens();
        Scene scene = selectionScene();
        Object atObj = userObj(at);
        if (!selectedSurfaceGroups().isEmpty()) {
            addSurfaceGroupMenuItems(menu, scene, selectedSurfaceGroups());
        } else if (!groups.isEmpty()) {
            addGroupMenuItems(menu, scene, groups);
        } else if (!screens.isEmpty()) {
            addScreenMenuItems(menu, scene, screens);
        } else if (!selectedSurfaces().isEmpty()) {
            addSurfaceMenuItems(menu, selectedSurfaces());
        } else if (atObj instanceof Scene) {
            menu.add(menuItem(UiText.get("stageSetup", "screen.add"), this::addScreen));
            menu.add(menuItem(UiText.get("stageSetup", "surface.add"), this::addSurface));
            javax.swing.JMenuItem paste = menuItem(pasteLabel(), java.awt.event.KeyEvent.VK_V,
                this::pasteScreensFromClipboard);
            paste.setEnabled(!screenClipboard.isEmpty());
            menu.add(paste);
            menu.addSeparator();
            menu.add(menuItem(UiText.get("stageSetup", "scene.delete"), this::deleteSelectedNodes));
        } else if (atObj instanceof Project) {
            menu.add(menuItem(UiText.get("stageSetup", "scene.add"), this::addContextualNode));
            menu.addSeparator();
            menu.add(menuItem(UiText.get("stageSetup", "project.delete"), this::deleteSelectedNodes));
        }
        return menu;
    }

    private String pasteLabel() {
        return UiText.get("stageSetup", "paste", (screenClipboard.isEmpty() ? "" : " (" + screenClipboard.size() + ")"));
    }

    private static javax.swing.JMenuItem menuItem(String text, Runnable action) {
        javax.swing.JMenuItem item = new javax.swing.JMenuItem(text);
        item.addActionListener(e -> action.run());
        return item;
    }

    /** Пункт с подсказкой сочетания клавиш справа (само сочетание обрабатывает
     *  {@link #bindNavKeys} на дереве — здесь оно только отображается). */
    private static javax.swing.JMenuItem menuItem(String text, int keyCode, Runnable action) {
        javax.swing.JMenuItem item = menuItem(text, action);
        item.setAccelerator(javax.swing.KeyStroke.getKeyStroke(keyCode,
                java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()));
        return item;
    }

    private void addGroupMenuItems(javax.swing.JPopupMenu menu, Scene scene, List<ScreenGroup> groups) {
        if (groups.size() == 1) {
            menu.add(menuItem(UiText.get("stageSetup", "rename"), () -> renameGroup(groups.get(0))));
        }
        // Цвет группы = метка всех её экранов (см. AppModel#setGroupColor)
        javax.swing.JMenu colorMenu = new javax.swing.JMenu(UiText.get("stageSetup", "group.color"));
        ScreenTagColor current = groups.get(0).getTagColor();
        boolean sameColor = groups.stream().allMatch(g -> g.getTagColor() == groups.get(0).getTagColor());
        javax.swing.ButtonGroup bg = new javax.swing.ButtonGroup();
        for (ScreenTagColor c : ScreenTagColor.values()) {
            javax.swing.JRadioButtonMenuItem item = new javax.swing.JRadioButtonMenuItem(c.toString(),
                    new TagDotIcon(c.color()), sameColor && c == current);
            item.addActionListener(e -> {
                for (ScreenGroup g : groups) {
                    model.setGroupColor(scene, g, c);
                }
            });
            bg.add(item);
            colorMenu.add(item);
        }
        menu.add(colorMenu);
        boolean allCollapsed = groups.stream().allMatch(ScreenGroup::isCollapsed);
        menu.add(menuItem(allCollapsed ? UiText.get("stageSetup", "expand") : UiText.get("stageSetup", "collapse"), () -> setSelectedGroupsExpanded(allCollapsed)));
        menu.addSeparator();
        addClipboardMenuItems(menu);
        menu.addSeparator();
        menu.add(menuItem(UiText.get("stageSetup", "group.ungroup"), () -> model.dissolveGroups(scene, groups)));
        menu.add(menuItem(groups.size() == 1 ? UiText.get("stageSetup", "group.delete") : UiText.get("stageSetup", "group.deleteSeveral"),
                this::deleteSelectedNodes));
    }

    private void addScreenMenuItems(javax.swing.JPopupMenu menu, Scene scene, List<Screen> screens) {
        if (screens.size() >= 2) {
            menu.add(menuItem(UiText.get("stageSetup", "group.create"), () -> createGroupFrom(scene, screens)));
        }
        // «Добавить в группу ▸» — список уже созданных групп сцены (кроме тех, где
        // ВСЕ выделенные экраны и так состоят) + «Новая группа…»
        javax.swing.JMenu addTo = new javax.swing.JMenu(UiText.get("stageSetup", "group.addTo"));
        for (ScreenGroup g : scene.getScreenGroups()) {
            boolean alreadyAll = screens.stream().allMatch(s -> g.getId().equals(s.getGroupId()));
            if (alreadyAll) {
                continue;
            }
            javax.swing.JMenuItem item = new javax.swing.JMenuItem(g.getName(), new TagDotIcon(g.getTagColor().color()));
            item.addActionListener(e -> model.addScreensToGroup(scene, screens, g));
            addTo.add(item);
        }
        if (addTo.getItemCount() > 0) {
            addTo.addSeparator();
        }
        addTo.add(menuItem(UiText.get("stageSetup", "group.new"), () -> createGroupFrom(scene, screens)));
        menu.add(addTo);
        if (screens.stream().anyMatch(s -> scene.groupOf(s) != null)) {
            menu.add(menuItem(UiText.get("stageSetup", "group.ungroup"), () -> model.ungroupScreens(scene, screens)));
        }
        menu.addSeparator();
        addClipboardMenuItems(menu);
        menu.addSeparator();
        menu.add(menuItem(screens.size() == 1 ? UiText.get("stageSetup", "surface.convert")
                : UiText.get("stageSetup", "surface.convertMany", screens.size()), () -> convertScreensToSurfaces(screens)));
        menu.add(menuItem(screens.size() == 1 ? UiText.get("stageSetup", "screen.delete") : UiText.get("stageSetup", "screen.deleteMany", screens.size()),
                this::deleteSelectedNodes));
    }

    /** «Экран → поверхность»: предупреждает, что цепочки/карты/узлы схемы экрана пропадут, затем конвертирует. */
    private void convertScreensToSurfaces(List<Screen> screens) {
        Scene scene = selectionScene();
        if (scene == null || scene != model.getCurrentScene() || screens.isEmpty()) {
            return;
        }
        String what = screens.size() == 1 ? UiText.get("stageSetup", "screen.named", screens.get(0).getName())
                : UiText.get("stageSetup", "screen.count", screens.size());
        int ok = JOptionPane.showConfirmDialog(this,
                UiText.get("stageSetup", "surface.convertPrompt", what),
                UiText.get("stageSetup", "surface.convertTitle"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (ok != JOptionPane.OK_OPTION) {
            return;
        }
        tryRun(() -> {
            List<ProjectionSurface> made = model.convertScreensToSurfaces(screens);
            selectSurface(made.get(made.size() - 1));
        });
    }

    /** «Поверхность → экран»: диалог выбора кабинета/сетки (сетка подбирается под размер поверхности). */
    private void convertSurfaceToScreen(ProjectionSurface s) {
        if (model.getCabinetTypes().isEmpty()) {
            JOptionPane.showMessageDialog(this, UiText.get("stageSetup", "cabinet.addFirst"), UiText.get("stageSetup", "cabinet.none"),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        com.vjstb.ledscheme.ui.NewScreenDialog dialog = new com.vjstb.ledscheme.ui.NewScreenDialog(
                javax.swing.SwingUtilities.getWindowAncestor(this), model, model.getCabinetTypes(), s.getName(),
                s.getPosXMm(), s.getPosYMm(), model.getCurrentScene() != null
                        ? model.getCurrentScene().getScreenDefaults() : null);
        dialog.coverSurface(s.getWidthMm(), s.getHeightMm());
        com.vjstb.ledscheme.ui.NewScreenDialog.Result r = dialog.showDialog();
        if (r == null) {
            return;
        }
        tryRun(() -> {
            Screen scr = model.convertSurfaceToScreen(s, r.name(), r.cabinetTypeId(), r.rows(), r.cols(),
                    r.posX(), r.posY(), r.mountType());
            selectedSurfaceId = null;
            model.selectScreen(scr);
        });
    }

    /** Меню проекционных плоскостей: копия и переименование — только для одной, удаление — для любого числа. */
    private void addSurfaceMenuItems(javax.swing.JPopupMenu menu, List<ProjectionSurface> surfaces) {
        if (surfaces.size() == 1) {
            ProjectionSurface s = surfaces.get(0);
            menu.add(menuItem(UiText.get("stageSetup", "copy.name"), () -> duplicateSelectedSurfaces()));
            menu.add(menuItem(UiText.get("stageSetup", "rename"), () -> renameSurface(s)));
            menu.add(menuItem(UiText.get("stageSetup", "screen.convert"), () -> convertSurfaceToScreen(s)));
            menu.addSeparator();
        }
        boolean allHidden = surfaces.stream().allMatch(ProjectionSurface::isHiddenInSetup);
        menu.add(menuItem(allHidden ? UiText.get("stageSetup", "plan.show") : UiText.get("stageSetup", "plan.hide"),
                () -> model.setSurfacesHiddenInSetup(selectionScene(), surfaces, !allHidden)));
        addSurfaceGroupingItems(menu, selectionScene(), surfaces);
        menu.addSeparator();
        menu.add(menuItem(surfaces.size() == 1 ? UiText.get("stageSetup", "delete") : UiText.get("stageSetup", "surface.deleteMany", surfaces.size()),
                this::deleteSelectedNodes));
    }

    /** «Объединить в группу…», «Добавить в группу ▸», «Разгруппировать» для плоскостей (группы плоскостей — отдельные
     *  от групп экранов). */
    private void addSurfaceGroupingItems(javax.swing.JPopupMenu menu, Scene scene, List<ProjectionSurface> surfaces) {
        if (scene == null) {
            return;
        }
        menu.addSeparator();
        if (surfaces.size() >= 2) {
            menu.add(menuItem(UiText.get("stageSetup", "group.create"), () -> createSurfaceGroupFrom(scene, surfaces)));
        }
        javax.swing.JMenu addTo = new javax.swing.JMenu(UiText.get("stageSetup", "group.addTo"));
        for (SurfaceGroup g : scene.getSurfaceGroups()) {
            boolean alreadyAll = surfaces.stream().allMatch(s -> g.getId().equals(s.getGroupId()));
            if (alreadyAll) {
                continue;
            }
            javax.swing.JMenuItem item = new javax.swing.JMenuItem(g.getName(),
                    new SurfaceDotIcon(g.getTagColor().color()));
            item.addActionListener(e -> model.addSurfacesToGroup(scene, surfaces, g));
            addTo.add(item);
        }
        if (addTo.getItemCount() > 0) {
            addTo.addSeparator();
        }
        addTo.add(menuItem(UiText.get("stageSetup", "group.new"), () -> createSurfaceGroupFrom(scene, surfaces)));
        menu.add(addTo);
        if (surfaces.stream().anyMatch(s -> s.getGroupId() != null)) {
            menu.add(menuItem(UiText.get("stageSetup", "group.ungroup"), () -> model.ungroupSurfaces(scene, surfaces)));
        }
    }

    private void addSurfaceGroupMenuItems(javax.swing.JPopupMenu menu, Scene scene, List<SurfaceGroup> groups) {
        if (groups.size() == 1) {
            SurfaceGroup g = groups.get(0);
            menu.add(menuItem(UiText.get("stageSetup", "rename"), () -> {
                String name = JOptionPane.showInputDialog(this, UiText.get("stageSetup", "group.name"), g.getName());
                if (name != null && !name.trim().isEmpty() && !name.trim().equals(g.getName())) {
                    model.renameSurfaceGroup(g, name.trim());
                }
            }));
        }
        javax.swing.JMenu colorMenu = new javax.swing.JMenu(UiText.get("stageSetup", "group.color"));
        boolean same = groups.stream().allMatch(g -> g.getTagColor() == groups.get(0).getTagColor());
        javax.swing.ButtonGroup bg = new javax.swing.ButtonGroup();
        for (ScreenTagColor c : ScreenTagColor.values()) {
            javax.swing.JRadioButtonMenuItem item = new javax.swing.JRadioButtonMenuItem(c.toString(),
                    new TagDotIcon(c.color()), same && c == groups.get(0).getTagColor());
            item.addActionListener(e -> {
                for (SurfaceGroup g : groups) {
                    model.setSurfaceGroupColor(scene, g, c);
                }
            });
            bg.add(item);
            colorMenu.add(item);
        }
        menu.add(colorMenu);
        boolean allCollapsed = groups.stream().allMatch(SurfaceGroup::isCollapsed);
        menu.add(menuItem(allCollapsed ? UiText.get("stageSetup", "expand") : UiText.get("stageSetup", "collapse"), () -> {
            TreePath[] paths = navTree.getSelectionPaths();
            if (paths != null) {
                for (TreePath p : paths) {
                    if (userObj(p) instanceof SurfaceGroup) {
                        if (allCollapsed) {
                            navTree.expandPath(p);
                        } else {
                            navTree.collapsePath(p);
                        }
                    }
                }
            }
        }));
        List<ProjectionSurface> members = selectedSurfaces();
        boolean allHidden = members.stream().allMatch(ProjectionSurface::isHiddenInSetup);
        menu.add(menuItem(allHidden ? UiText.get("stageSetup", "plan.show") : UiText.get("stageSetup", "plan.hide"),
                () -> model.setSurfacesHiddenInSetup(scene, members, !allHidden)));
        menu.addSeparator();
        menu.add(menuItem(UiText.get("stageSetup", "group.ungroup"), () -> model.dissolveSurfaceGroups(scene, groups)));
        menu.add(menuItem(groups.size() == 1 ? UiText.get("stageSetup", "surfaceGroup.delete") : UiText.get("stageSetup", "surfaceGroup.deleteSeveral"),
                this::deleteSelectedNodes));
    }

    private void createSurfaceGroupFrom(Scene scene, List<ProjectionSurface> surfaces) {
        int n = scene.getSurfaceGroups().size() + 1;
        String name = JOptionPane.showInputDialog(this, UiText.get("stageSetup", "surfaceGroup.name"), UiText.get("stageSetup", "surfaceGroup.default", n));
        if (name == null || name.trim().isEmpty()) {
            return;
        }
        tryRun(() -> {
            SurfaceGroup g = model.groupSurfaces(scene, surfaces, name.trim());
            navSel.clear();
            navSel.add(g);
        });
    }

    private void renameSurface(ProjectionSurface s) {
        String name = JOptionPane.showInputDialog(this, UiText.get("stageSetup", "surface.name"), s.getName());
        if (name != null && !name.trim().isEmpty() && !name.trim().equals(s.getName())) {
            tryRun(() -> model.renameProjectionSurface(s, name.trim()));
        }
    }

    /** «Копия» плоскости (и Ctrl+D на ней): копия встаёт рядом и выбирается. */
    private void duplicateSelectedSurfaces() {
        Scene scene = selectionScene();
        if (scene == null || scene != model.getCurrentScene()) {
            return;
        }
        List<ProjectionSurface> sources = selectedSurfaces();
        if (sources.isEmpty()) {
            return;
        }
        tryRun(() -> {
            ProjectionSurface last = null;
            for (ProjectionSurface src : sources) {
                last = model.duplicateProjectionSurface(src);
            }
            selectSurface(last);
        });
    }

    private void addClipboardMenuItems(javax.swing.JPopupMenu menu) {
        menu.add(menuItem(UiText.get("stageSetup", "duplicate"), java.awt.event.KeyEvent.VK_D, this::duplicateSelectedScreens));
        menu.add(menuItem(UiText.get("stageSetup", "copy"), java.awt.event.KeyEvent.VK_C, this::copySelectedScreens));
        javax.swing.JMenuItem paste = menuItem(pasteLabel(), java.awt.event.KeyEvent.VK_V,
                this::pasteScreensFromClipboard);
        paste.setEnabled(!screenClipboard.isEmpty());
        menu.add(paste);
    }

    private void setSelectedGroupsExpanded(boolean expanded) {
        TreePath[] paths = navTree.getSelectionPaths();
        if (paths == null) {
            return;
        }
        for (TreePath p : paths) {
            if (userObj(p) instanceof ScreenGroup) {
                if (expanded) {
                    navTree.expandPath(p);
                } else {
                    navTree.collapsePath(p);
                }
            }
        }
    }

    /** «Объединить в группу…» — спрашивает название (по умолчанию «Группа N»),
     *  создаёт группу и оставляет её выделенной в дереве. */
    private void createGroupFrom(Scene scene, List<Screen> screens) {
        int n = scene.getScreenGroups().size() + 1;
        while (groupNameTaken(scene, UiText.get("stageSetup", "group.default", n))) {
            n++;
        }
        String name = JOptionPane.showInputDialog(this, UiText.get("stageSetup", "group.name"), UiText.get("stageSetup", "group.default", n));
        if (name == null || name.trim().isEmpty()) {
            return;
        }
        tryRun(() -> {
            ScreenGroup g = model.groupScreens(scene, screens, name.trim());
            navSel.clear();
            navSel.add(g);
        });
    }

    private static boolean groupNameTaken(Scene scene, String name) {
        for (ScreenGroup g : scene.getScreenGroups()) {
            if (name.equals(g.getName())) {
                return true;
            }
        }
        return false;
    }

    private void renameGroup(ScreenGroup g) {
        String name = JOptionPane.showInputDialog(this, UiText.get("stageSetup", "group.name"), g.getName());
        if (name != null && !name.trim().isEmpty() && !name.trim().equals(g.getName())) {
            model.renameGroup(g, name.trim());
        }
    }

    // ---- добавление / удаление узлов ----

    /** Действие {@link #addNodeBtn} — какой именно уровень добавляется, определяется
     *  тем, что СЕЙЧАС выбрано в модели (дерево и модель всегда синхронны вне
     *  {@code refreshing}): есть сцена — новый экран (тот же диалог, что и раньше,
     *  см. {@link #addScreen}); есть только проект — новая сцена в нём; ничего не
     *  выбрано — новый проект. Имя проекта/сцены — через тот же {@code
     *  JOptionPane.showInputDialog} с подсказкой по умолчанию, что и везде в
     *  проекте (см. например {@code PersonalizationDialog}), вместо отдельного
     *  постоянного текстового поля — баг-репорт 2026-09-15 "кнопка добавить
     *  проект/сцену/экран заменяется", а не сосуществует с полем ввода рядом. */
    private void addContextualNode() {
        if (model.getCurrentScene() != null) {
            addScreen();
            return;
        }
        if (model.getCurrentProject() != null) {
            String suggested = UiText.get("stageSetup", "scene.default", (model.getCurrentProject().getScenes().size() + 1));
            String name = JOptionPane.showInputDialog(this, UiText.get("stageSetup", "scene.name"), suggested);
            if (name != null && !name.trim().isEmpty()) {
                model.selectScene(model.addScene(name.trim()));
            }
            return;
        }
        addProject();
    }

    /** «✕ Удалить проект» над деревом — текущий проект модели, независимо от того,
     *  какой узел выделен. */
    private void deleteCurrentProject() {
        Project p = model.getCurrentProject();
        if (p != null && confirm(UiText.get("stageSetup", "project.deleteNamed", p.getName()))) {
            model.deleteProject(p);
        }
    }

    /** Кнопка «+ Проект» над деревом — всегда новый проект, независимо от выбора. */
    private void addProject() {
        String suggested = UiText.get("stageSetup", "project.default", (model.getProjects().size() + 1));
        String name = JOptionPane.showInputDialog(this, UiText.get("stageSetup", "project.name"), suggested);
        if (name != null && !name.trim().isEmpty()) {
            model.selectProject(model.addProject(name.trim()));
        }
    }

    /** «Экспорт таблицы экранов…» — та же таблица, что и «Экспорт легенды портов…»
     *  на этапе «Сигнал» (см. {@code SchemaPanel#exportPortLegend}), но со списком
     *  экранов сцены (номер/габариты/разрешение/вес/тип монтажа) вместо портов
     *  контроллеров, и с рядом пронумерованных прямоугольников экранов сверху. */
    private void exportScreensOverview() {
        Scene scene = model.getCurrentScene();
        if (scene == null) {
            return;
        }
        List<Screen> screens = scene.getScreens();
        if (screens.isEmpty()) {
            JOptionPane.showMessageDialog(this, UiText.get("stageSetup", "screen.exportEmpty"),
                    UiText.get("stageSetup", "list.empty"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        // Что печатать (легенда кабинетов, статистика, фермы, легенда ферм) — общий диалог с этапом
        // «Вывод»; выбор запоминается в профиле
        ScreensExportOptions chosen = ScreensExportOptions.ask(this, settings);
        if (chosen == null) {
            return;
        }
        CurrentSchemeExporter.export(this, model, settings,
                scene.getName() + OutputPaths.term(settings.getSettings().isEnglishExportNames(), " — экраны", " - screens"),
                dpiScale -> com.vjstb.ledscheme.ui.SchemeRenderer.renderScreensOverviewImage(
                        scene.getName(), model, screens, dpiScale, chosen.legend(), chosen.stats(),
                        chosen.trusses(), chosen.trussLegend()),
                (target,dpiScale) -> com.vjstb.ledscheme.service.tz.RigtechPdfWriter.write(target,scene.getName(),model,
                        screens,dpiScale,chosen.legend(),chosen.stats(),chosen.trusses(),chosen.trussLegend()));
    }

    /** Delete/Backspace, «✕ Удалить» и пункты «Удалить…» контекстного меню. Экраны и
     *  группы (мультивыбор) удаляются одним подтверждением; группа — вместе со всеми
     *  экранами (предупреждение об этом в тексте подтверждения). */
    private void deleteSelectedNodes() {
        TreePath[] paths = navTree.getSelectionPaths();
        if (paths == null || paths.length == 0) {
            return;
        }
        if (paths.length == 1) {
            Object obj = userObj(paths[0]);
            if (obj instanceof Project p) {
                if (confirm(UiText.get("stageSetup", "project.deletePrompt"))) model.deleteProject(p);
                return;
            } else if (obj instanceof Scene s) {
                if (confirm(UiText.get("stageSetup", "scene.deletePrompt"))) model.deleteScene(s);
                return;
            }
        }
        List<Screen> screens = selectedScreens();
        List<ScreenGroup> groups = selectedGroups();
        List<ProjectionSurface> surfaces = selectedSurfaces();
        Scene scene = selectionScene();
        if ((screens.isEmpty() && surfaces.isEmpty()) || scene == null || scene != model.getCurrentScene()) {
            return;
        }
        String msg;
        if (screens.isEmpty()) {
            msg = surfaces.size() == 1 ? UiText.get("stageSetup", "surface.deleteNamed", surfaces.get(0).getName())
                    : UiText.get("stageSetup", "surface.deleteSelected", surfaces.size());
        } else if (!groups.isEmpty()) {
            msg = UiText.get("stageSetup", "group.deletePrompt",
                    (groups.size() == 1 ? UiText.get("stageSetup", "group.deleteNamed", groups.get(0).getName())
                    : UiText.get("stageSetup", "group.deleteCount", groups.size())), screens.size());
        } else if (screens.size() == 1) {
            msg = UiText.get("stageSetup", "screen.deleteNamed", screens.get(0).getName());
        } else {
            msg = UiText.get("stageSetup", "screen.deleteSelected", screens.size());
        }
        if (!screens.isEmpty() && !surfaces.isEmpty()) {
            msg += UiText.get("stageSetup", "surface.alsoDeleted", surfaces.size());
        }
        if (confirm(msg)) {
            navSel.clear();
            selectedSurfaceId = null;
            if (surfaces.isEmpty()) {
                model.deleteScreens(screens);
            } else if (screens.isEmpty() && surfaces.size() == 1) {
                model.deleteProjectionSurface(surfaces.get(0));
            } else {
                // несколько поверхностей и/или экраны вместе с поверхностями — одной записью отмены
                model.runBatch(UiText.get("stageSetup", "tree.deleteTitle"), () -> {
                    if (!screens.isEmpty()) {
                        model.deleteScreens(screens);
                    }
                    for (ProjectionSurface s : surfaces) {
                        model.deleteProjectionSurface(s);
                    }
                    return null;
                });
            }
        }
    }

    /** Перетаскивание строк экранов/групп для смены порядка и перехода между
     *  группами — порядок значим (сквозная нумерация портов, см. {@link
     *  AppModel#reorderScreens}/{@link AppModel#moveScreens}). Тащится всё
     *  выделение целиком (экраны и/или группы одной сцены). Бросить можно
     *  только внутрь той же сцены: на уровень сцены (экран выходит из группы) или
     *  внутрь группы (экран входит в неё); целые группы вложить друг в друга
     *  нельзя. {@code canImport} сверяет родителя точки вставки с сценой
     *  перетаскиваемых узлов, иначе перенос в чужую сцену молча бы не имел смысла. */
    private void enableScreenReorder() {
        navTree.setDragEnabled(true);
        navTree.setDropMode(javax.swing.DropMode.INSERT);
        navTree.setTransferHandler(new javax.swing.TransferHandler() {
            private List<Screen> dragScreens;
            private Scene dragScene;
            private boolean dragHasGroup;
            /** Тащат плоскости (а не экраны): бросить можно на группу плоскостей или на сцену (убрать из группы). */
            private List<ProjectionSurface> dragSurfaces;

            @Override
            public int getSourceActions(JComponent c) {
                return MOVE;
            }

            @Override
            protected java.awt.datatransfer.Transferable createTransferable(JComponent c) {
                dragScreens = null;
                dragScene = null;
                dragSurfaces = null;
                TreePath[] paths = navTree.getSelectionPaths();
                if (paths != null && isValidMultiSelection(paths) && !selectedSurfaces().isEmpty()
                        && selectedScreens().isEmpty()) {
                    dragSurfaces = selectedSurfaces();
                    dragScene = ancestorOfType(paths[0], Scene.class);
                    return new java.awt.datatransfer.StringSelection(dragSurfaces.get(0).getId());
                }
                if (paths == null || !isValidMultiSelection(paths) || !selectedSurfaces().isEmpty()) {
                    return null; // плоскости вместе с экранами не таскаем
                }
                List<Screen> screens = selectedScreens();
                if (screens.isEmpty()) {
                    return null;
                }
                dragHasGroup = false;
                for (TreePath p : paths) {
                    dragHasGroup |= userObj(p) instanceof ScreenGroup;
                }
                dragScreens = screens;
                dragScene = ancestorOfType(paths[0], Scene.class);
                return new java.awt.datatransfer.StringSelection(screens.get(0).getId());
            }

            @Override
            public boolean canImport(TransferSupport support) {
                if (support.isDrop() && dragSurfaces != null) {
                    TreePath sp = ((JTree.DropLocation) support.getDropLocation()).getPath();
                    Object target = sp != null ? userObj(sp) : null;
                    return target == dragScene
                            || (target instanceof SurfaceGroup g && dragScene.getSurfaceGroups().contains(g));
                }
                if (!support.isDrop() || dragScreens == null) {
                    return false;
                }
                JTree.DropLocation dl = (JTree.DropLocation) support.getDropLocation();
                TreePath path = dl.getPath();
                if (path == null || dl.getChildIndex() < 0) {
                    return false;
                }
                Object parent = userObj(path);
                if (parent == dragScene) {
                    return true;
                }
                if (parent instanceof ScreenGroup g && !dragHasGroup && dragScene.getScreenGroups().contains(g)) {
                    // «бросить в саму себя» — все члены группы и так перетаскиваются
                    return !dragScreens.containsAll(dragScene.screensOf(g));
                }
                return false;
            }

            @Override
            public boolean importData(TransferSupport support) {
                if (!canImport(support)) {
                    return false;
                }
                if (dragSurfaces != null) {
                    Object target = userObj(((JTree.DropLocation) support.getDropLocation()).getPath());
                    List<ProjectionSurface> moving = dragSurfaces;
                    Scene scene = dragScene;
                    dragSurfaces = null;
                    dragScene = null;
                    if (target instanceof SurfaceGroup g) {
                        model.addSurfacesToGroup(scene, moving, g);
                    } else {
                        model.ungroupSurfaces(scene, moving);
                    }
                    return true;
                }
                JTree.DropLocation dl = (JTree.DropLocation) support.getDropLocation();
                DefaultMutableTreeNode parentNode = (DefaultMutableTreeNode) dl.getPath().getLastPathComponent();
                ScreenGroup targetGroup = parentNode.getUserObject() instanceof ScreenGroup g ? g : null;
                // экран, ПЕРЕД которым встанут перетаскиваемые: первый из «остающихся»
                // на месте среди соседей справа от точки вставки; нет такого — в конец
                // контейнера
                Screen before = null;
                for (int i = dl.getChildIndex(); i < parentNode.getChildCount() && before == null; i++) {
                    before = firstStaying((DefaultMutableTreeNode) parentNode.getChildAt(i), dragScreens);
                }
                List<Screen> moving = dragScreens;
                Scene scene = dragScene;
                boolean changeGroup = !dragHasGroup;
                dragScreens = null;
                dragScene = null;
                model.moveScreens(scene, moving, before, targetGroup, changeGroup);
                return true;
            }

            @Override
            protected void exportDone(JComponent source, java.awt.datatransfer.Transferable data, int action) {
                dragSurfaces = null;
                dragScreens = null;
                dragScene = null;
            }
        });
    }

    /** Первый экран узла ({@code node} — сам экран либо группа), не входящий в
     *  {@code moving}; {@code null} — все экраны узла перетаскиваются. */
    private static Screen firstStaying(DefaultMutableTreeNode node, List<Screen> moving) {
        if (node.getUserObject() instanceof Screen s) {
            return moving.contains(s) ? null : s;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            Object o = ((DefaultMutableTreeNode) node.getChildAt(i)).getUserObject();
            if (o instanceof Screen s && !moving.contains(s)) {
                return s;
            }
        }
        return null;
    }

    private void addScreen() {
        if (model.getCabinetTypes().isEmpty()) {
            JOptionPane.showMessageDialog(this, UiText.get("stageSetup", "cabinet.addFirst"), UiText.get("stageSetup", "cabinet.none"),
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        int n = model.getCurrentScene() != null ? model.getCurrentScene().getScreens().size() + 1 : 1;
        double[] pos = model.suggestedNextPosition(model.getCabinetTypes().get(0).getId(), 3);
        com.vjstb.ledscheme.ui.NewScreenDialog dialog = new com.vjstb.ledscheme.ui.NewScreenDialog(
                javax.swing.SwingUtilities.getWindowAncestor(this), model, model.getCabinetTypes(), UiText.get("stageSetup", "screen.default", n),
                pos[0], pos[1], model.getCurrentScene() != null ? model.getCurrentScene().getScreenDefaults() : null);
        com.vjstb.ledscheme.ui.NewScreenDialog.Result r = dialog.showDialog();
        if (r == null) {
            return;
        }
        try {
            Screen s = model.addScreen(r.name(), r.cabinetTypeId(), r.rows(), r.cols(), r.posX(), r.posY(),
                    r.mountType());
            model.selectScreen(s);
        } catch (RuntimeException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), UiText.get("stageSetup", "error"), JOptionPane.ERROR_MESSAGE);
        }
    }

    // ---- прериг ----

    private JPanel buildPrerig() {
        JPanel stats = UiKit.vbox();
        prerigStats = stats;
        stats.add(statRow(UiText.get("stageSetup", "stats.screens"), prerigScreens));
        stats.add(statRow(UiText.get("stageSetup", "stats.cabinets"), prerigCabinets));
        stats.add(com.vjstb.ledscheme.ui.ParameterSources.tag(statRow(UiText.get("stageSetup", "stats.power"), prerigPower), "scene.power"));
        stats.add(com.vjstb.ledscheme.ui.ParameterSources.tag(statRow(UiText.get("stageSetup", "stats.weight"), prerigWeight), "scene.weight"));
        stats.add(UiKit.vgap());

        // v3.0: быстрый доступ к панелям уровней подвеса/конструктива — раньше это
        // были постоянно видимые блоки полей ПОД холстом (см. class-javadoc {@link
        // #prerigLayered}), теперь холст растягивается на всю секцию, а панели
        // открываются по запросу — этой кнопкой или кликом по соответствующему
        // уровню прямо на холсте (см. setRigLevelListener ниже). Кнопка «Форма
        // экрана» отсюда убрана — та же правка ячеек (вырезание/переформовка)
        // теперь прямо на холсте, ПКМ по кабинету в режиме «Кабинеты по отдельности»
        // (см. SceneCanvasPanel, баг-репорт 2026-09-14 "избавляемся от отдельного
        // окна").
        // «Параметры экрана…» — первой, в отличие от «Подвес…»/«Конструктив…» видна
        // ВСЕГДА, пока выбран экран (не зависит от способа монтажа), см.
        // applyMountTypeVisibility.
        screenParamsQuickBtn = new JButton(UiText.get("stageSetup", "screen.properties"));
        screenParamsQuickBtn.setName("screenParameters");
        screenParamsQuickBtn.setToolTipText(UiText.get("stageSetup", "screen.propertiesTip"));
        screenParamsQuickBtn.addActionListener(e -> {
            if (prerigViews != null && prerigViews.getSelectedIndex() == 1)
                showScreenParamsDialog(SwingUtilities.getWindowAncestor(this), model.getCurrentScreen());
            else showInspector("screen");
        });
        riggingQuickBtn = new JButton(UiText.get("stageSetup", "rigging"));
        riggingQuickBtn.setToolTipText(UiText.get("stageSetup", "rigging.tip"));
        riggingQuickBtn.addActionListener(e -> showInspector("rigging"));
        structureQuickBtn = new JButton(UiText.get("stageSetup", "structure"));
        structureQuickBtn.setToolTipText(UiText.get("stageSetup", "structure.tip"));
        structureQuickBtn.addActionListener(e -> showInspector("structure"));
        floorQuickBtn = new JButton(UiText.get("stageSetup", "floor"));
        floorQuickBtn.setToolTipText(UiText.get("stageSetup", "floor.tip"));
        floorQuickBtn.addActionListener(e -> showInspector("floor"));
        JPanel quickButtonsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        quickButtonsRow.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
        quickButtonsRow.add(screenParamsQuickBtn);
        quickButtonsRow.add(riggingQuickBtn);
        quickButtonsRow.add(structureQuickBtn);
        quickButtonsRow.add(floorQuickBtn);
        // «Параметры по умолчанию…» — сценовый (не поэкранный) уровень, выровнен
        // ПРАВЕЕ трёх кнопок выше (запрос пользователя), чтобы визуально читаться
        // отдельно от них: те правят выбранный экран, эта — стартовые значения
        // ДЛЯ БУДУЩИХ экранов сцены.
        defaultsQuickBtn = new JButton(UiText.get("stageSetup", "defaults"));
        defaultsQuickBtn.setToolTipText(UiText.get("stageSetup", "defaults.tip"));
        defaultsQuickBtn.addActionListener(e -> showInspector("defaults"));
        JPanel quickButtonsWrap = new JPanel(new BorderLayout());
        quickButtonsWrap.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
        quickButtonsWrap.add(quickButtonsRow, BorderLayout.WEST);
        quickButtonsWrap.add(defaultsQuickBtn, BorderLayout.EAST);
        stats.add(quickButtonsWrap);
        stats.add(UiKit.vgap());

        // Мини-превью раскладки сцены: показывает все экраны сцены сразу, но
        // активным (выделенным) становится только выбранный в списке слева —
        // остальные притушены (setCompact(true)), без подписей и метража. Ферма и
        // точки подвеса рисуются здесь же — сама SceneCanvasPanel решает это по
        // mountType/riggingPointsCount экрана. Обёрнут в свой JScrollPane (Task
        // #7/v1.6, доработка после баг-репорта) — нужен для панорамирования, когда
        // включён детальный режим с масштабом (см. ниже), и позволяет холсту
        // растягиваться на всю высоту секции (с v3.0 холст больше ни с чем эту
        // высоту не делит, см. class-javadoc {@link #prerigLayered}) — тесно
        // фиксированных 220px было мало для точной расстановки отдельных кабинетов.
        prerigPreview.setCompact(true);
        prerigPreview.setPreferredSize(new Dimension(10, 220));
        prerigPreview.setBorder(BorderFactory.createLineBorder(Palette.BORDER));
        prerigPreview.setToolTipText(UiText.get("stageSetup", "canvas.moveTip"));
        // Клик по ферме/точкам над экраном на холсте — та же точка входа, что и
        // кнопка «Подвес…» выше; клик выбирает ещё и сам экран (см.
        // SceneCanvasPanel#rigLevelAt — отдельный экран сцены может быть не текущим),
        // иначе открытая панель молча относилась бы не к тому экрану.
        prerigPreview.setRigLevelListener(screen -> {
            model.selectScreen(screen);
            showInspector("rigging");
        });
        javax.swing.JScrollPane prerigScroll = new javax.swing.JScrollPane(prerigPreview);
        prerigScroll.getVerticalScrollBar().setUnitIncrement(16);
        prerigScroll.getHorizontalScrollBar().setUnitIncrement(16);
        prerigScroll.setPreferredSize(new Dimension(10, 260));

        // Task #7/v1.6: экран целиком можно перетаскивать мышью прямо в превью выше
        // (координаты X/Y обновляются автоматически) без переключения в этот режим —
        // он нужен только чтобы дотянуться до ОТДЕЛЬНЫХ кабинетов (в свёрнутом виде
        // виден только прямоугольник экрана целиком, кабинеты внутри не различить и
        // не кликнуть).
        javax.swing.JCheckBox showCabinetsCheck = new javax.swing.JCheckBox(
                UiText.get("stageSetup", "canvas.cabinetsTip"));
        showCabinetsCheck.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
        cabinetsCheck = showCabinetsCheck;

        // Баг-репорт: сдвинутый вручную (в режиме выше) кабинет уводит NovaLCT-экспорт
        // в Complex-раскладку (см. NovaLctScrWriter.isComplexExport), а руками попасть
        // перетаскиванием ровно обратно в 0,0 неудобно/ненадёжно — кнопка одним кликом
        // возвращает ВСЕ кабинеты текущего экрана на номинальную сетку (см.
        // AppModel.alignScreenCabinetsToGrid), после чего экспорт сам определит экран
        // снова как обычный (Standard), т.к. проверка (isUniformRectangularGrid) читает
        // те же offsetXMm/offsetYMm заново при каждом экспорте, ничего не кэширует.
        // Видна ТОЛЬКО при включённом чекбоксе выше (баг-репорт: кнопка вне режима
        // отдельных кабинетов не имеет смысла — двигать нечего — и раньше ломала
        // раскладку footer'а, см. ниже) — по умолчанию скрыта, т.к. чекбокс по
        // умолчанию выключен.
        alignCabinetsBtn.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
        alignCabinetsBtn.setVisible(false);
        alignCabinetsBtn.setToolTipText(UiText.get("stageSetup", "cabinet.alignTip"));
        alignCabinetsBtn.addActionListener(e -> {
            Screen scr = model.getCurrentScreen();
            if (scr == null) {
                return;
            }
            model.alignScreenCabinetsToGrid(scr);
            prerigPreview.revalidate();
            prerigPreview.repaint();
        });

        // v3.0: холст живёт в JLayeredPane — базовый слой (DEFAULT_LAYER, prerigScroll)
        // растягивается на весь размер через переопределённый doLayout (JLayeredPane
        // сам ничего не раскладывает), панель уровня добавляется поверх (PALETTE_LAYER)
        // с произвольными координатами (setBounds), не участвует в layout базового
        // слоя — см. showInspector/dockCurrentInspector/wireCardDrag ниже.
        prerigLayered = new javax.swing.JLayeredPane() {
            @Override
            public void doLayout() {
                synchronized (getTreeLock()) {
                    prerigScroll.setBounds(0, 0, getWidth(), getHeight());
                }
            }
        };
        prerigLayered.add(prerigScroll, javax.swing.JLayeredPane.DEFAULT_LAYER);

        dockZoneIndicator = new JPanel();
        dockZoneIndicator.setOpaque(true);
        dockZoneIndicator.setBackground(new java.awt.Color(Palette.ACCENT.getRed(), Palette.ACCENT.getGreen(),
                Palette.ACCENT.getBlue(), 70));
        dockZoneIndicator.setBorder(BorderFactory.createMatteBorder(0, 2, 0, 0, Palette.ACCENT));
        dockZoneIndicator.setVisible(false);
        prerigLayered.add(dockZoneIndicator, javax.swing.JLayeredPane.DEFAULT_LAYER + 1);

        // Ручка изменения размера плавающей карточки (баг-репорт 2026-09-15: "давай
        // добавим возможность растягивать его окошко") — отдельный компонент поверх
        // карточки (PALETTE_LAYER+1 — выше самой карточки), а не часть {@link
        // #wrapAsInspectorCard}: карточка одна на все три уровня по очереди
        // (screenCard/riggingCard/structureCard), ручка тоже одна, просто
        // перепозиционируется на угол ТЕКУЩЕЙ {@link #floatingCard} — см. {@link
        // #positionResizeGrip}. Резать только в плавающем режиме — в закреплённой
        // колонке ширина карточки берётся из {@link #dockPanel}, не нужно.
        resizeGrip = new JPanel() {
            @Override
            protected void paintComponent(java.awt.Graphics g) {
                super.paintComponent(g);
                g.setColor(Palette.MUTED);
                for (int i = 0; i < 3; i++) {
                    int off = i * 4;
                    g.drawLine(getWidth() - 2 - off, getHeight() - 2, getWidth() - 2, getHeight() - 2 - off);
                }
            }
        };
        resizeGrip.setOpaque(false);
        resizeGrip.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.SE_RESIZE_CURSOR));
        resizeGrip.setToolTipText(UiText.get("stageSetup", "panel.resize"));
        resizeGrip.setVisible(false);
        prerigLayered.add(resizeGrip, javax.swing.JLayeredPane.PALETTE_LAYER + 1);
        wireCardResize();

        dockPanel = new JPanel(new BorderLayout());
        dockPanel.setName("setupInspector");
        dockPanel.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, Palette.BORDER));

        prerigCanvasHost = new JPanel(new BorderLayout());
        prerigCanvasHost.add(prerigLayered, BorderLayout.CENTER);

        JPanel canvasArea = new JPanel(new BorderLayout());
        canvasArea.add(stats, BorderLayout.NORTH);
        prerigViews = new javax.swing.JTabbedPane();
        prerigViews.setName("prerigViews");
        prerigViews.addTab(UiText.get("prerig","view.2d"),prerigCanvasHost);
        prerigViews.addTab(UiText.get("prerig","view.3d"),new com.vjstb.ledscheme.ui.Prerig3DPanel(model));
        canvasArea.add(prerigViews, BorderLayout.CENTER);
        // BoxLayout (не FlowLayout) — каждый компонент на СВОЕЙ строке. FlowLayout
        // раньше ставил чекбокс и кнопку в один ряд, но при недостаточной ширине
        // панели переносил кнопку на вторую строку ТОЛЬКО визуально: FlowLayout#
        // getPreferredSize() всегда считает высоту как для ОДНОЙ строки (не умеет
        // предсказывать перенос заранее), поэтому BorderLayout.SOUTH выделял footer'у
        // высоту только одной строки, а перенесённая кнопка молча обрезалась родителем
        // — баг-репорт «кнопка не видна». BoxLayout вертикально суммирует preferred-
        // высоты детей честно, обрезания при любой ширине панели не будет.
        JPanel canvasFooter = UiKit.vbox();
        canvasFooter.add(UiKit.vgap(6));
        canvasFooter.add(showCabinetsCheck);
        canvasFooter.add(UiKit.vgap(4));
        canvasFooter.add(alignCabinetsBtn);
        JButton fitViewBtn = new JButton(UiText.get("stageSetup", "fit"));
        fitViewBtn.setToolTipText(UiText.get("stageSetup", "fit.tip"));
        fitViewBtn.addActionListener(e -> prerigPreview.fitView());
        canvasFooter.add(UiKit.vgap(4));
        canvasFooter.add(fitViewBtn);
        selectionEditor = new com.vjstb.ledscheme.ui.CabinetSelectionEditor(model, prerigPreview);
        prerigPreview.setSelectionEditor(selectionEditor);
        canvasFooter.add(UiKit.vgap(4));
        selectionToolbar = selectionEditor.modePanel();
        for (var component : selectionToolbar.getComponents()) {
            if (component instanceof javax.swing.JRadioButton mode) mode.addActionListener(e -> {
                if (!showCabinetsCheck.isSelected()) showCabinetsCheck.doClick(0);
            });
        }
        canvasFooter.add(selectionToolbar);
        canvasArea.add(canvasFooter, BorderLayout.SOUTH);
        prerigViews.addChangeListener(e -> canvasFooter.setVisible(prerigViews.getSelectedIndex()==0));

        showCabinetsCheck.addActionListener(e -> {
            boolean detail = showCabinetsCheck.isSelected();
            // fitToViewport=false в детальном режиме — иначе Ctrl+колесо (масштаб,
            // см. mouseWheelMoved) не работает вовсе, а именно масштаб и нужен для
            // точной расстановки отдельных кабинетов (баг-репорт: без масштаба
            // порог привязки к соседям физически недостижим мышью при мелком виде).
            prerigPreview.setDetailMode(detail, true, !detail);
            alignCabinetsBtn.setVisible(detail);
            selectionEditor.setActive(detail);
            canvasFooter.revalidate();
            canvasFooter.repaint();
            if (prerigSection != null) {
                UiKit.recapHeight(prerigSection);
            }
            canvasArea.revalidate();
            canvasArea.repaint();
            prerigPreview.revalidate();
            prerigPreview.repaint();
        });
        if (com.vjstb.ledscheme.ui.SetupVariant.onlySetup()) {
            // тестовая сборка варианта: сразу режим «Кабинеты по отдельности» — именно в нём работает выделение
            javax.swing.SwingUtilities.invokeLater(() -> {
                if (!showCabinetsCheck.isSelected()) {
                    showCabinetsCheck.doClick();
                }
            });
        }

        riggingFieldsPanel = UiKit.vbox();
        riggingFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "rigging.points"), pRiggingPoints));
        MathFields.enableExpressions(pRiggingPoints);
        riggingFieldsPanel.add(UiKit.vgap());
        riggingFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "rigging.notes"), pRiggingNotes));
        riggingFieldsPanel.add(UiKit.vgap());
        riggingFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "rigging.safetyFactor"), pRiggingSafetyFactor));
        riggingFieldsPanel.add(UiKit.vgap());
        pRiggingHoistType.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                java.awt.Component c = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value == null) {
                    setText(UiText.get("stageSetup", "manual.entry"));
                } else if (value instanceof com.vjstb.ledscheme.model.HoistType h) {
                    setText(UiText.get("stageSetup", "hoist.wllSummary", h.getName(), UiKit.fmt(h.getWllKg())));
                }
                return c;
            }
        });
        pRiggingHoistType.setToolTipText(UiText.get("stageSetup", "hoist.tip"));
        pRiggingHoistType.addActionListener(e -> {
            if (refreshing) return;
            pRiggingHoistCapacity.setEnabled(pRiggingHoistType.getSelectedItem() == null);
        });
        riggingFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "hoist.model"), pRiggingHoistType));
        riggingFieldsPanel.add(UiKit.vgap());
        pRiggingHoistCapacity.setToolTipText(UiText.get("stageSetup", "hoist.wllTip"));
        riggingFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "hoist.wll"), pRiggingHoistCapacity));
        riggingFieldsPanel.add(UiKit.vgap());

        calcRiggingBtn.setToolTipText(UiText.get("stageSetup", "rigging.mountTip"));
        calcRiggingBtn.addActionListener(e -> calculateRiggingPoints());
        riggingFieldsPanel.add(calcRiggingBtn);

        trussFieldsPanel = UiKit.vbox();
        pRiggingTrussProfile.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                java.awt.Component c = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value == null) {
                    setText(UiText.get("stageSetup", "none"));
                } else if (value instanceof com.vjstb.ledscheme.model.TrussProfile t) {
                    setText(UiText.get("stageSetup", "truss.lengthOptions", t.getName(), t.getAvailableLengthsM().size()));
                }
                return c;
            }
        });
        pRiggingTrussProfile.setToolTipText(UiText.get("stageSetup", "truss.typeTip"));
        trussFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "truss.type"), pRiggingTrussProfile));
        trussFieldsPanel.add(UiKit.vgap());
        pRiggingTrussLength.setToolTipText(UiText.get("stageSetup", "truss.lengthTip"));
        trussFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "truss.length"), pRiggingTrussLength));
        trussFieldsPanel.add(UiKit.vgap());
        pRiggingTrussSymmetric.setToolTipText(UiText.get("stageSetup", "truss.centerTip"));
        pRiggingTrussSymmetric.addActionListener(e ->
                pRiggingTrussManualOffset.setEnabled(!pRiggingTrussSymmetric.isSelected()));
        trussFieldsPanel.add(pRiggingTrussSymmetric);
        trussFieldsPanel.add(UiKit.vgap());
        pRiggingTrussManualOffset.setToolTipText(UiText.get("stageSetup", "truss.offsetTip"));
        trussFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "truss.offset"), pRiggingTrussManualOffset));
        trussFieldsPanel.add(UiKit.vgap());
        trussFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "truss.notes"), pRiggingTrussNotes));
        trussFieldsPanel.add(UiKit.vgap());
        calcTrussBtn.setToolTipText(UiText.get("stageSetup", "truss.calculateTip", calcRiggingBtn.getText()));
        calcTrussBtn.addActionListener(e -> calculateTruss());
        trussFieldsPanel.add(calcTrussBtn);
        trussFieldsPanel.add(UiKit.vgap());
        buildTrussSpecBtn.setToolTipText(UiText.get("stageSetup", "truss.specTip"));
        buildTrussSpecBtn.addActionListener(e -> buildTrussSpec());
        trussFieldsPanel.add(buildTrussSpecBtn);
        buildTrussSpecSceneBtn.setToolTipText(UiText.get("stageSetup", "truss.sceneTip"));
        buildTrussSpecSceneBtn.addActionListener(e -> buildTrussSpecForScene());
        trussFieldsPanel.add(buildTrussSpecSceneBtn);

        structureFieldsPanel = UiKit.vbox();
        pStructureTowerHeight.setToolTipText(UiText.get("stageSetup", "structure.heightTip"));
        structureFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "structure.height"), pStructureTowerHeight));
        structureFieldsPanel.add(UiKit.vgap());
        pStructureBaseExtension.setToolTipText(UiText.get("stageSetup", "structure.baseTip"));
        structureFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "structure.base"), pStructureBaseExtension));
        structureFieldsPanel.add(UiKit.vgap());
        pStructurePeremychkaInterval.setToolTipText(UiText.get("stageSetup", "structure.braceTip"));
        structureFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "structure.braceInterval"), pStructurePeremychkaInterval));
        structureFieldsPanel.add(UiKit.vgap());
        buildStructureCurveRows();

        setStructureFrameRenderer(pStructureFrameType);
        setStructureFrameRenderer(pStructureCupType);
        setStructureFrameRenderer(pStructureBallastType);
        structureFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "structure.frameType"), pStructureFrameType));
        structureFieldsPanel.add(UiKit.vgap());
        structureFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "structure.couplerType"), pStructureCupType));
        structureFieldsPanel.add(UiKit.vgap());
        structureFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "structure.ballastType"), pStructureBallastType));
        structureFieldsPanel.add(UiKit.vgap());
        pStructureBallastRatio.setToolTipText(UiText.get("stageSetup", "structure.ballastTip"));
        structureFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "structure.ballastFactor"), pStructureBallastRatio));
        structureFieldsPanel.add(UiKit.vgap());
        pStructureScreenElevation.setToolTipText(UiText.get("stageSetup", "structure.elevationTip"));
        structureFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "structure.elevation"), pStructureScreenElevation));
        structureFieldsPanel.add(UiKit.vgap());
        structureFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "structure.notes"), pStructureNotes));
        structureFieldsPanel.add(UiKit.vgap());

        calcStructureBtn.setToolTipText(UiText.get("stageSetup", "structure.calculateTip"));
        calcStructureBtn.addActionListener(e -> calculateStructure());
        structureFieldsPanel.add(calcStructureBtn);
        structureFieldsPanel.add(UiKit.vgap());

        buildStructureSpecBtn.setToolTipText(UiText.get("stageSetup", "structure.specTip"));
        buildStructureSpecBtn.addActionListener(e -> buildStructureSpec());
        structureFieldsPanel.add(buildStructureSpecBtn);
        structureFieldsPanel.add(UiKit.vgap());

        toggle3DBtn.setToolTipText(UiText.get("stageSetup", "structure.previewTip", calcStructureBtn.getText()));
        toggle3DBtn.addActionListener(e -> {
            if (structure3DDialog != null && structure3DDialog.isShowing()) {
                structure3DDialog.dispose();
                return;
            }
            structure3DDialog = new com.vjstb.ledscheme.ui.Structure3DDialog(topWindow(), model, settings,
                    screen -> showScreenParamsDialog(structure3DDialog, screen));
            // Сброс текста кнопки, если окно закрыли крестиком, а не этой же кнопкой --
            // иначе кнопка молча осталась бы говорить «Скрыть 3D» для уже закрытого окна.
            structure3DDialog.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowClosed(java.awt.event.WindowEvent e) {
                    toggle3DBtn.setText(UiText.get("stageSetup", "structure.show3d"));
                }
            });
            structure3DDialog.setVisible(true);
            toggle3DBtn.setText(UiText.get("stageSetup", "structure.hide3d"));
        });
        // Screen geometry is editable for every mount type, including manually positioned supports.
        canvasFooter.add(toggle3DBtn);
        groupSpecBtn.setToolTipText(UiText.get("stageSetup", "structure.groupTip"));
        groupSpecBtn.setVisible(false); // покажется, когда у выбранного экрана есть группа с конструктивом
        groupSpecBtn.addActionListener(e -> buildGroupStructureSpec());
        structureFieldsPanel.add(UiKit.vgap());
        structureFieldsPanel.add(groupSpecBtn);

        // Одна карточка "Подвес" на лебёдки+ферму вместе (не две отдельных) — см.
        // class-javadoc prerigLayered про баг-репорт 2026-09-14.
        JPanel riggingCombined = UiKit.vbox();
        riggingCombined.add(riggingFieldsPanel);
        riggingCombined.add(UiKit.vgap(14));
        riggingCombined.add(new JLabel(UiText.get("stageSetup", "truss")));
        riggingCombined.add(UiKit.vgap());
        riggingCombined.add(trussFieldsPanel);
        riggingCard = wrapAsInspectorCard(UiText.get("stageSetup", "rigging"), riggingCombined);
        structureCard = wrapAsInspectorCard(UiText.get("stageSetup", "structure"), structureFieldsPanel);
        floorCard = wrapAsInspectorCard(UiText.get("stageSetup", "floor.frame"), buildFloorFieldsPanel());
        buildScreenDefaultsCard();

        return (JPanel) UiKit.dynamicSection(UiText.get("stageSetup", "scene.preRig"), canvasArea);
    }

    private static final int DOCK_ZONE_PX = 64;

    /** Клиент-свойство {@link JPanel#putClientProperty} на карточке — ссылка на её
     *  собственную кнопку «Открепить» (см. {@link #wrapAsInspectorCard}), чтобы
     *  {@link #showInspector}/{@link #dockCurrentInspector}/{@link
     *  #undockCurrentInspector} могли переключать её видимость по текущему
     *  {@link #inspectorDocked} без отдельной Map&lt;JPanel,JButton&gt;. */
    private static final String UNDOCK_BTN_KEY = "undockBtn";

    /** Оборачивает уже построенную (см. {@link #buildPrerig}) панель полей в карточку
     *  с заголовком — перетаскиваемым (см. {@link #wireCardDrag}) для закрепления
     *  вправо, кнопкой «Открепить» (видна, только пока карточка ЗАКРЕПЛЕНА — см.
     *  {@link #UNDOCK_BTN_KEY}/{@link #undockCurrentInspector}, баг-репорт 2026-09-15:
     *  раньше единственным способом вернуть закреплённую панель в плавающий режим
     *  было закрыть её крестиком и открыть заново — что попутно СБРАСЫВАЛО признак
     *  "закреплено") и кнопкой закрытия «✕» (см. {@link #hideInspector} — та больше
     *  НЕ трогает {@link #inspectorDocked}, только прячет саму панель). Содержимое
     *  строится ОДИН раз, как и раньше, просто без постоянного места в layout —
     *  {@link #showInspector} только перевешивает готовую карточку между плавающим
     *  слоем ({@link #prerigLayered}) и закреплённой колонкой ({@link #dockPanel}). */
    private JPanel wrapAsInspectorCard(String title, JPanel content) {
        JPanel card = new JPanel(new BorderLayout());
        card.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.ROLE, UiText.codeOf(title));
        card.setBorder(BorderFactory.createLineBorder(Palette.BORDER));
        card.setBackground(Palette.PANEL);
        JPanel head = new JPanel(new BorderLayout());
        head.setBackground(Palette.PANEL);
        head.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Palette.BORDER),
                BorderFactory.createEmptyBorder(4, 8, 4, 4)));
        if (inspectorRule == null) {
            head.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.MOVE_CURSOR));
            head.setToolTipText(UiText.get("stageSetup", "panel.dockTip"));
        }
        JLabel titleLbl = new JLabel(title);
        titleLbl.setFont(titleLbl.getFont().deriveFont(java.awt.Font.BOLD));
        JButton undockBtn = new JButton(undockIcon());
        undockBtn.setMargin(new java.awt.Insets(0, 4, 0, 4));
        undockBtn.setToolTipText(UiText.get("stageSetup", "panel.undock"));
        undockBtn.setVisible(inspectorDocked);
        undockBtn.addActionListener(e -> undockCurrentInspector());
        card.putClientProperty(UNDOCK_BTN_KEY, undockBtn);
        JButton closeBtn = new JButton("✕");
        closeBtn.setMargin(new java.awt.Insets(0, 4, 0, 4));
        closeBtn.setToolTipText(UiText.get("stageSetup", "panel.close"));
        closeBtn.addActionListener(e -> hideInspector());
        JPanel headButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        headButtons.setOpaque(false);
        headButtons.add(undockBtn);
        headButtons.add(closeBtn);
        head.add(titleLbl, BorderLayout.WEST);
        if (inspectorRule == null) head.add(headButtons, BorderLayout.EAST);
        card.add(head, BorderLayout.NORTH);
        JScrollPane contentScroll = new JScrollPane(content);
        contentScroll.setBorder(null);
        contentScroll.getVerticalScrollBar().setUnitIncrement(16);
        card.add(contentScroll, BorderLayout.CENTER);
        wireCardDrag(head, card);
        return card;
    }

    /** Небольшая пиктограмма «открепить» — вертикальная планка (правый край, символ
     *  дока) со стрелкой, уходящей от неё влево (символ "отделяется и улетает в
     *  сторону"), по эскизу пользователя (баг-репорт 2026-09-15). Рисуется вручную
     *  (тот же приём, что и цветной квадратик {@link #pTagColor}), а не из
     *  библиотеки иконок — в проекте таковой нет. */
    private static javax.swing.Icon undockIcon() {
        return new javax.swing.Icon() {
            @Override
            public void paintIcon(java.awt.Component c, java.awt.Graphics g, int x, int y) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
                        java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(c.isEnabled() ? c.getForeground() : Palette.MUTED);
                int barX = x + 11;
                g2.drawLine(barX, y + 2, barX, y + 12);
                int tipX = x + 2;
                int midY = y + 7;
                g2.drawLine(barX - 1, midY, tipX, midY);
                g2.drawLine(tipX, midY, tipX + 5, midY - 4);
                g2.drawLine(tipX, midY, tipX + 5, midY + 4);
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return 16;
            }

            @Override
            public int getIconHeight() {
                return 16;
            }
        };
    }

    private static void setUndockButtonVisible(JPanel card, boolean visible) {
        if (card == null) {
            return;
        }
        Object btn = card.getClientProperty(UNDOCK_BTN_KEY);
        if (btn instanceof JButton b) {
            b.setVisible(visible);
        }
    }

    /** Окно «Параметры экрана» поверх любого этапа (v3.0, запрос 2026-11-12: править экран прямо из окна «3D-сцена»).
     *  Показывает ТУ ЖЕ готовую карточку {@link #screenCard}, что и инспектор Сетапа, — не копию: она на время
     *  переезжает в немодальное окно, а при следующем открытии инспектора в Сетапе ({@link #showFloating}/док)
     *  Swing сам забирает её обратно (карточка может быть только в одном контейнере). */
    private javax.swing.JDialog screenParamsDialog;

    private javax.swing.JDialog surfaceParamsDialog;
    private SurfaceInspectorPanel surfaceDialogPanel;

    /** Окно «Параметры поверхности» поверх любого этапа (запрос 2026-11-12: инспектор открывается прямо в окне «3D-сцена»,
     *  без перехода в Сетап). Свой экземпляр {@link SurfaceInspectorPanel}: он правит модель сам, поэтому копия не расходится
     *  с инспектором Сетапа. */
    public void showSurfaceParamsDialog(java.awt.Window owner, ProjectionSurface s) {
        if (surfaceParamsDialog == null) {
            surfaceDialogPanel = new SurfaceInspectorPanel(model, settings);
            surfaceParamsDialog = new javax.swing.JDialog(owner, UiText.get("stageSetup", "surface.settings"), java.awt.Dialog.ModalityType.MODELESS);
            surfaceParamsDialog.setDefaultCloseOperation(javax.swing.WindowConstants.HIDE_ON_CLOSE);
            surfaceParamsDialog.getContentPane().add(new javax.swing.JScrollPane(surfaceDialogPanel), BorderLayout.CENTER);
            surfaceParamsDialog.setSize(380, 720);
            surfaceParamsDialog.setLocationRelativeTo(owner);
        }
        surfaceDialogPanel.setSurface(s);
        surfaceParamsDialog.setTitle(UiText.get("stageSetup", "surface.title", s.getName()));
        surfaceParamsDialog.setVisible(true);
        surfaceParamsDialog.toFront();
    }

    public void showScreenParamsDialog(java.awt.Window owner, Screen screen) {
        if (screen != null) {
            model.selectScreen(screen);
        }
        hideInspector();
        setUndockButtonVisible(screenCard, false);
        if (screenParamsDialog == null) {
            screenParamsDialog = new javax.swing.JDialog(owner, UiText.get("stageSetup", "screen.properties"), java.awt.Dialog.ModalityType.MODELESS);
            screenParamsDialog.setDefaultCloseOperation(javax.swing.WindowConstants.HIDE_ON_CLOSE);
            screenParamsDialog.addComponentListener(new java.awt.event.ComponentAdapter() {
                    @Override public void componentHidden(java.awt.event.ComponentEvent e) { rebuild(); }
            });
            screenParamsDialog.setSize(360, 680);
            screenParamsDialog.setLocationRelativeTo(owner);
        }
        screenParamsDialog.getContentPane().removeAll();
        screenParamsDialog.getContentPane().add(screenCard, BorderLayout.CENTER);
        ((BorderLayout)screenCard.getLayout()).getLayoutComponent(BorderLayout.NORTH).setVisible(true);
        screenCard.setVisible(true);
        Screen cur = model.getCurrentScreen();
        screenParamsDialog.setTitle(UiText.get("stageSetup", "screen.title", (cur != null ? " — " + cur.getName() : "")));
        screenParamsDialog.revalidate();
        screenParamsDialog.setVisible(true);
        screenParamsDialog.toFront();
        inspectorLayers.refresh();
    }

    /** Перетаскивание за шапку карточки — свободное перемещение, пока карточка
     *  плавающая ({@link #floatingCard}); отпускание правее {@link #DOCK_ZONE_PX} от
     *  правого края холста переключает её в закреплённую колонку ({@link
     *  #dockCurrentInspector}). Закреплённая карточка этим слушателем не
     *  перетаскивается назад — обратное переключение (закреплено → плавающее) идёт
     *  отдельной кнопкой «Открепить» в шапке (см. {@link #wrapAsInspectorCard},
     *  {@link #undockCurrentInspector}), не перетаскиванием. */
    private void wireCardDrag(javax.swing.JComponent head, JPanel card) {
        java.awt.event.MouseAdapter drag = new java.awt.event.MouseAdapter() {
            int pressScreenX, pressScreenY, cardOrigX, cardOrigY;

            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                if (inspectorDocked || card != floatingCard) {
                    return;
                }
                pressScreenX = e.getXOnScreen();
                pressScreenY = e.getYOnScreen();
                cardOrigX = card.getX();
                cardOrigY = card.getY();
            }

            @Override
            public void mouseDragged(java.awt.event.MouseEvent e) {
                if (inspectorDocked || card != floatingCard) {
                    return;
                }
                int nx = cardOrigX + (e.getXOnScreen() - pressScreenX);
                int ny = Math.max(0, cardOrigY + (e.getYOnScreen() - pressScreenY));
                card.setLocation(nx, ny);
                positionResizeGrip();
                floatingCardBounds = card.getBounds();
                setDockZoneHighlighted(nx + card.getWidth() > prerigLayered.getWidth() - DOCK_ZONE_PX);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                setDockZoneHighlighted(false);
                if (inspectorDocked || card != floatingCard) {
                    return;
                }
                if (card.getX() + card.getWidth() > prerigLayered.getWidth() - DOCK_ZONE_PX) {
                    dockCurrentInspector();
                }
            }
        };
        head.addMouseListener(drag);
        head.addMouseMotionListener(drag);
    }

    /** Перетаскивание ручки {@link #resizeGrip} — меняет ширину/высоту ТЕКУЩЕЙ
     *  плавающей карточки ({@link #floatingCard}), зажатую между разумным минимумом
     *  и границами холста. Один слушатель на все три карточки — ручка не пересоздаётся
     *  под каждую, просто оперирует тем, что сейчас плавает. */
    private void wireCardResize() {
        java.awt.event.MouseAdapter resize = new java.awt.event.MouseAdapter() {
            int pressScreenX, pressScreenY, origW, origH;

            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                if (floatingCard == null) {
                    return;
                }
                pressScreenX = e.getXOnScreen();
                pressScreenY = e.getYOnScreen();
                origW = floatingCard.getWidth();
                origH = floatingCard.getHeight();
            }

            @Override
            public void mouseDragged(java.awt.event.MouseEvent e) {
                if (floatingCard == null) {
                    return;
                }
                int maxW = Math.max(220, prerigLayered.getWidth() - floatingCard.getX());
                int maxH = Math.max(140, prerigLayered.getHeight() - floatingCard.getY());
                int nw = Math.min(maxW, Math.max(220, origW + (e.getXOnScreen() - pressScreenX)));
                int nh = Math.min(maxH, Math.max(140, origH + (e.getYOnScreen() - pressScreenY)));
                floatingCard.setSize(nw, nh);
                positionResizeGrip();
                floatingCardBounds = floatingCard.getBounds();
            }
        };
        resizeGrip.addMouseListener(resize);
        resizeGrip.addMouseMotionListener(resize);
    }

    /** Ставит {@link #resizeGrip} на нижний правый угол {@link #floatingCard} —
     *  вызывать после любого показа/перемещения/ресайза плавающей карточки. Скрыта,
     *  пока ничего не плавает (закрыто или закреплено колонкой). */
    private void positionResizeGrip() {
        if (resizeGrip == null) {
            return;
        }
        if (floatingCard == null || inspectorDocked) {
            resizeGrip.setVisible(false);
            return;
        }
        resizeGrip.setBounds(floatingCard.getX() + floatingCard.getWidth() - 14,
                floatingCard.getY() + floatingCard.getHeight() - 14, 14, 14);
        prerigLayered.moveToFront(resizeGrip);
        resizeGrip.setVisible(true);
    }

    /** Небольшая подсветка правого края холста, пока перетаскиваемая карточка над
     *  зоной докинга ({@link #DOCK_ZONE_PX} от края) — по фидбэку, иначе непонятно
     *  без пробы отпустить, что карточка вообще закрепится. Полоса, не отдельное
     *  окно — просто ещё один компонент {@link #prerigLayered} на слое НИЖЕ
     *  плавающей карточки ({@code DEFAULT_LAYER+1} < {@code PALETTE_LAYER}), видима
     *  только пока действительно "горячо" (не всё время перетаскивания). */
    private void setDockZoneHighlighted(boolean hot) {
        if (dockZoneIndicator == null) {
            return;
        }
        if (hot) {
            dockZoneIndicator.setBounds(Math.max(0, prerigLayered.getWidth() - DOCK_ZONE_PX), 0,
                    DOCK_ZONE_PX, prerigLayered.getHeight());
        }
        dockZoneIndicator.setVisible(hot);
    }

    /** Manager navigation opens the existing calculator, preserving its model and undo path. */
    public void openManagerInspector(String mode) {
        if (!java.util.Set.of("screen", "rigging", "structure", "floor").contains(mode))
            throw new IllegalArgumentException(mode);
        String prerequisite = inspectorPrerequisite(mode);
        if (prerequisite != null) {
            JOptionPane.showMessageDialog(this, UiText.get("themeStudio", prerequisite));
            return;
        }
        showInspector(mode);
    }

    JPanel cardFor(String level) {
        if ("screen".equals(level)) {
            return screenCard;
        }
        if ("surface".equals(level)) {
            return surfaceCard;
        }
        if ("rigging".equals(level)) {
            return riggingCard;
        }
        if ("structure".equals(level)) {
            return structureCard;
        }
        if ("floor".equals(level)) {
            return floorCard;
        }
        if ("defaults".equals(level)) {
            return defaultsCard;
        }
        return null;
    }

    /** Открывает карточку уровня {@code level} ("hoist"/"truss"/"structure") — либо
     *  плавающей поверх холста (по умолчанию), либо, если пользователь уже закрепил
     *  панель вправо ({@link #inspectorDocked}), сразу в закреплённой колонке. Общая
     *  точка входа и для клика по уровню на холсте ({@link
     *  com.vjstb.ledscheme.ui.SceneCanvasPanel.RigLevelListener}), и для кнопок
     *  «Лебёдки…»/«Ферма…»/«Конструктив…» в шапке. */
    private void showInspector(String level) {
        if (inspectorLayers.owns(level)) {
            inspectorLayers.refresh();
            return;
        }
        JPanel card = cardFor(level);
        if (card == null) {
            return;
        }
        openInspectorLevel = level;
        if (inspectorRule != null) {
            dockPanel.removeAll();
            dockPanel.add(card);
            themeDocks.setDockAvailable("inspector", true);
            dockPanel.revalidate();
            dockPanel.repaint();
            return;
        }
        if (inspectorDocked) {
            setUndockButtonVisible(card, true);
            dockPanel.removeAll();
            dockPanel.add(card, BorderLayout.CENTER);
            // hideInspector() (смена контекста — другой экран/сцена/проект) уже могла
            // открепить dockPanel от prerigCanvasHost, не трогая сам флаг inspectorDocked
            // (см. его javadoc) — переприкрепляем, если нужно, вместо того чтобы полагаться
            // на то, что он всё ещё в дереве компонентов с прошлого раза.
            if (dockPanel.getParent() != prerigCanvasHost) {
                dockPanel.setPreferredSize(new Dimension(dockWidth, 10));
                prerigCanvasHost.add(dockPanel, BorderLayout.EAST);
                prerigCanvasHost.revalidate();
                prerigCanvasHost.repaint();
            }
            dockPanel.revalidate();
            dockPanel.repaint();
            return;
        }
        setUndockButtonVisible(card, false);
        showFloating(card);
    }

    /** Общий хвост «открыть карточку плавающей поверх холста» — используется и
     *  {@link #showInspector} (ветка "не закреплено"), и {@link
     *  #undockCurrentInspector} (после того как карточка уже убрана из {@link
     *  #dockPanel}). Одни и те же (x,y,ширина,высота) для ЛЮБОЙ карточки, не
     *  (16,16) заново на каждую новую — иначе переключение «Параметры экрана…» →
     *  «Конструктив…» выглядело как прыжок в угол (баг-репорт), хотя пользователь
     *  до этого уже передвинул/растянул предыдущую карточку. См. javadoc {@link
     *  #floatingCardBounds}. */
    private void showFloating(JPanel card) {
        if (floatingCard != null && floatingCard != card) {
            prerigLayered.remove(floatingCard);
        }
        floatingCard = card;
        if (card.getParent() != prerigLayered) {
            prerigLayered.add(card, javax.swing.JLayeredPane.PALETTE_LAYER);
        }
        java.awt.Rectangle b = floatingCardBounds;
        if (b == null) {
            int cw = 280;
            int ch = Math.max(160, Math.min(360, prerigLayered.getHeight() - 24));
            b = new java.awt.Rectangle(16, 16, cw, ch);
        }
        card.setBounds(b);
        floatingCardBounds = b;
        prerigLayered.moveToFront(card);
        positionResizeGrip();
        prerigLayered.revalidate();
        prerigLayered.repaint();
    }

    /** Прячет текущую панель уровня — и плавающую карточку, и закреплённую колонку,
     *  если она была раскрыта — НЕ трогая {@link #inspectorDocked}: при следующем
     *  {@link #showInspector} панель возвращается в том же виде (закреплённой или
     *  плавающей), в котором её оставил пользователь. Единственный обработчик кнопки
     *  закрытия «✕» ({@link #wrapAsInspectorCard}, баг-репорт 2026-09-15: раньше
     *  крестик заодно и открепление сбрасывал, теперь за переключение
     *  закреплено/плавающее целиком отвечают {@link #dockCurrentInspector}/{@link
     *  #undockCurrentInspector}, крестик — просто "закрыть, не трогая режим"), а
     *  также точка входа для автоматического скрытия при смене контекста (другой
     *  экран/сцена/проект, другой способ монтажа — {@link
     *  #applyMountTypeVisibility}). */
    private void hideInspector() {
        if (inspectorRule != null) {
            dockPanel.removeAll();
            themeDocks.setDockAvailable("inspector", false);
        } else if (dockPanel.getParent() != null) {
            dockPanel.removeAll();
            prerigCanvasHost.remove(dockPanel);
            prerigCanvasHost.revalidate();
            prerigCanvasHost.repaint();
        }
        if (floatingCard != null) {
            prerigLayered.remove(floatingCard);
            floatingCard = null;
            prerigLayered.revalidate();
            prerigLayered.repaint();
        }
        openInspectorLevel = null;
        positionResizeGrip();
    }

    /** Перетаскивание карточки к правому краю холста (см. {@link #wireCardDrag})
     *  закрепляет её колонкой вместо плавающего окна — переиспользует ТУ ЖЕ карточку
     *  (не строит копию), просто меняет родителя. Обратное действие — {@link
     *  #undockCurrentInspector}, кнопка «Открепить» в шапке ({@link
     *  #wrapAsInspectorCard}), перетаскиванием в эту сторону панель не двигается. */
    private void dockCurrentInspector() {
        if (openInspectorLevel == null) {
            return;
        }
        JPanel card = cardFor(openInspectorLevel);
        if (card == null) {
            return;
        }
        if (floatingCard == card) {
            floatingCardBounds = floatingCard.getBounds();
            prerigLayered.remove(floatingCard);
            floatingCard = null;
        }
        inspectorDocked = true;
        settings.setInspectorDocked(true);
        setUndockButtonVisible(card, true);
        dockPanel.removeAll();
        dockPanel.add(card, BorderLayout.CENTER);
        dockPanel.setPreferredSize(new Dimension(dockWidth, 10));
        prerigCanvasHost.add(dockPanel, BorderLayout.EAST);
        prerigCanvasHost.revalidate();
        prerigCanvasHost.repaint();
        prerigLayered.revalidate();
        prerigLayered.repaint();
        positionResizeGrip();
    }

    /** Кнопка «Открепить» в шапке карточки ({@link #wrapAsInspectorCard}) — обратное
     *  действие к {@link #dockCurrentInspector}: убирает открытую карточку из {@link
     *  #dockPanel} и показывает её плавающей поверх холста (через {@link
     *  #showFloating}), сбрасывает и персистит {@link #inspectorDocked}. Ничего не
     *  делает, если панель сейчас не закреплена — кнопка в этом случае скрыта (см.
     *  {@link #setUndockButtonVisible}), но защита на всякий случай (программный
     *  вызов/гонка событий). */
    private void undockCurrentInspector() {
        if (openInspectorLevel == null || !inspectorDocked) {
            return;
        }
        JPanel card = cardFor(openInspectorLevel);
        if (card == null) {
            return;
        }
        dockPanel.removeAll();
        prerigCanvasHost.remove(dockPanel);
        prerigCanvasHost.revalidate();
        prerigCanvasHost.repaint();
        inspectorDocked = false;
        settings.setInspectorDocked(false);
        setUndockButtonVisible(card, false);
        showFloating(card);
    }

    /** Показывает/скрывает быстрые кнопки уровней (rigging для RIGGED, конструктив
     *  для STRUCTURE, «Пол…» для FLOOR — с 2026-10-01, ни одной — для LAYER/{@code null}; {@link
     *  #screenParamsQuickBtn} не зависит от способа монтажа — включена/выключена
     *  просто по наличию выбранного экрана, {@code hasScreen}) и ПРЯЧЕТ (см. {@link
     *  #hideInspector()} — признак "закреплено" не трогаем) открытую панель уровня,
     *  если она перестала быть осмысленной — либо
     *  для нового способа монтажа (например, экран переключили с RIGGED на
     *  STRUCTURE при открытой «Ферма…»), либо потому что экран/сцена/проект вовсе
     *  сменились (карточка «Параметры экрана» при {@code hasScreen == false}). */
    private void applyMountTypeVisibility(com.vjstb.ledscheme.model.ScreenMountType mountType, boolean hasScreen) {
        boolean rigged = mountType == com.vjstb.ledscheme.model.ScreenMountType.RIGGED;
        boolean structure = mountType == com.vjstb.ledscheme.model.ScreenMountType.STRUCTURE;
        boolean floor = mountType == com.vjstb.ledscheme.model.ScreenMountType.FLOOR;
        if (riggingQuickBtn != null) {
            riggingQuickBtn.setVisible(rigged);
            structureQuickBtn.setVisible(structure && com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.STRUCTURE));
            floorQuickBtn.setVisible(floor && com.vjstb.ledscheme.service.Modules.isEnabled(com.vjstb.ledscheme.service.Modules.STRUCTURE));
        }
        if (screenParamsQuickBtn != null) {
            screenParamsQuickBtn.setEnabled(hasScreen);
        }
        if (openInspectorLevel != null) {
            boolean stillValid = (rigged && "rigging".equals(openInspectorLevel))
                    || (structure && "structure".equals(openInspectorLevel))
                    || (floor && "floor".equals(openInspectorLevel))
                    || (hasScreen && "screen".equals(openInspectorLevel))
                    // Проекционная плоскость — не экран (hasScreen для неё всегда false): её карточка валидна, пока
                    // плоскость выбрана в дереве.
                    || ("surface".equals(openInspectorLevel) && currentSurface() != null)
                    // Сценовый уровень — не зависит ни от способа монтажа, ни от того,
                    // выбран ли конкретный экран, только от того, что «Прериг сцены»
                    // вообще виден (это гарантирует hasScene выше по вызову doRebuild).
                    || "defaults".equals(openInspectorLevel);
            if (!stillValid) {
                hideInspector();
            }
        }
        if (prerigSection != null) {
            UiKit.recapHeight(prerigSection);
            prerigSection.revalidate();
            prerigSection.repaint();
        }
    }

    /** Пересчитывает точки подвеса выбранного экрана (количество — см.
     *  {@code ScreenLogic#suggestRiggingPoints}, нагрузку по каждой точке — см.
     *  {@link com.vjstb.ledscheme.service.RiggingCalc#compute}, читает всегда
     *  СВЕЖИЙ вес типов кабинетов — правка веса типа сразу отражается на
     *  следующем расчёте, ничего не кэшируется), обновляет их на схеме сцены
     *  (мини-превью прерига) и сохраняет ОТДЕЛЬНУЮ схему PNG в папку вывода
     *  проекта/сцены через {@link com.vjstb.ledscheme.ui.RiggingSchemaImageWriter}
     *  — сетка ЯЧЕЕК экрана (не общий вид сцены сверху, тот не показывал отдельные
     *  кабинеты/вырезы — баг-репорт «экспортируемая схема не информативна») с
     *  точками подвеса на верхней кромке и таблицей нагрузки по каждой точке снизу. */
    private void calculateRiggingPoints() {
        Screen scr = model.getCurrentScreen();
        if (scr == null) {
            return;
        }
        double safetyFactor = ((Number) pRiggingSafetyFactor.getValue()).doubleValue();
        Double hoistCapacity = parseHoistCapacity();
        String hoistTypeId = selectedHoistTypeId();
        // suggestRiggingPoints должен видеть ИМЕННО то, что выбрано на форме сейчас
        // (лебёдку/грузоподъёмность/ферму пользователь мог только что поменять и ещё не
        // сохранить) -- считаем на ЧЕРНОВОЙ копии экрана, не трогая сохранённый scr,
        // иначе первое нажатие «Рассчитать» после смены лебёдки использовало бы
        // старое значение (баг-репорт: «при перерасчёте количество лебёдок не меняется»).
        // Поля фермы (длина/отступ) добавлены сюда же (не только лебёдка) -- точки теперь
        // считаются от РЕАЛЬНОЙ фермы (см. RiggingCalc class-javadoc), поэтому кнопка должна
        // реагировать и на них, даже если пользователь ещё не нажимал «Рассчитать фермы».
        Screen preview = scr.copy();
        preview.setRiggingHoistCapacityKg(hoistCapacity);
        preview.setRiggingHoistTypeId(hoistTypeId);
        preview.setRiggingTrussLengthMm(parseTrussLengthOverride());
        preview.setRiggingTrussSymmetricOffset(pRiggingTrussSymmetric.isSelected());
        preview.setRiggingTrussManualLeftOffsetMm(parseTrussManualOffset());
        int suggested = com.vjstb.ledscheme.service.ScreenLogic.suggestRiggingPoints(
                preview, model.typeOf(scr), model.getWorkspace());
        model.updateScreenMount(scr, scr.getMountType(), suggested, scr.getRiggingNotes(), safetyFactor, hoistCapacity,
                hoistTypeId);
        pRiggingPoints.setValue(suggested);
        prerigPreview.revalidate();
        prerigPreview.repaint();

        // RiggingCalc.compute/PNG используют preview (не scr) -- точки подвеса должны
        // отражать ТЕКУЩИЕ (возможно ещё не сохранённые кнопкой «Рассчитать фермы») поля
        // фермы формы, а не то, что последний раз было персистировано в scr.
        com.vjstb.ledscheme.service.RiggingCalc.Result result = com.vjstb.ledscheme.service.RiggingCalc.compute(
                preview, model.typeOf(scr), model.getWorkspace(), suggested);
        com.vjstb.ledscheme.service.TrussCalc.Result trussGeom = com.vjstb.ledscheme.service.TrussCalc.compute(
                preview, model.typeOf(scr), model.getWorkspace());
        StringBuilder loadMsg = new StringBuilder();
        for(String warning:result.warnings())loadMsg.append(warning).append("\n\n");
        loadMsg.append(String.format(UiText.get("stageSetup", "rigging.result.points"), suggested));
        loadMsg.append(String.format(UiText.get("stageSetup", "rigging.result.truss"),
                trussGeom.targetLengthMm(), trussGeom.leftOffsetMm(), trussGeom.rightOffsetMm()));
        boolean trussWarn = trussGeom.shorterThanScreenWarning();
        if (trussWarn) {
            loadMsg.append(UiText.get("stageSetup", "rigging.result.shortTruss"));
        }
        loadMsg.append(String.format(UiText.get("stageSetup", "rigging.result.weight"),
                result.totalCabinetWeightKg(), (int) Math.round(com.vjstb.ledscheme.service.RiggingCalc.HARDWARE_ALLOWANCE * 100),
                result.totalWeightWithHardwareKg()));
        loadMsg.append(String.format(UiText.get("stageSetup", "rigging.result.wll"),
                result.requiredWllPerPointKg(), safetyFactor));
        boolean anyOver = false;
        for (com.vjstb.ledscheme.service.RiggingCalc.PointLoad p : result.points()) {
            loadMsg.append(String.format(UiText.get("stageSetup", "rigging.result.point"), p.index() + 1, p.loadKg(),
                    p.overCapacity() ? UiText.get("stageSetup", "rigging.result.overload") : ""));
            anyOver |= p.overCapacity();
        }

        try {
            boolean english = settings.getSettings().isEnglishExportNames();
            java.io.File sceneFolder = OutputPaths.defaultFolder(
                    model.getCurrentProject(), model.getCurrentScene(), settings);
            // Отдельная подпапка, а не флат в корень сцены -- баг-репорт: схема риггинга
            // оказывалась единственным файлом прямо в папке сцены, наравне с подпапками
            // "Сила"/"Сигнал"/"Маски"/"Транспорт" из пакета документации (см.
            // OutputStagePanel.generate()) вместо того, чтобы собираться так же, как они.
            java.io.File folder = new java.io.File(sceneFolder, OutputPaths.term(english, "Риггинг", "Rigging"));
            folder.mkdirs();
            java.io.File out = new java.io.File(folder,
                    "rigging_" + OutputPaths.name(scr.getName(), english) + ".png");
            java.awt.image.BufferedImage img = com.vjstb.ledscheme.ui.ExportRendering.run(settings,
                    () -> com.vjstb.ledscheme.ui.RiggingSchemaImageWriter.render(
                            scr, model.typeOf(scr), result, trussGeom));
            javax.imageio.ImageIO.write(img, "png", out);
            loadMsg.append(UiText.get("stageSetup", "rigging.saved")).append(out.getAbsolutePath());
            JOptionPane.showMessageDialog(this, loadMsg.toString(), UiText.get("stageSetup", "done"),
                    (anyOver || trussWarn) ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
        } catch (java.io.IOException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), UiText.get("stageSetup", "save.error"), JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Сохраняет параметры фермы формы ({@link AppModel#updateScreenTruss}) и показывает
     *  сводку (целевая длина/отступы/предупреждение о короткой ферме + комплект сегментов
     *  из библиотеки/крепёж на стыках — пальцы/шпильки/бобышки, см. {@code TrussCalc}) —
     *  по образцу
     *  {@link #calculateRiggingPoints()}. Точки подвеса НЕ пересчитываются автоматически
     *  этой кнопкой (они читают ферму напрямую из {@code Screen} при следующем нажатии «"
     *  + calcRiggingBtn.getText() + "») — тот же принцип разделения, что у {@link
     *  #calculateStructure()}/{@link #calculateRiggingPoints()} (два независимых расчёта,
     *  каждый сохраняется своей кнопкой). */
    private void calculateTruss() {
        Screen scr = model.getCurrentScreen();
        if (scr == null) {
            return;
        }
        String trussProfileId = selectedTrussProfileId();
        Double lengthOverride = parseTrussLengthOverride();
        boolean symmetric = pRiggingTrussSymmetric.isSelected();
        Double manualOffset = parseTrussManualOffset();
        model.updateScreenTruss(scr, trussProfileId, lengthOverride, symmetric, manualOffset,
                pRiggingTrussNotes.getText());
        prerigPreview.revalidate();
        prerigPreview.repaint();

        com.vjstb.ledscheme.service.TrussCalc.Result result = com.vjstb.ledscheme.service.TrussCalc.compute(
                scr, model.typeOf(scr), model.getWorkspace());
        boolean warn = result.shorterThanScreenWarning();
        StringBuilder msg = new StringBuilder();
        msg.append(String.format(UiText.get("stageSetup", "truss.result.length"), result.targetLengthMm()));
        msg.append(String.format(UiText.get("stageSetup", "truss.result.offsets"), result.leftOffsetMm(), result.rightOffsetMm()));
        if (warn) {
            msg.append(UiText.get("stageSetup", "rigging.result.shortTruss"));
        }
        if (result.profileMissing()) {
            msg.append(UiText.get("stageSetup", "truss.noType"));
        } else if (result.catalogEmpty()) {
            msg.append(UiText.get("stageSetup", "truss.noLengths"));
            warn = true;
        } else {
            msg.append(String.format(UiText.get("stageSetup", "truss.result.count"),
                    result.totalPieceCount(), result.jointCount()));
            for (com.vjstb.ledscheme.service.CableSpecCalc.Piece p : result.pieces()) {
                msg.append(String.format(UiText.get("stageSetup", "truss.result.segment"), p.lengthM(), p.count()));
            }
            msg.append(String.format(UiText.get("stageSetup", "truss.result.hardware"),
                    result.pinCount(), result.clipCount(), result.spigotCount()));
            msg.append(UiText.get("stageSetup", "truss.pointsAction"))
                    .append(calcRiggingBtn.getText()).append(UiText.get("stageSetup", "truss.pointsActionEnd"));
        }
        JOptionPane.showMessageDialog(this, msg.toString(), UiText.get("stageSetup", "truss"),
                warn ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
    }

    /** Ведомость материалов фермы по ТЕКУЩИМ сохранённым параметрам ({@code Screen}, не по
     *  форме, если она ещё не сохранена кнопкой «{@code Рассчитать фермы}») — тот же {@code
     *  TrussCalc.compute}, что и общая спецификация проекта на этапе «Вывод» считает для
     *  листа «Фермы»; кнопка здесь просто даёт свериться по текущему экрану сразу на месте,
     *  без выгрузки всего проекта — по образцу {@link #buildStructureSpec()}. */
    private void buildTrussSpec() {
        Screen scr = model.getCurrentScreen();
        if (scr == null) {
            return;
        }
        com.vjstb.ledscheme.service.TrussCalc.Result result = com.vjstb.ledscheme.service.TrussCalc.compute(
                scr, model.typeOf(scr), model.getWorkspace());
        StringBuilder msg = new StringBuilder();
        msg.append(UiText.get("stageSetup", "truss.screenSpec")).append(scr.getName()).append("»\n\n");
        msg.append(String.format(UiText.get("stageSetup", "truss.specDimensions"),
                result.targetLengthMm(), result.leftOffsetMm(), result.rightOffsetMm()));
        if (result.shorterThanScreenWarning()) {
            msg.append(UiText.get("stageSetup", "truss.warnLength"));
        }
        if (result.profileMissing()) {
            msg.append(UiText.get("stageSetup", "truss.specNoType"));
        } else if (result.catalogEmpty()) {
            msg.append(UiText.get("stageSetup", "truss.specNoLengths"));
        } else {
            msg.append(String.format(UiText.get("stageSetup", "truss.result.count"), result.totalPieceCount(), result.jointCount()));
            for (com.vjstb.ledscheme.service.CableSpecCalc.Piece p : result.pieces()) {
                msg.append(String.format(UiText.get("stageSetup", "truss.result.segment"), p.lengthM(), p.count()));
            }
            msg.append(String.format(UiText.get("stageSetup", "truss.specPins"),
                    result.pinCount(), result.clipCount()));
            msg.append(String.format(UiText.get("stageSetup", "truss.specSpigots"),
                    result.spigotCount()));
            msg.append(UiText.get("stageSetup", "truss.specOutput"));
        }
        msg.append(UiText.get("stageSetup", "truss.engineering"));
        JOptionPane.showMessageDialog(this, msg.toString(), UiText.get("stageSetup", "truss.specTitle"), JOptionPane.INFORMATION_MESSAGE);
    }

    /** Та же спецификация фермы, что {@link #buildTrussSpec()}, но по ВСЕМ экранам ТЕКУЩЕЙ
     *  сцены сразу, а не только по выбранному — читает {@code Screen} напрямую (текущие
     *  сохранённые параметры каждого экрана, форма влияет только на выбранный), пропускает
     *  экраны без {@code mountType == RIGGED} или без выбранного профиля фермы (тот же
     *  фильтр, что {@code OutputStagePanel#addTrussSheet} — единственный источник правды
     *  для листа «Фермы» на этапе «Вывод», здесь та же логика просто агрегирована по сцене
     *  и показана сразу на месте, без выгрузки всего проекта). Комплекты сегментов
     *  суммируются по длине, но СНАЧАЛА группируются по типу фермы (библиотечному профилю)
     *  — разные типы физически несовместимы (разные соединители/сечение), смешивать их в
     *  один плоский список по одной длине нельзя, даже если длины совпадают числом. */
    private void buildTrussSpecForScene() {
        Scene scene = model.getCurrentScene();
        if (scene == null) {
            return;
        }
        java.util.TreeMap<String, java.util.TreeMap<Double, Integer>> kitTotals = new java.util.TreeMap<>();
        int screensCounted = 0;
        int totalPins = 0;
        int totalClips = 0;
        int totalSpigots = 0;
        StringBuilder warnings = new StringBuilder();
        for (Screen scr : scene.getScreens()) {
            if (scr.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.RIGGED
                    || scr.getRiggingTrussProfileId() == null) {
                continue;
            }
            com.vjstb.ledscheme.service.TrussCalc.Result result = com.vjstb.ledscheme.service.TrussCalc.compute(
                    scr, model.typeOf(scr), model.getWorkspace());
            screensCounted++;
            if (result.shorterThanScreenWarning()) {
                warnings.append("  «").append(scr.getName()).append(UiText.get("stageSetup", "truss.shortSuffix"));
            }
            if (result.catalogEmpty()) {
                warnings.append("  «").append(scr.getName())
                        .append(UiText.get("stageSetup", "truss.missingLengthsSuffix"));
                continue;
            }
            totalPins += result.pinCount();
            totalClips += result.clipCount();
            totalSpigots += result.spigotCount();
            com.vjstb.ledscheme.model.TrussProfile profile =
                    model.getWorkspace().trussProfileById(scr.getRiggingTrussProfileId());
            String profileName = profile != null ? profile.getName() : UiText.get("stageSetup", "entry.deleted");
            java.util.TreeMap<Double, Integer> byLength =
                    kitTotals.computeIfAbsent(profileName, k -> new java.util.TreeMap<>());
            for (com.vjstb.ledscheme.service.CableSpecCalc.Piece p : result.pieces()) {
                byLength.merge(p.lengthM(), p.count(), Integer::sum);
            }
        }

        StringBuilder msg = new StringBuilder();
        msg.append(UiText.get("stageSetup", "truss.sceneSpec")).append(scene.getName()).append("»\n\n");
        if (screensCounted == 0) {
            msg.append(UiText.get("stageSetup", "truss.noScreens"));
            JOptionPane.showMessageDialog(this, msg.toString(), UiText.get("stageSetup", "truss.sceneSpecTitle"),
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        msg.append(String.format(UiText.get("stageSetup", "truss.screens"), screensCounted));
        if (kitTotals.isEmpty()) {
            msg.append(UiText.get("stageSetup", "truss.noSegmentSets"));
        } else {
            int totalPieces = kitTotals.values().stream()
                    .flatMap(m -> m.values().stream()).mapToInt(Integer::intValue).sum();
            msg.append(String.format(UiText.get("stageSetup", "truss.totalSegments"), totalPieces));
            msg.append(String.format(UiText.get("stageSetup", "truss.totalPins"),
                    totalPins, totalClips));
            msg.append(String.format(UiText.get("stageSetup", "truss.totalSpigots"),
                    totalSpigots));
            for (var typeEntry : kitTotals.entrySet()) {
                msg.append("  ").append(typeEntry.getKey()).append(":\n");
                for (var entry : typeEntry.getValue().entrySet()) {
                    msg.append(String.format(UiText.get("stageSetup", "truss.segmentDetail"), entry.getKey(), entry.getValue()));
                }
            }
        }
        if (warnings.length() > 0) {
            msg.append(UiText.get("stageSetup", "warning.heading")).append(warnings);
        }
        msg.append(UiText.get("stageSetup", "truss.sceneOutput"));
        msg.append(UiText.get("stageSetup", "truss.engineering"));
        JOptionPane.showMessageDialog(this, msg.toString(), UiText.get("stageSetup", "truss.sceneSpecTitle"),
                warnings.length() > 0 ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
    }

    /** {@code null} -- выбрано «Не выбрано» (см. {@link #pRiggingTrussProfile}), тогда BOM
     *  фермы не считается ({@code TrussCalc.Result#profileMissing()}). */
    private String selectedTrussProfileId() {
        Object sel = pRiggingTrussProfile.getSelectedItem();
        return sel instanceof com.vjstb.ledscheme.model.TrussProfile t ? t.getId() : null;
    }

    /** Пусто/некорректно/неположительно -- {@code null} (авто, см.
     *  Screen#getRiggingTrussLengthMm), тот же паттерн, что {@link #parseHoistCapacity()}. */
    private Double parseTrussLengthOverride() {
        String text = pRiggingTrussLength.getText();
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            double v = Double.parseDouble(text.trim().replace(',', '.'));
            return v > 0 ? v : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** Пусто/некорректно -- {@code null}. В отличие от {@link #parseTrussLengthOverride()}
     *  ОТРИЦАТЕЛЬНЫЕ значения допустимы (несимметричный ручной отступ может законно тянуть
     *  ферму вправо, см. TrussCalc#leftOffsetMm). */
    private Double parseTrussManualOffset() {
        String text = pRiggingTrussManualOffset.getText();
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Double.parseDouble(text.trim().replace(',', '.'));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** Пусто/некорректно — считаем, что грузоподъёмность лебёдки не указана (тот же
     *  паттерн, что у остальных опциональных числовых текстовых полей проекта). */
    private Double parseHoistCapacity() {
        String text = pRiggingHoistCapacity.getText();
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            double v = Double.parseDouble(text.trim().replace(',', '.'));
            return v > 0 ? v : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** {@code null} -- выбрано «Ввести вручную» (см. {@link #pRiggingHoistType}), тогда
     *  действует {@link #parseHoistCapacity()}. */
    private String selectedHoistTypeId() {
        Object sel = pRiggingHoistType.getSelectedItem();
        return sel instanceof com.vjstb.ledscheme.model.HoistType h ? h.getId() : null;
    }

    /** Пусто/некорректно -- 0 (экран на земле, см. Screen#getStructureScreenElevationMm). */
    private double parseScreenElevation() {
        String text = pStructureScreenElevation.getText();
        if (text == null || text.isBlank()) {
            return 0;
        }
        try {
            double v = Double.parseDouble(text.trim().replace(',', '.'));
            return Math.max(0, v);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private void setStructureFrameRenderer(JComboBox<com.vjstb.ledscheme.model.StructureFrameType> combo) {
        combo.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                java.awt.Component c = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value == null) {
                    setText(UiText.get("stageSetup", "none"));
                } else if (value instanceof com.vjstb.ledscheme.model.StructureFrameType t) {
                    setText(t.getName());
                }
                return c;
            }
        });
    }

    /** «Подходящий шаблон» библиотеки вместо «Не выбрано»/«Ввести вручную» — когда у
     *  экрана ЕЩЁ НЕТ сохранённого выбора ({@code selectId == null}), начальный выбор в
     *  комбобоксе — первая запись библиотеки по списку, а не пустой сентинел. Висячий/
     *  устаревший FK (запись удалена) НЕ подменяется этим — тот случай остаётся на
     *  сентинеле (пользователь увидит несовпадение и решит сам), см. вызывающие места. */
    private static <T> T pickDefault(List<T> candidates) {
        return candidates.isEmpty() ? null : candidates.get(0);
    }

    /** Заполняет комбобокс элементами библиотеки конструктива указанного вида (одна
     *  библиотека {@code StructureFrameType} на все 4 вида, см. class-javadoc модели) —
     *  {@code null} в начале списка означает «не выбрано». */
    private void populateStructureFrameCombo(JComboBox<com.vjstb.ledscheme.model.StructureFrameType> combo,
            com.vjstb.ledscheme.model.StructureFrameType.Kind kind, String selectId) {
        DefaultComboBoxModel<com.vjstb.ledscheme.model.StructureFrameType> m = new DefaultComboBoxModel<>();
        m.addElement(null);
        List<com.vjstb.ledscheme.model.StructureFrameType> candidates = model.getStructureFrameTypes().stream()
                .filter(t -> t.getKind() == kind).toList();
        com.vjstb.ledscheme.model.StructureFrameType toSelect = selectId == null ? pickDefault(candidates) : null;
        for (com.vjstb.ledscheme.model.StructureFrameType t : candidates) {
            m.addElement(t);
            if (selectId != null && selectId.equals(t.getId())) {
                toSelect = t;
            }
        }
        combo.setModel(m);
        combo.setSelectedItem(toSelect);
    }

    private static String structureFrameTypeId(JComboBox<com.vjstb.ledscheme.model.StructureFrameType> combo) {
        Object sel = combo.getSelectedItem();
        return sel instanceof com.vjstb.ledscheme.model.StructureFrameType t ? t.getId() : null;
    }

    // ---- изогнутые экраны / раздельные башни (запрос 2026-10-01) ----

    /** Строки «Форма экрана» / «Изгиб задан» / значение / «Зазор между башнями» / «Число
     *  башен» + подсказка с производными величинами и предупреждениями — в блоке «Наземный
     *  конструктив», сразу под выносом базы. Поля изгиба неактивны у прямого экрана, «Число
     *  башен» — пока башни не раздельные (прямой экран с зазором 0 строится стеной). */
    private void buildStructureCurveRows() {
        pStructureCurveType.setName("structureCurveType");
        pStructureCurveMode.setName("structureCurveMode");
        pStructureCurveValue.setName("structureCurveValue");
        pStructureTowerGap.setName("structureTowerGap");
        pStructureSeparateTowers.setName("structureSeparateTowers");
        structureCurveHint.setName("structureCurveHint");
        pStructureCurveType.setToolTipText(UiText.get("stageSetup", "curve.shapeTip"));
        pStructureCurveMode.setToolTipText(UiText.get("stageSetup", "curve.modeTip"));
        pStructureCurveValue.setToolTipText(UiText.get("stageSetup", "curve.valueTip"));
        pStructureTowerGap.setToolTipText(UiText.get("stageSetup", "curve.gapTip"));
        pStructureSeparateTowers.setToolTipText(UiText.get("stageSetup", "curve.towersTip"));
        structureFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "curve.shape"), pStructureCurveType));
        structureFieldsPanel.add(UiKit.vgap());
        structureFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "curve.mode"), pStructureCurveMode));
        structureFieldsPanel.add(UiKit.vgap());
        structureFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "curve.value"), pStructureCurveValue));
        structureFieldsPanel.add(UiKit.vgap());
        structureFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "curve.gap"), pStructureTowerGap));
        structureFieldsPanel.add(UiKit.vgap());
        structureFieldsPanel.add(UiKit.formRow(UiText.get("stageSetup", "curve.towers"), pStructureSeparateTowers));
        structureFieldsPanel.add(UiKit.vgap());
        structureCurveHint.setForeground(Palette.MUTED);
        structureCurveHint.setAlignmentX(Component.LEFT_ALIGNMENT);
        structureFieldsPanel.add(structureCurveHint);
        structureFieldsPanel.add(UiKit.vgap());

        pStructureCurveType.addActionListener(e -> updateStructureCurveUi());
        pStructureCurveMode.addActionListener(e -> {
            convertCurveValueToMode((String) pStructureCurveMode.getSelectedItem());
            updateStructureCurveUi();
        });
        pStructureCurveValue.addChangeListener(e -> updateStructureCurveUi());
        pStructureTowerGap.addChangeListener(e -> updateStructureCurveUi());
        pStructureSeparateTowers.addChangeListener(e -> updateStructureCurveUi());
        pStructureBaseExtension.addChangeListener(e -> updateStructureCurveUi());
        pStructureFrameType.addActionListener(e -> updateStructureCurveUi());
    }

    /** Ширина кабинета текущего экрана — для пересчёта угла ↔ радиуса. */
    private double currentCabinetWidthMm() {
        Screen scr = model.getCurrentScreen();
        CabinetType t = scr != null ? model.typeOf(scr) : null;
        return t != null && t.getWidthMm() > 0 ? t.getWidthMm() : 500;
    }

    /** Смена способа ввода изгиба: уже введённое число пересчитывается в новые единицы (радиус
     *  ↔ угол), а не теряется и не трактуется буквально в чужих единицах. */
    private void convertCurveValueToMode(String newMode) {
        if (newMode == null || newMode.equals(shownCurveMode)) {
            return;
        }
        double radius = structureCurveRadiusFromForm();
        shownCurveMode = newMode;
        setCurveValueForRadius(radius);
    }

    /** Показывает радиус {@code radiusMm} в текущем способе ввода. */
    private void setCurveValueForRadius(double radiusMm) {
        SpinnerNumberModel m = (SpinnerNumberModel) pStructureCurveValue.getModel();
        if (CURVE_BY_ANGLE.equals(shownCurveMode)) {
            double deg = com.vjstb.ledscheme.service.StructureCurveMath.cabinetAngleDeg(currentCabinetWidthMm(), radiusMm);
            m.setStepSize(0.5);
            m.setValue(Double.isNaN(deg) ? 5.0 : Math.max(0.1, Math.round(deg * 100) / 100.0));
        } else {
            m.setStepSize(500.0);
            m.setValue((double) Math.round(radiusMm));
        }
    }

    /** Радиус лицевой поверхности, мм, из формы (угол пересчитывается через ширину кабинета). */
    private double structureCurveRadiusFromForm() {
        double v = ((Number) pStructureCurveValue.getValue()).doubleValue();
        if (CURVE_BY_ANGLE.equals(shownCurveMode)) {
            double r = com.vjstb.ledscheme.service.StructureCurveMath.radiusFromCabinetAngle(currentCabinetWidthMm(), v);
            return Double.isNaN(r) ? Screen.DEFAULT_CURVE_RADIUS_MM : r;
        }
        return v > 0 ? v : Screen.DEFAULT_CURVE_RADIUS_MM;
    }

    private com.vjstb.ledscheme.model.ScreenCurveType selectedCurveType() {
        Object sel = pStructureCurveType.getSelectedItem();
        return sel instanceof com.vjstb.ledscheme.model.ScreenCurveType t ? t
                : com.vjstb.ledscheme.model.ScreenCurveType.FLAT;
    }

    /** Заполняет поля изгиба из экрана (при выборе экрана/ребилде). */
    private void populateStructureCurveFields(Screen scr) {
        pStructureCurveType.setSelectedItem(scr.getStructureCurveType());
        shownCurveMode = scr.isStructureCurveByAngle() ? CURVE_BY_ANGLE : CURVE_BY_RADIUS;
        pStructureCurveMode.setSelectedItem(shownCurveMode);
        setCurveValueForRadius(scr.getStructureCurveRadiusMm());
        pStructureTowerGap.setValue(scr.getStructureTowerGapMm());
        pStructureSeparateTowers.setValue(scr.getStructureSeparateTowerCount());
        updateGroupStructureUi(scr);
    }

    /** «Спецификация группы» видна, пока конструктив группы возможен для экрана {@code scr}. */
    private void updateGroupStructureUi(Screen scr) {
        boolean group = com.vjstb.ledscheme.service.StructureGroupCalc
                .viewScreens(model.getCurrentScene(), scr).size() > 1;
        groupSpecBtn.setVisible(group);
    }

    /** Сводная спецификация конструктива группы текущего экрана ({@link
     *  com.vjstb.ledscheme.service.StructureGroupCalc}). */
    private void buildGroupStructureSpec() {
        Screen scr = model.getCurrentScreen();
        if (scr == null) {
            return;
        }
        java.util.List<Screen> screens = com.vjstb.ledscheme.service.StructureGroupCalc
                .viewScreens(model.getCurrentScene(), scr);
        if (screens.size() < 2) {
            return;
        }
        com.vjstb.ledscheme.model.ScreenGroup group = model.getCurrentScene().groupOf(scr);
        com.vjstb.ledscheme.service.StructureGroupCalc.Result result =
                com.vjstb.ledscheme.service.StructureGroupCalc.compute(screens, model::typeOf, model.getWorkspace());
        boolean warn = !result.groupWarnings().isEmpty() || !result.total().curveWarnings().isEmpty();
        JOptionPane.showMessageDialog(this,
                com.vjstb.ledscheme.service.StructureGroupCalc.specText(group != null ? group.getName() : "", screens,
                        result), UiText.get("stageSetup", "structure.groupSpec"),
                warn ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
    }

    /** Активность полей и текст подсказки: производные величины изгиба (радиус, угол между
     *  кабинетами, угол дуги, хорда, стрела прогиба), число/ширина/зазор башен и
     *  предупреждения {@link com.vjstb.ledscheme.service.StructureCurveMath#analyze} — по ТЕКУЩИМ
     *  значениям формы (ещё не сохранённым), на черновой копии экрана. */
    private void updateStructureCurveUi() {
        com.vjstb.ledscheme.model.ScreenCurveType curveType = selectedCurveType();
        double gap = ((Number) pStructureTowerGap.getValue()).doubleValue();
        boolean separate = com.vjstb.ledscheme.service.StructureCurveMath.separateTowers(curveType, gap);
        pStructureCurveMode.setEnabled(curveType.isCurved());
        pStructureCurveValue.setEnabled(curveType.isCurved());
        pStructureSeparateTowers.setEnabled(separate);
        structureCurveHint.setText(structureCurveHintText());
    }

    /** Текст подсказки (HTML) — вынесен отдельно, чтобы его можно было проверить в тесте. */
    String structureCurveHintText() {
        Screen scr = model.getCurrentScreen();
        com.vjstb.ledscheme.model.ScreenCurveType curveType = selectedCurveType();
        double rawGap = ((Number) pStructureTowerGap.getValue()).doubleValue();
        if (scr == null) {
            return "";
        }
        if (!com.vjstb.ledscheme.service.StructureCurveMath.separateTowers(curveType, rawGap)) {
            return UiText.get("stageSetup", "curve.straightInfo");
        }
        CabinetType type = model.typeOf(scr);
        Screen preview = scr.copy();
        preview.setStructureCurveType(curveType);
        preview.setStructureCurveRadiusMm(structureCurveRadiusFromForm());
        double gap = com.vjstb.ledscheme.service.StructureCurveMath.effectiveGapMm(curveType, rawGap);
        preview.setStructureTowerGapMm(gap);
        preview.setStructureSeparateTowerCount(((Number) pStructureSeparateTowers.getValue()).intValue());
        preview.setStructureBaseExtensionMm(((Number) pStructureBaseExtension.getValue()).doubleValue());
        preview.setStructureFrameTypeId(structureFrameTypeId(pStructureFrameType));
        com.vjstb.ledscheme.model.StructureFrameType frameType = model.getWorkspace()
                .structureFrameTypeById(preview.getStructureFrameTypeId());
        double frameH = frameType != null && frameType.getHeightMm() != null && frameType.getHeightMm() > 0
                ? frameType.getHeightMm() : 950.0;
        preview.setStructureBackRowSegments(com.vjstb.ledscheme.service.StructureCalc.suggestBackRowSegments(frameH));
        preview.setStructureExtendedBaseSections(0);
        preview.setStructureTowerCount(0);
        preview.setStructureFrameCells(new ArrayList<>());
        preview.setStructurePeremychkaCells(new ArrayList<>());
        preview.setStructureBaseFrameCells(new ArrayList<>());
        com.vjstb.ledscheme.service.StructureCurveMath.Report report = com.vjstb.ledscheme.service.StructureCurveMath
                .analyze(com.vjstb.ledscheme.service.StructureCurveMath.setupOf(preview, type, model.getWorkspace()));
        com.vjstb.ledscheme.service.StructureCurveMath.Curve c = report.setup().curve();
        com.vjstb.ledscheme.service.StructureCurveMath.TowerSpec t = report.setup().tower();
        StringBuilder sb = new StringBuilder("<html><body style='margin:0'><div style='width:200px'>");
        if (c.curved()) {
            sb.append(String.format(UiText.get("stageSetup", "curve.dimensions"), c.radiusMm(), Math.toDegrees(c.cabinetAngleRad()),
                    Math.toDegrees(c.arcAngleRad()), c.chordMm(), c.sagittaMm()));
        }
        int userCount = ((Number) pStructureSeparateTowers.getValue()).intValue();
        sb.append(String.format(UiText.get("stageSetup", "curve.towerSummary"),
                report.setup().towerCount(), userCount > 0 ? "" : UiText.get("stageSetup", "auto.suffix"), t.outerWidthMm(), t.depthMm(), gap));
        if (rawGap < gap) {
            sb.append(String.format(UiText.get("stageSetup", "curve.belowMinimum"), rawGap));
        }
        sb.append('.');
        for (String w : report.warnings()) {
            sb.append("<br><b>⚠</b> ").append(w);
        }
        return sb.append("</div></html>").toString();
    }

    /** Пересчитывает количество железа наземного конструктива (см. {@code StructureCalc})
     *  для выбранного экрана: башни/сегменты рамы/уровни перемычек/секции выноса
     *  вычисляются ПОЛНОСТЬЮ формулами-подсказками (см. {@code StructureCalc.suggestXxx})
     *  на ЧЕРНОВОЙ копии экрана, тем же приёмом, что и {@link #calculateRiggingPoints()} для
     *  лебёдки -- пользователь их больше не подкручивает числом (баг-репорт: "убирай эти
     *  параметры, они только мешают и не помогают" — номинальные спиннеры Round'ов 8-11
     *  убраны из UI целиком), только КЛИКАМИ в 3D-превью после того, как эта кнопка
     *  построит стартовую сетку. Сохраняет через {@link AppModel#updateScreenStructure} и
     *  показывает короткое подтверждение + предупреждения о превышении безопасной/
     *  экранной высоты (сама ведомость материалов — отдельно, {@link #buildStructureSpec()},
     *  по РЕАЛЬНО расставленным в 3D деталям, не по этим стартовым числам). */
    private void calculateStructure() {
        Screen scr = model.getCurrentScreen();
        if (scr == null) {
            return;
        }
        double towerHeight = ((Number) pStructureTowerHeight.getValue()).doubleValue();
        double baseExtensionMm = ((Number) pStructureBaseExtension.getValue()).doubleValue();
        double ballastRatio = ((Number) pStructureBallastRatio.getValue()).doubleValue();
        double screenElevation = parseScreenElevation();
        String frameTypeId = structureFrameTypeId(pStructureFrameType);
        String cupTypeId = structureFrameTypeId(pStructureCupType);
        String ballastTypeId = structureFrameTypeId(pStructureBallastType);
        CabinetType screenType = model.typeOf(scr);

        int towers = com.vjstb.ledscheme.service.StructureCalc.suggestTowerCount(scr, screenType);
        com.vjstb.ledscheme.model.StructureFrameType frameType =
                (com.vjstb.ledscheme.model.StructureFrameType) pStructureFrameType.getSelectedItem();
        Screen preview = scr.copy();
        preview.setStructureTowerHeightMm(towerHeight);
        int vertical = com.vjstb.ledscheme.service.StructureCalc.suggestVerticalFramesPerTower(preview, frameType);
        double frameHeightMm = frameType != null && frameType.getHeightMm() != null && frameType.getHeightMm() > 0
                ? frameType.getHeightMm() : 950.0;
        int backRowSegments = com.vjstb.ledscheme.service.StructureCalc.suggestBackRowSegments(frameHeightMm);
        // Уровни перемычек ограничены ФИЗИЧЕСКОЙ высотой заднего ряда (Round 5) -- перемычка
        // крепится к его перекладине, выше короткого заднего ряда крепить не к чему.
        double backRowHeightMm = backRowSegments * frameHeightMm;
        // Уровни авто-перемычек — по высоте башни и интервалу из формы; каждый ряд сам ограничен высотой своей
        // стопки (StructureCupMath#autoRungs), поэтому задний ряд короче переднего не «висит» в воздухе.
        double peremychkaIntervalMm = ((Number) pStructurePeremychkaInterval.getValue()).doubleValue();
        int peremychkaLevels = com.vjstb.ledscheme.service.StructureCalc
                .suggestPeremychkaLevelsByInterval(towerHeight, peremychkaIntervalMm);
        double screenHeightMm = screenType != null ? scr.getRows() * screenType.getHeightMm() : 0;

        // Изогнутый экран / раздельные башни (2026-10-01): зазор меньше минимума поднимается до
        // 500 мм прямо в поле (у прямого экрана 0 остаётся 0 -- это стена), чтобы сохранённое
        // значение совпадало с тем, по которому реально строятся башни.
        com.vjstb.ledscheme.model.ScreenCurveType curveType = selectedCurveType();
        double rawGap = ((Number) pStructureTowerGap.getValue()).doubleValue();
        double towerGap = com.vjstb.ledscheme.service.StructureCurveMath.effectiveGapMm(curveType, rawGap);
        if (towerGap != rawGap) {
            pStructureTowerGap.setValue(towerGap);
        }
        model.updateScreenStructure(scr, towerHeight, towers, vertical,
                backRowSegments, peremychkaLevels, baseExtensionMm, ballastRatio, frameTypeId,
                cupTypeId, ballastTypeId, screenElevation, pStructureNotes.getText(), curveType,
                structureCurveRadiusFromForm(), CURVE_BY_ANGLE.equals(shownCurveMode), towerGap,
                ((Number) pStructureSeparateTowers.getValue()).intValue(), peremychkaIntervalMm);
        boolean separate = com.vjstb.ledscheme.service.StructureCurveMath.separateTowers(scr);
        if (separate) {
            towers = scr.getStructureTowerCount();
        }
        // 3D-окно не подписано на модель (см. Structure3DPanel#refresh() javadoc) -- если оно
        // уже открыто, без этого явного вызова пересчёт не отразился бы в картинке, пока
        // пользователь не закроет и не откроет окно заново (баг-репорт).
        if (structure3DDialog != null && structure3DDialog.isShowing()) {
            structure3DDialog.refresh();
        }

        com.vjstb.ledscheme.service.StructureCalc.Result result =
                com.vjstb.ledscheme.service.StructureCalc.compute(scr, screenType, model.getWorkspace());
        boolean warnSafe = result.exceedsSafeHeightWarning();
        boolean warnScreen = result.exceedsScreenHeightWarning();

        StringBuilder msg = new StringBuilder();
        // Round 25: показываем ИТОГОВУЮ глубину базы (целые модули, не меньше глубины башни),
        // а не только введённое число -- иначе "ввёл 500, а построено 1000" выглядит как сбой.
        int baseSections = com.vjstb.ledscheme.service.StructureCalc.CORE_BASE_SECTION_COUNT
                + scr.getStructureExtendedBaseSections();
        String towersText = separate
                ? String.format(UiText.get("stageSetup", "structure.separateTowers"), towers / 2, towers,
                        towerGap, curveType.toString().toLowerCase(UiText.locale()))
                : UiText.get("stageSetup", "structure.towerCount", towers);
        msg.append(String.format(UiText.get("stageSetup", "structure.initialSummary"), towersText,
                vertical, backRowSegments, peremychkaLevels, baseExtensionMm, baseSections,
                baseSections * (frameType != null && frameType.getWidthMm() != null && frameType.getWidthMm() > 0
                        ? frameType.getWidthMm() : com.vjstb.ledscheme.service.StructureCalc.DEFAULT_FRAME_WIDTH_MM)));
        msg.append(UiText.get("stageSetup", "structure.editResult", buildStructureSpecBtn.getText()));
        if (warnSafe) {
            msg.append(String.format(UiText.get("stageSetup", "structure.heightLimit"),
                    result.totalTowerHeightMm(), com.vjstb.ledscheme.service.StructureCalc.MAX_SAFE_TOWER_HEIGHT_MM));
        }
        if (warnScreen) {
            msg.append(String.format(UiText.get("stageSetup", "structure.heightWarning"), result.totalTowerHeightMm(), screenHeightMm));
        }
        for (String w : result.curveWarnings()) {
            msg.append(String.format(UiText.get("stageSetup", "structure.warning"), w));
        }
        boolean warnCurve = !result.curveWarnings().isEmpty();
        JOptionPane.showMessageDialog(this, msg.toString(), UiText.get("stageSetup", "structure.initialReady"),
                (warnSafe || warnScreen || warnCurve) ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
    }

    /** Ведомость материалов конструктива по РЕАЛЬНО расставленным в 3D деталям (не по
     *  стартовым числам {@link #calculateStructure()}) — тот же {@code StructureCalc.compute},
     *  что и общая спецификация проекта на этапе «Вывод» (см. {@code OutputStagePanel
     *  #addStructureSheet}) считает для листа «Конструктив»; кнопка здесь просто даёт
     *  свериться по текущему экрану сразу на месте, без выгрузки всего проекта. */
    private void buildStructureSpec() {
        Screen scr = model.getCurrentScreen();
        if (scr == null) {
            return;
        }
        CabinetType screenType = model.typeOf(scr);
        com.vjstb.ledscheme.service.StructureCalc.Result result =
                com.vjstb.ledscheme.service.StructureCalc.compute(scr, screenType, model.getWorkspace());

        // По прямому указанию пользователя (2026-08-20): спецификация выдаёт ОДНО общее число
        // рам (вертикальные + перемычки + секции базы — физически один и тот же каталожный
        // тип, см. StructureCalc.Result#totalFrameCount javadoc), не три отдельные строки,
        // порядок — рамы/стаканы/болты/отгрузы.
        StringBuilder msg = new StringBuilder();
        msg.append(UiText.get("stageSetup", "structure.screenSpec")).append(scr.getName()).append("»\n\n");
        msg.append(String.format(UiText.get("stageSetup", "structure.frameCounts"),
                result.totalFrameCount(), result.verticalFrameCount(), result.peremychkaCount(),
                result.baseFrameCount()));
        msg.append(String.format(UiText.get("stageSetup", "structure.couplers"), result.cupCount()));
        msg.append(String.format(UiText.get("stageSetup", "structure.bolts"), result.boltCount()));
        int tieContacts = com.vjstb.ledscheme.service.StructureLayoutMath.tieContacts(java.util.List.of(scr),
                model::typeOf, model.getWorkspace());
        if (tieContacts > 0) {
            msg.append(String.format(UiText.get("stageSetup", "structure.ties"),
                    com.vjstb.ledscheme.service.StructureLayoutMath.tieCount(java.util.List.of(scr), model::typeOf,
                            model.getWorkspace()), tieContacts));
        }
        if (result.requiredBallastKg() > 0) {
            msg.append(String.format(UiText.get("stageSetup", "structure.ballastCount"),
                    result.ballastContainerCount(), result.requiredBallastKg()));
        }
        for (String w : result.curveWarnings()) {
            msg.append(UiText.get("stageSetup", "warning.prefix")).append(w).append('\n');
        }
        msg.append(UiText.get("stageSetup", "structure.specOutput"));
        msg.append(UiText.get("stageSetup", "structure.engineering"));
        JOptionPane.showMessageDialog(this, msg.toString(), UiText.get("stageSetup", "structure.specTitle"),
                JOptionPane.INFORMATION_MESSAGE);
    }

    // ---- напольный каркас ----

    /** Содержимое карточки «Напольный каркас» ({@link #floorCard}, кнопка {@link
     *  #floorQuickBtn}, видна только при {@code mountType == FLOOR}) — по образцу блока
     *  «Конструктив», но без стартовой сетки: расстановка рам генерируется из формы экрана
     *  ({@code FloorCalc}). С 2026-10-01 рамы ещё и хранятся списком ({@code
     *  Screen#floorFrameCells}) — «Показать план» открывает окно с переключателем «2D схема» /
     *  «3D редактор», где рамы прячутся/добавляются кликом (см. {@code ui.FloorPlanViewPanel}),
     *  а «Рассчитать пол» сохраняет список с merge ручных правок. */
    private JPanel buildFloorFieldsPanel() {
        JPanel p = UiKit.vbox();
        setStructureFrameRenderer(pFloorFrameType);
        setStructureFrameRenderer(pFloorCupType);
        pFloorFrameType.setToolTipText(UiText.get("stageSetup", "floor.frameTip"));
        p.add(UiKit.formRow(UiText.get("stageSetup", "floor.frameType"), pFloorFrameType));
        p.add(UiKit.vgap());
        pFloorCupType.setToolTipText(UiText.get("stageSetup", "floor.couplerTip"));
        p.add(UiKit.formRow(UiText.get("stageSetup", "floor.couplerType"), pFloorCupType));
        p.add(UiKit.vgap());
        pFloorTeeth.setToolTipText(UiText.get("stageSetup", "floor.clipsTip"));
        p.add(UiKit.formRow(UiText.get("stageSetup", "floor.clips"), pFloorTeeth));
        p.add(UiKit.vgap());
        calcFloorBtn.setToolTipText(UiText.get("stageSetup", "floor.calculateTip"));
        calcFloorBtn.addActionListener(e -> calculateFloor());
        p.add(calcFloorBtn);
        p.add(UiKit.vgap());
        showFloorPlanBtn.setToolTipText(UiText.get("stageSetup", "floor.planTip"));
        showFloorPlanBtn.addActionListener(e -> showFloorPlan());
        p.add(showFloorPlanBtn);
        return p;
    }

    /** «Рассчитать пол»: сохраняет параметры через {@link AppModel#updateScreenFloor} (одна
     *  запись отмены) и показывает сводку с кнопкой «Показать план». */
    private void calculateFloor() {
        Screen scr = model.getCurrentScreen();
        if (scr == null) {
            return;
        }
        model.updateScreenFloor(scr, structureFrameTypeId(pFloorFrameType), structureFrameTypeId(pFloorCupType),
                ((Number) pFloorTeeth.getValue()).intValue());
        CabinetType type = model.typeOf(scr);
        com.vjstb.ledscheme.service.FloorCalc.Result result =
                com.vjstb.ledscheme.service.FloorCalc.compute(scr, type, model.getWorkspace());
        Object[] options = {UiText.get("stageSetup", "floor.plan"), UiText.get("stageSetup", "close")};
        int choice = JOptionPane.showOptionDialog(this,
                com.vjstb.ledscheme.ui.FloorPlanDialog.summaryText(scr.getName(), result), UiText.get("stageSetup", "floor.title"),
                JOptionPane.DEFAULT_OPTION,
                result.warnings().isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE,
                null, options, options[0]);
        if (choice == 0) {
            openFloorPlanDialog(scr);
        }
    }

    /** План по текущему СОХРАНЁННОМУ состоянию экрана (без пересохранения полей карточки). */
    private void showFloorPlan() {
        Screen scr = model.getCurrentScreen();
        if (scr == null) {
            return;
        }
        openFloorPlanDialog(scr);
    }

    /** Одно окно плана на экран: уже открытое для этого же экрана — пересчитывается и
     *  выводится наверх, а не плодится второе (с 2026-10-01 окно — ещё и 3D-редактор рам, два
     *  редактора одного пола только путали бы). Окно само подписано на модель и обновляется
     *  после правок/отмены. */
    private void openFloorPlanDialog(Screen scr) {
        if (floorPlanDialog != null && floorPlanDialog.isDisplayable() && floorPlanDialog.getScreen() == scr) {
            floorPlanDialog.refresh();
            floorPlanDialog.toFront();
            return;
        }
        if (floorPlanDialog != null) {
            floorPlanDialog.dispose();
        }
        floorPlanDialog = new com.vjstb.ledscheme.ui.FloorPlanDialog(topWindow(), model, scr, settings);
        floorPlanDialog.setVisible(true);
    }

    // ---- параметры экрана ----

    /** Строит содержимое инспекторной карточки «Параметры экрана» и сохраняет её в
     *  {@link #screenCard} — тот же механизм карточек, что {@link #riggingCard}/
     *  {@link #structureCard} (см. {@link #wrapAsInspectorCard}), открывается кнопкой
     *  {@link #screenParamsQuickBtn} (см. {@link #buildPrerig}). Вызывается из
     *  конструктора ДО {@link #buildPrerig} — {@link #prerigLayered}/{@link #dockPanel}
     *  на момент вызова ещё не построены, но это не проблема: карточка лишь
     *  оборачивается здесь, а на {@link #prerigLayered}/{@link #dockPanel} она
     *  ссылается только изнутри колбэков (закрытие/перетаскивание), выполняющихся уже
     *  после того, как конструктор полностью отработает. */
    private void buildScreenParams() {
        JPanel body = UiKit.vbox();
        pType.setRenderer(new CabinetTypeRenderer());
        // formRow — подпись сверху, поле снизу, на всю доступную ширину секции —
        // вместо GridLayout(0,2), который заставлял обе колонки быть шириной самого
        // широкого элемента сетки (в т.ч. длинных подписей) и просто обрезал их,
        // не умея сжиматься в узком окне.
        body.add(UiKit.formRow(UiText.get("stageSetup", "name"), pName));
        body.add(UiKit.vgap());
        body.add(UiKit.formRow(UiText.get("stageSetup", "cabinet"), pType));
        body.add(UiKit.vgap());
        body.add(UiKit.formRow(UiText.get("stageSetup", "columns"), pCols));
        MathFields.enableExpressions(pCols);
        body.add(UiKit.vgap());
        body.add(UiKit.formRow(UiText.get("stageSetup", "rows"), pRows));
        MathFields.enableExpressions(pRows);

        body.add(UiKit.vgap(10));
        body.add(com.vjstb.ledscheme.ui.ParameterSources.tag(UiKit.formRow(UiText.get("stageSetup", "x"), pX), "screen.x"));
        body.add(UiKit.vgap());
        body.add(com.vjstb.ledscheme.ui.ParameterSources.tag(UiKit.formRow(UiText.get("stageSetup", "y"), pY), "screen.y"));

        body.add(UiKit.vgap(10));
        body.add(UiKit.formRow(UiText.get("stageSetup", "mount"), pMountType));
        // Точки подвеса/заметки и авторасчёт переехали в прериг сцены (там же, где
        // сводка по весу и мини-превью раскладки) — тип монтажа остаётся здесь.
        pMountType.addActionListener(e -> {
            if (refreshing) return;
            Screen scr = model.getCurrentScreen();
            if (scr == null) return;
            if (pMountType.getSelectedItem() == com.vjstb.ledscheme.model.ScreenMountType.RIGGED
                    && (Integer) pRiggingPoints.getValue() == 0) {
                pRiggingPoints.setValue(com.vjstb.ledscheme.service.ScreenLogic.suggestRiggingPoints(
                        scr, model.typeOf(scr), model.getWorkspace()));
            }
            applyMountTypeVisibility((com.vjstb.ledscheme.model.ScreenMountType) pMountType.getSelectedItem(), true);
        });

        body.add(UiKit.vgap(10));
        // Цветная метка зоны/площадки (v3.0) — чисто визуальная тонировка заливки на
        // схеме прерига, не связана с расчётами; применяется сразу по выбору (как
        // pMountType выше), не через общую кнопку «Применить» ниже.
        pTagColor.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                java.awt.Component c = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof com.vjstb.ledscheme.model.ScreenTagColor tag && c instanceof JLabel lbl) {
                    java.awt.Color swatch = tag.color();
                    lbl.setIcon(new javax.swing.Icon() {
                        @Override
                        public void paintIcon(java.awt.Component comp, java.awt.Graphics g, int x, int y) {
                            if (swatch != null) {
                                g.setColor(swatch);
                                g.fillRect(x, y + 2, 12, 12);
                                g.setColor(java.awt.Color.BLACK);
                                g.drawRect(x, y + 2, 12, 12);
                            }
                        }

                        @Override
                        public int getIconWidth() {
                            return 16;
                        }

                        @Override
                        public int getIconHeight() {
                            return 16;
                        }
                    });
                }
                return c;
            }
        });
        pTagColor.setToolTipText(UiText.get("stageSetup", "zone.tip"));
        pTagColor.addActionListener(e -> {
            if (refreshing) return;
            Screen scr = model.getCurrentScreen();
            if (scr == null) return;
            model.setScreenTagColor(scr, (com.vjstb.ledscheme.model.ScreenTagColor) pTagColor.getSelectedItem());
        });
        body.add(UiKit.formRow(UiText.get("stageSetup", "zone.label"), pTagColor));

        body.add(UiKit.vgap(10));
        body.add(UiKit.formRow(UiText.get("stageSetup", "content.refresh"), pRefreshHz));
        body.add(UiKit.vgap());
        body.add(UiKit.formRow(UiText.get("stageSetup", "content.depth"), pBitDepth));
        body.add(UiKit.vgap());

        body.add(UiKit.vgap(10));
        pScreenNotes.setLineWrap(true);
        pScreenNotes.setWrapStyleWord(true);
        pScreenNotes.setToolTipText(UiText.get("stageSetup", "screen.notesTip"));
        body.add(UiKit.formRow(UiText.get("stageSetup", "notes"), new JScrollPane(pScreenNotes)));
        body.add(UiKit.vgap());

        // Единая кнопка «Применить» вместо 4 разных — несколько похожих кнопок
        // подряд только путали (какая из них что именно сохраняет).
        JButton apply = new JButton(UiText.get("stageSetup", "screen.apply"));
        apply.addActionListener(e -> {
            Screen scr = model.getCurrentScreen();
            CabinetType type = (CabinetType) pType.getSelectedItem();
            if (scr == null || type == null) return;
            try {
                // Capture manual coordinates before resizing. Untouched display values are rounded and
                // would also undo the position compensation for empty rows removed at the top/left.
                boolean editX = !pX.getText().equals(UiKit.fmt(scr.getPosXMm()));
                boolean editY = !pY.getText().equals(UiKit.fmt(scr.getPosYMm()));
                model.runAtomicBatch(UiText.get("stageSetup", "screen.properties"), false, List.of(), null, () -> {
                    model.updateScreenGrid(scr, orDefault(pName.getText(), scr.getName()), type.getId(),
                            (Integer) pRows.getValue(), (Integer) pCols.getValue());
                    if (editX || editY) model.updateScreenPosition(scr,
                            editX ? parseDouble(pX.getText()) : scr.getPosXMm(),
                            editY ? parseDouble(pY.getText()) : scr.getPosYMm());
                    com.vjstb.ledscheme.model.ScreenMountType mt =
                            (com.vjstb.ledscheme.model.ScreenMountType) pMountType.getSelectedItem();
                    model.updateScreenMount(scr, mt, (Integer) pRiggingPoints.getValue(), pRiggingNotes.getText(),
                            ((Number) pRiggingSafetyFactor.getValue()).doubleValue(), parseHoistCapacity(),
                            selectedHoistTypeId());
                    model.updateScreenSignalSpec(scr, (Integer) pRefreshHz.getSelectedItem(),
                            (Integer) pBitDepth.getSelectedItem());
                    model.updateScreenNotes(scr, pScreenNotes.getText());
                    return null;
                });
            } catch (RuntimeException ex) {
                JOptionPane.showMessageDialog(this, ex.getMessage(), UiText.get("stageSetup", "error"), JOptionPane.ERROR_MESSAGE);
            }
        });
        body.add(UiKit.vgap());
        body.add(apply);

        JButton del = new JButton(UiText.get("stageSetup", "screen.delete"));
        del.addActionListener(e -> {
            Screen scr = model.getCurrentScreen();
            if (scr != null && confirm(UiText.get("stageSetup", "screen.deletePrompt"))) model.deleteScreen(scr);
        });
        body.add(UiKit.vgap());
        body.add(del);
        screenCard = wrapAsInspectorCard(UiText.get("stageSetup", "screen.properties"), body);
    }

    /** Карточка «Параметры по умолчанию» (см. model.ScreenDefaults, class-javadoc
     *  {@link #defaultsCard}) — сценовый уровень: правит {@link
     *  com.vjstb.ledscheme.model.Scene#getScreenDefaults()} текущей сцены, а не
     *  выбранный экран. Каждое поле — свой комбобокс/текст-филд с ведущим "не
     *  задано" (пусто/{@code null}), заполняется {@link
     *  #populateScreenDefaultsFields}. Единая кнопка «Сохранить», как и у
     *  {@link #buildScreenParams} — читает ВСЕ поля разом в новый {@link
     *  com.vjstb.ledscheme.model.ScreenDefaults} и сохраняет через {@link
     *  AppModel#updateScreenDefaults}. */
    private void buildScreenDefaultsCard() {
        JPanel body = UiKit.vbox();
        body.add(new JLabel(UiText.get("stageSetup", "defaults.help")));
        body.add(UiKit.vgap(10));

        dCabinetType.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                java.awt.Component c = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value == null) {
                    setText(UiText.get("stageSetup", "defaults.firstCabinet"));
                } else if (value instanceof CabinetType ct) {
                    setText(ct.getName());
                }
                return c;
            }
        });
        body.add(UiKit.formRow(UiText.get("stageSetup", "cabinet.type"), dCabinetType));
        body.add(UiKit.vgap());

        // Пустые комбобоксы (см. javadoc над полями) — модель с ведущим null
        // строится тут же, ОДИН раз, а не в populateScreenDefaultsFields() (та
        // только переключает setSelectedItem при каждой пересборке).
        DefaultComboBoxModel<com.vjstb.ledscheme.model.ScreenMountType> mtModel = new DefaultComboBoxModel<>();
        mtModel.addElement(null);
        for (com.vjstb.ledscheme.model.ScreenMountType v : com.vjstb.ledscheme.model.ScreenMountType.values()) {
            mtModel.addElement(v);
        }
        dMountType.setModel(mtModel);
        dMountType.setRenderer(notSetRenderer());
        body.add(UiKit.formRow(UiText.get("stageSetup", "mount"), dMountType));
        body.add(UiKit.vgap());

        dRefreshHz.setRenderer(notSetRenderer());
        body.add(UiKit.formRow(UiText.get("stageSetup", "content.refresh"), dRefreshHz));
        body.add(UiKit.vgap());

        dBitDepth.setRenderer(notSetRenderer());
        body.add(UiKit.formRow(UiText.get("stageSetup", "content.depth"), dBitDepth));
        body.add(UiKit.vgap(10));

        DefaultComboBoxModel<com.vjstb.ledscheme.model.MaskColorPreset> bgModel = new DefaultComboBoxModel<>();
        bgModel.addElement(null);
        for (com.vjstb.ledscheme.model.MaskColorPreset v : com.vjstb.ledscheme.model.MaskColorPreset.values()) {
            // «Свои цвета…» (CUSTOM, 2026-09-30) -- пара цветов хранится на конкретном экране,
            // дефолт сцены «пустой пары» задать не может -- только готовые пресеты.
            if (v != com.vjstb.ledscheme.model.MaskColorPreset.CUSTOM) {
                bgModel.addElement(v);
            }
        }
        dBackground.setModel(bgModel);
        dBackground.setRenderer(notSetRenderer());
        body.add(UiKit.formRow(UiText.get("stageSetup", "mask.color"), dBackground));
        body.add(UiKit.vgap());

        DefaultComboBoxModel<com.vjstb.ledscheme.model.ScreenTagColor> tagModel = new DefaultComboBoxModel<>();
        tagModel.addElement(null);
        for (com.vjstb.ledscheme.model.ScreenTagColor v : com.vjstb.ledscheme.model.ScreenTagColor.values()) {
            tagModel.addElement(v);
        }
        dTagColor.setModel(tagModel);
        dTagColor.setRenderer(notSetRenderer());
        body.add(UiKit.formRow(UiText.get("stageSetup", "zone.label"), dTagColor));
        body.add(UiKit.vgap(10));

        body.add(new JLabel(UiText.get("stageSetup", "rigging")));
        body.add(UiKit.vgap());
        dRiggingSafetyFactor.setToolTipText(UiText.get("stageSetup", "defaults.safetyTip"));
        body.add(UiKit.formRow(UiText.get("stageSetup", "defaults.safety"), dRiggingSafetyFactor));
        body.add(UiKit.vgap());
        dRiggingHoistType.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                java.awt.Component c = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value == null) {
                    setText(UiText.get("stageSetup", "unset"));
                } else if (value instanceof com.vjstb.ledscheme.model.HoistType h) {
                    setText(UiText.get("stageSetup", "hoist.wllSummary", h.getName(), UiKit.fmt(h.getWllKg())));
                }
                return c;
            }
        });
        body.add(UiKit.formRow(UiText.get("stageSetup", "hoist.model"), dRiggingHoistType));
        body.add(UiKit.vgap());
        dRiggingTrussProfile.setRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                java.awt.Component c = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value == null) {
                    setText(UiText.get("stageSetup", "unset"));
                } else if (value instanceof com.vjstb.ledscheme.model.TrussProfile t) {
                    setText(UiText.get("stageSetup", "truss.lengthOptions", t.getName(), t.getAvailableLengthsM().size()));
                }
                return c;
            }
        });
        body.add(UiKit.formRow(UiText.get("stageSetup", "truss.type"), dRiggingTrussProfile));
        body.add(UiKit.vgap(10));

        body.add(new JLabel(UiText.get("stageSetup", "structure")));
        body.add(UiKit.vgap());
        dStructureTowerHeight.setToolTipText(UiText.get("stageSetup", "defaults.heightTip"));
        body.add(UiKit.formRow(UiText.get("stageSetup", "structure.height"), dStructureTowerHeight));
        body.add(UiKit.vgap());
        dStructureBaseExtension.setToolTipText(UiText.get("stageSetup", "defaults.baseTip"));
        body.add(UiKit.formRow(UiText.get("stageSetup", "structure.base"), dStructureBaseExtension));
        body.add(UiKit.vgap());
        dStructureBallastRatio.setToolTipText(UiText.get("stageSetup", "defaults.ballastTip"));
        body.add(UiKit.formRow(UiText.get("stageSetup", "structure.ballastFactor"), dStructureBallastRatio));
        body.add(UiKit.vgap());
        setStructureFrameRenderer(dStructureFrameType);
        setStructureFrameRenderer(dStructureCupType);
        setStructureFrameRenderer(dStructureBallastType);
        body.add(UiKit.formRow(UiText.get("stageSetup", "structure.frameType"), dStructureFrameType));
        body.add(UiKit.vgap());
        body.add(UiKit.formRow(UiText.get("stageSetup", "structure.couplerType"), dStructureCupType));
        body.add(UiKit.vgap());
        body.add(UiKit.formRow(UiText.get("stageSetup", "structure.ballastType"), dStructureBallastType));
        body.add(UiKit.vgap());

        JButton apply = new JButton(UiText.get("stageSetup", "defaults.save"));
        apply.addActionListener(e -> {
            Scene scene = model.getCurrentScene();
            if (scene == null) return;
            com.vjstb.ledscheme.model.ScreenDefaults d = new com.vjstb.ledscheme.model.ScreenDefaults();
            CabinetType ct = (CabinetType) dCabinetType.getSelectedItem();
            d.setCabinetTypeId(ct != null ? ct.getId() : null);
            d.setMountType((com.vjstb.ledscheme.model.ScreenMountType) dMountType.getSelectedItem());
            d.setRefreshRateHz((Integer) dRefreshHz.getSelectedItem());
            d.setColorBitDepth((Integer) dBitDepth.getSelectedItem());
            d.setBackground((com.vjstb.ledscheme.model.MaskColorPreset) dBackground.getSelectedItem());
            d.setTagColor((com.vjstb.ledscheme.model.ScreenTagColor) dTagColor.getSelectedItem());
            d.setRiggingSafetyFactorMin(com.vjstb.ledscheme.ui.MathExpr.tryEval(dRiggingSafetyFactor.getText()));
            com.vjstb.ledscheme.model.HoistType ht =
                    (com.vjstb.ledscheme.model.HoistType) dRiggingHoistType.getSelectedItem();
            d.setRiggingHoistTypeId(ht != null ? ht.getId() : null);
            com.vjstb.ledscheme.model.TrussProfile tp =
                    (com.vjstb.ledscheme.model.TrussProfile) dRiggingTrussProfile.getSelectedItem();
            d.setRiggingTrussProfileId(tp != null ? tp.getId() : null);
            d.setStructureTowerHeightMm(com.vjstb.ledscheme.ui.MathExpr.tryEval(dStructureTowerHeight.getText()));
            d.setStructureBaseExtensionMm(com.vjstb.ledscheme.ui.MathExpr.tryEval(dStructureBaseExtension.getText()));
            d.setStructureBallastRatio(com.vjstb.ledscheme.ui.MathExpr.tryEval(dStructureBallastRatio.getText()));
            d.setStructureFrameTypeId(structureFrameTypeId(dStructureFrameType));
            d.setStructureCupTypeId(structureFrameTypeId(dStructureCupType));
            d.setStructureBallastTypeId(structureFrameTypeId(dStructureBallastType));
            model.updateScreenDefaults(scene, d);
        });
        body.add(apply);

        defaultsCard = wrapAsInspectorCard(UiText.get("stageSetup", "defaults"), body);
    }

    /** Общий рендерер "null → «Не задано»" для комбобоксов, где непустое значение уже
     *  само по себе достаточно читаемо через {@code toString()} (enum'ы вроде {@link
     *  com.vjstb.ledscheme.model.ScreenMountType}/{@link com.vjstb.ledscheme.model.MaskColorPreset}/
     *  {@link com.vjstb.ledscheme.model.ScreenTagColor}, обычный {@code Integer}) —
     *  комбобоксам, которым для непустого значения нужен СВОЙ текст (тип кабинета,
     *  лебёдка, ферма, рама конструктива), нужен собственный рендерер, см. вызывающий код.*/
    private static javax.swing.DefaultListCellRenderer notSetRenderer() {
        return new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
                    boolean isSelected, boolean cellHasFocus) {
                java.awt.Component c = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value == null) {
                    setText(UiText.get("stageSetup", "unset"));
                }
                return c;
            }
        };
    }

    /** Заполняет карточку «Параметры по умолчанию» из {@code sd} ({@code null} —
     *  сцена их ещё не задавала, все поля показываются пустыми/"не задано"). Вызывается
     *  из {@link #doRebuild} при каждой пересборке, пока текущая сцена существует —
     *  сценовый уровень, поэтому не завязано на выбор конкретного экрана. */
    private void populateScreenDefaultsFields(com.vjstb.ledscheme.model.ScreenDefaults sd) {
        populateDefaultsCabinetTypeCombo(sd != null ? sd.getCabinetTypeId() : null);
        dMountType.setSelectedItem(sd != null ? sd.getMountType() : null);
        dRefreshHz.setSelectedItem(sd != null ? sd.getRefreshRateHz() : null);
        dBitDepth.setSelectedItem(sd != null ? sd.getColorBitDepth() : null);
        dBackground.setSelectedItem(sd != null ? sd.getBackground() : null);
        dTagColor.setSelectedItem(sd != null ? sd.getTagColor() : null);
        dRiggingSafetyFactor.setText(sd != null && sd.getRiggingSafetyFactorMin() != null
                ? UiKit.fmt(sd.getRiggingSafetyFactorMin()) : "");
        populateDefaultsHoistTypeCombo(sd != null ? sd.getRiggingHoistTypeId() : null);
        populateDefaultsTrussProfileCombo(sd != null ? sd.getRiggingTrussProfileId() : null);
        dStructureTowerHeight.setText(sd != null && sd.getStructureTowerHeightMm() != null
                ? UiKit.fmt(sd.getStructureTowerHeightMm()) : "");
        dStructureBaseExtension.setText(sd != null && sd.getStructureBaseExtensionMm() != null
                ? UiKit.fmt(sd.getStructureBaseExtensionMm()) : "");
        dStructureBallastRatio.setText(sd != null && sd.getStructureBallastRatio() != null
                ? UiKit.fmt(sd.getStructureBallastRatio()) : "");
        populateDefaultsStructureFrameCombo(dStructureFrameType,
                com.vjstb.ledscheme.model.StructureFrameType.Kind.FRAME, sd != null ? sd.getStructureFrameTypeId() : null);
        populateDefaultsStructureFrameCombo(dStructureCupType,
                com.vjstb.ledscheme.model.StructureFrameType.Kind.CUP, sd != null ? sd.getStructureCupTypeId() : null);
        populateDefaultsStructureFrameCombo(dStructureBallastType,
                com.vjstb.ledscheme.model.StructureFrameType.Kind.BALLAST_CONTAINER,
                sd != null ? sd.getStructureBallastTypeId() : null);
    }

    /** В отличие от {@link #populateTypeCombo} (тип кабинета выбранного ЭКРАНА, где
     *  комбобокс не содержит "не задано" — экран всегда ссылается на конкретный тип),
     *  здесь ведущий {@code null}-элемент значим сам по себе. */
    private void populateDefaultsCabinetTypeCombo(String selectId) {
        DefaultComboBoxModel<CabinetType> m = new DefaultComboBoxModel<>();
        m.addElement(null);
        CabinetType toSelect = null;
        for (CabinetType t : model.getCabinetTypes()) {
            m.addElement(t);
            if (selectId != null && selectId.equals(t.getId())) {
                toSelect = t;
            }
        }
        dCabinetType.setModel(m);
        dCabinetType.setSelectedItem(toSelect);
    }

    /** В отличие от {@link #populateHoistTypeCombo} — тот при {@code selectId == null}
     *  подставляет первую библиотечную запись как ПОДСКАЗКУ ({@link #pickDefault}),
     *  здесь {@code null} остаётся {@code null} ("не задано" — самостоятельный смысл,
     *  не просто временная заглушка на экране без сохранённого выбора). */
    private void populateDefaultsHoistTypeCombo(String selectId) {
        DefaultComboBoxModel<com.vjstb.ledscheme.model.HoistType> m = new DefaultComboBoxModel<>();
        m.addElement(null);
        com.vjstb.ledscheme.model.HoistType toSelect = null;
        for (com.vjstb.ledscheme.model.HoistType h : model.getHoistTypes()) {
            m.addElement(h);
            if (selectId != null && selectId.equals(h.getId())) {
                toSelect = h;
            }
        }
        dRiggingHoistType.setModel(m);
        dRiggingHoistType.setSelectedItem(toSelect);
    }

    /** См. {@link #populateDefaultsHoistTypeCombo} за тем, чем отличается от
     *  {@link #populateTrussProfileCombo}. */
    private void populateDefaultsTrussProfileCombo(String selectId) {
        DefaultComboBoxModel<com.vjstb.ledscheme.model.TrussProfile> m = new DefaultComboBoxModel<>();
        m.addElement(null);
        com.vjstb.ledscheme.model.TrussProfile toSelect = null;
        for (com.vjstb.ledscheme.model.TrussProfile t : model.getTrussProfiles()) {
            m.addElement(t);
            if (selectId != null && selectId.equals(t.getId())) {
                toSelect = t;
            }
        }
        dRiggingTrussProfile.setModel(m);
        dRiggingTrussProfile.setSelectedItem(toSelect);
    }

    /** См. {@link #populateDefaultsHoistTypeCombo} за тем, чем отличается от
     *  {@link #populateStructureFrameCombo}. */
    private void populateDefaultsStructureFrameCombo(JComboBox<com.vjstb.ledscheme.model.StructureFrameType> combo,
            com.vjstb.ledscheme.model.StructureFrameType.Kind kind, String selectId) {
        DefaultComboBoxModel<com.vjstb.ledscheme.model.StructureFrameType> m = new DefaultComboBoxModel<>();
        m.addElement(null);
        com.vjstb.ledscheme.model.StructureFrameType toSelect = null;
        for (com.vjstb.ledscheme.model.StructureFrameType t : model.getStructureFrameTypes()) {
            if (t.getKind() != kind) continue;
            m.addElement(t);
            if (selectId != null && selectId.equals(t.getId())) {
                toSelect = t;
            }
        }
        combo.setModel(m);
        combo.setSelectedItem(toSelect);
    }

    // ---- rebuild ----

    /** Публичный вход — выполняет пересборку отложенно (invokeLater), как и
     *  MainFrame.refresh(): вызывается синхронно из колбэков выбора в дереве
     *  навигации и т.д., и без отсрочки видимость «Прериг сцены» иногда не
     *  перерисовывалась сразу — только при следующем взаимодействии с
     *  интерфейсом (свайп/ресайз/клик где-то ещё). */
    public void rebuild() {
        SwingUtilities.invokeLater(() -> {
            doRebuild();
            if (routeLayout) {
                refreshRoute();
            }
        });
    }

    /**
     * Облик с чипами экранов (запрос пользователя: в «Маршруте» и «Столах» дерево проекта не стоит в основной области).
     * Дерево уезжает в выдвижную панель слева (кнопка «Проекты и сцены»), сверху появляется полоса чипов экранов текущей
     * сцены, а инспектор «Параметры экрана» закрепляется справа и открыт всегда, пока выбран экран. Вся логика прежняя:
     * дерево, холст и карточки инспектора те же самые объекты, меняется только их расположение.
     */
    @Override
    public void adaptForShell(com.vjstb.ledscheme.ui.UiShellKind kind) {
        if (routeLayout || kind == com.vjstb.ledscheme.ui.UiShellKind.CLASSIC) {
            return;
        }
        routeLayout = true;
        dockWidth = 340;
        // сводка по сцене в шапке не нужна: числа видны в инспекторе, а кабинеты показываются сразу по отдельности
        for (int i = 0; i < 4 && i < prerigStats.getComponentCount(); i++) {
            prerigStats.getComponent(i).setVisible(false);
        }
        prerigSection.setBorder(null);
        SwingUtilities.invokeLater(() -> {
            if (!cabinetsCheck.isSelected()) {
                cabinetsCheck.doClick();
            }
            // сцена вписывается в окно, зум Ctrl+колесом и сдвиг средней кнопкой работают как обычно
            prerigPreview.fitDetailToViewport();
            javax.swing.Timer fit = new javax.swing.Timer(300, ev -> prerigPreview.fitDetailToViewport());
            fit.setRepeats(false);
            fit.start();
            // Keep the entry visible: a mounting/defaults card can replace screen properties in the dock.
        });
        inspectorDocked = true; // не сохраняется в профиль: классический облик остаётся как у пользователя
        if (outerSplit != null) {
            (themeCenter == null ? this : themeCenter).remove(outerSplit);
            outerSplit.removeAll();
        }
        if (inspectorRule != null) dockPanel.setPreferredSize(new Dimension(dockWidth, 200));
        // дерево проекта: всплывающая панель под кнопкой «Проекты и сцены», не отнимает место у редактора экрана,
        // закрывается кликом в любом другом месте
        if (treeRule == null) {
            navPopup = new javax.swing.JPopupMenu();
            navPanel.setPreferredSize(new Dimension(360, 560));
            routeNavHost = new JPanel(new BorderLayout(0, 6));
            pinProjectTree = new javax.swing.JCheckBox(UiText.get("stageSetup", "tree.pin"), settings.activeProfile().isProjectTreePinned());
            pinProjectTree.setName("pinProjectTree");
            routeNavHost.add(pinProjectTree, BorderLayout.NORTH);
            routeNavHost.add(navPanel, BorderLayout.CENTER);
            routeSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT);
            routeSplit.setContinuousLayout(true);
            routeSplit.setResizeWeight(0);
            UiKit.persistentDivider(settings, "setup.routeTree", routeSplit, 0.28);
            pinProjectTree.addActionListener(e -> {
                settings.setProjectTreePinned(pinProjectTree.isSelected());
                updateProjectTreeDock();
            });
        }
        chipsBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        chipsBar.setOpaque(false);
        if (themeCenter == null) {
            add(chipsBar, BorderLayout.NORTH);
            add(mainScroll, BorderLayout.CENTER);
        } else {
            themeToolbar.add(chipsBar, BorderLayout.CENTER);
            themeCenter.add(mainScroll, BorderLayout.CENTER);
        }
        if (treeRule == null) updateProjectTreeDock();
        revalidate();
        repaint();
        refreshRoute();
    }

    /** Move the same navigation tree between popup and dock; selection and listeners stay intact. */
    private void updateProjectTreeDock() {
        navPopup.setVisible(false);
        JPanel center = themeCenter == null ? this : themeCenter;
        center.remove(mainScroll);
        center.remove(routeSplit);
        if (pinProjectTree.isSelected()) {
            routeSplit.setLeftComponent(routeNavHost);
            routeSplit.setRightComponent(mainScroll);
            center.add(routeSplit, BorderLayout.CENTER);
        } else {
            routeSplit.setLeftComponent(null);
            routeSplit.setRightComponent(null);
            navPopup.add(routeNavHost);
            center.add(mainScroll, BorderLayout.CENTER);
        }
        center.revalidate();
        center.repaint();
    }

    /** Пересобирает чипы экранов и держит инспектор открытым, пока выбран экран. */
    private void refreshRoute() {
        chipsBar.removeAll();
        com.vjstb.ledscheme.model.Scene scene = model.getCurrentScene();
        Screen cur = model.getCurrentScreen();
        // «Проекты и сцены» всегда первая кнопка слева
        if (treeRule == null) {
            JButton tree = chip(UiText.get("stageSetup", "tree.projects"), false, null, "layers");
            tree.addActionListener(e -> {
                if (pinProjectTree.isSelected()) navTree.requestFocusInWindow();
                else navPopup.show(tree, 0, tree.getHeight() + 2);
            });
            chipsBar.add(tree);
        }
        if (scene != null) {
            for (Screen s : scene.getScreens()) {
                JButton screenChip = chip(s.getName(), s == cur, () -> model.selectScreen(s), "grid");
                screenChip.putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.ROLE, "screen." + s.getId());
                chipsBar.add(screenChip);
            }
            chipsBar.add(chip(UiText.get("stageSetup", "screen"), false, this::addScreen, "plus"));
        }
        chipsBar.revalidate();
        chipsBar.repaint();
        if (cur != null && openInspectorLevel == null && !screenDialogShowing()) {
            showInspector("screen");
        }
    }

    private static JButton chip(String text, boolean selected, Runnable action, String icon) {
        JButton b = new JButton(text, com.vjstb.ledscheme.ui.ShellIcons.of(icon, 16));
        b.setFocusable(false);
        b.setIconTextGap(8);
        if (selected) {
            java.awt.Color a = Palette.ACCENT;
            java.awt.Color on = com.vjstb.ledscheme.ui.SegmentedControl.onAccent();
            b.putClientProperty("FlatLaf.style", String.format("background:#%06x; foreground:#%06x; borderColor:#%06x;"
                    + " font:bold", a.getRGB() & 0xFFFFFF, on.getRGB() & 0xFFFFFF, a.getRGB() & 0xFFFFFF));
        }
        if (action != null) {
            b.addActionListener(e -> action.run());
        }
        return b;
    }

    private boolean screenDialogShowing() {
        return inspectorRule != null && screenParamsDialog != null && screenParamsDialog.isVisible();
    }

    private void doRebuild() {
        refreshing = true;
        try {
            // Выбранная плоскость живёт только пока нет активного экрана и она есть в текущей сцене (выбрали экран
            // на холсте, сменили сцену, удалили/отменили — выбор плоскости сбрасывается).
            if (model.getCurrentScreen() != null || currentSurface() == null) {
                selectedSurfaceId = null;
            }
            // Единое дерево — один вызов вместо трёх syncList/ListSizing/
            // setSectionVisible на три отдельных JList (см. class-javadoc {@link
            // #navTree}): раскрытие узлов, выбор текущего пути и активность кнопок
            // тулбара пересчитываются внутри {@link #syncTree}.
            syncTree();

            boolean hasScene = model.getCurrentScene() != null;
            Screen scr = model.getCurrentScreen();
            // v3.0: "Прериг сцены" больше не делит правую колонку с "Формой экрана"
            // (той больше нет — см. class-javadoc про SceneCanvasPanel/ПКМ) — просто
            // видимость, без общего JSplitPane-разделителя и restoreDividerProportion.
            prerigSection.setVisible(hasScene);
            if (defaultsQuickBtn != null) {
                defaultsQuickBtn.setEnabled(hasScene);
            }
            if (hasScene) {
                rebuildPrerig();
                populateScreenDefaultsFields(model.getCurrentScene().getScreenDefaults());
            }
            if (scr != null) {
                pName.setText(scr.getName());
                populateTypeCombo(pType, model.typeOf(scr));
                pCols.setValue(scr.getCols());
                pRows.setValue(scr.getRows());
                pX.setText(UiKit.fmt(scr.getPosXMm()));
                pY.setText(UiKit.fmt(scr.getPosYMm()));
                pMountType.setSelectedItem(scr.getMountType());
                pTagColor.setSelectedItem(scr.getTagColor());
                pRiggingPoints.setValue(scr.getRiggingPointsCount());
                pRiggingNotes.setText(scr.getRiggingNotes() != null ? scr.getRiggingNotes() : "");
                pScreenNotes.setText(scr.getNotes() != null ? scr.getNotes() : "");
                pRiggingSafetyFactor.setValue(scr.getRiggingSafetyFactorMin());
                pRiggingHoistCapacity.setText(scr.getRiggingHoistCapacityKg() != null
                        ? UiKit.fmt(scr.getRiggingHoistCapacityKg()) : "");
                populateHoistTypeCombo(scr.getRiggingHoistTypeId());
                pRiggingHoistCapacity.setEnabled(pRiggingHoistType.getSelectedItem() == null);
                populateTrussProfileCombo(scr.getRiggingTrussProfileId());
                pRiggingTrussLength.setText(scr.getRiggingTrussLengthMm() != null
                        ? UiKit.fmt(scr.getRiggingTrussLengthMm()) : "");
                pRiggingTrussLength.setToolTipText(String.format(UiText.get("stageSetup", "truss.currentLength"),
                        com.vjstb.ledscheme.service.TrussCalc.suggestTrussLengthMm(scr, model.typeOf(scr),
                        model.getWorkspace())));
                pRiggingTrussSymmetric.setSelected(scr.isRiggingTrussSymmetricOffset());
                pRiggingTrussManualOffset.setEnabled(!scr.isRiggingTrussSymmetricOffset());
                pRiggingTrussManualOffset.setText(scr.getRiggingTrussManualLeftOffsetMm() != null
                        ? UiKit.fmt(scr.getRiggingTrussManualLeftOffsetMm()) : "");
                pRiggingTrussNotes.setText(scr.getRiggingTrussNotes() != null ? scr.getRiggingTrussNotes() : "");
                pRefreshHz.setSelectedItem(scr.getRefreshRateHz());
                pBitDepth.setSelectedItem(scr.getColorBitDepth());

                // Высота башни автоматически приравнивается к собственной физической высоте
                // экрана (2026-08-19, по прямому указанию пользователя) -- НО только для
                // экрана, для которого конструктив ЕЩЁ НИ РАЗУ не рассчитывался (пустой
                // structureFrameCells). Баг-репорт (тот же день, следующий заход): doRebuild()
                // выполняется ПОСЛЕ КАЖДОГО изменения модели, включая само нажатие
                // «Рассчитать конструктив» (AppModel.updateScreenStructure тоже вызывает
                // changed()) -- если пересчитывать autoTowerHeight здесь БЕЗУСЛОВНО на каждый
                // ребилд, поле молча откатывается к авто-значению сразу после того, как
                // пользователь ввёл своё и нажал «Рассчитать», из-за чего его правка выглядела
                // как "не сохранившаяся" (реально сохранялась, но тут же маскировалась). Для
                // уже рассчитанного экрана показываем ПЕРСИСТИРОВАННОЕ значение, как и любое
                // другое поле формы -- ровно то, что описал пользователь: "калькулятор должен
                // держать в памяти свои стартовые значения" (авто-подсказка только один раз,
                // до первого расчёта), а не подставлять их поверх уже введённых пользователем.
                boolean structureNeverCalculated = scr.getStructureFrameCells().isEmpty();
                if (structureNeverCalculated) {
                    double autoTowerHeight = com.vjstb.ledscheme.service.StructureCalc.suggestTowerHeightMm(
                            scr, model.typeOf(scr));
                    pStructureTowerHeight.setValue(
                            autoTowerHeight > 0 ? autoTowerHeight : scr.getStructureTowerHeightMm());
                } else {
                    pStructureTowerHeight.setValue(scr.getStructureTowerHeightMm());
                }
                // Вынос базы -- НЕ авто-подсказка (2026-08-20, откачено в тот же день, что
                // добавлено: "забываем про котангенсы, раньше рассчитывалось лучше" -- см.
                // StructureCalc class-javadoc за полной историей, не изобретай новую формулу
                // для этого поля без прямого запроса) -- всегда персистированное значение, как
                // и было после Round 19 (в отличие от высоты башни выше, для этого поля авто-
                // подстановка для нового экрана больше не делается вовсе).
                pStructureBaseExtension.setValue(scr.getStructureBaseExtensionMm());
                pStructurePeremychkaInterval.setValue(scr.getStructurePeremychkaIntervalMm());
                pStructureBallastRatio.setValue(scr.getStructureBallastRatio());
                populateStructureFrameCombo(pStructureFrameType,
                        com.vjstb.ledscheme.model.StructureFrameType.Kind.FRAME, scr.getStructureFrameTypeId());
                populateStructureFrameCombo(pStructureCupType,
                        com.vjstb.ledscheme.model.StructureFrameType.Kind.CUP, scr.getStructureCupTypeId());
                populateStructureFrameCombo(pStructureBallastType,
                        com.vjstb.ledscheme.model.StructureFrameType.Kind.BALLAST_CONTAINER, scr.getStructureBallastTypeId());
                pStructureScreenElevation.setText(scr.getStructureScreenElevationMm() > 0
                        ? UiKit.fmt(scr.getStructureScreenElevationMm()) : "");
                pStructureNotes.setText(scr.getStructureNotes() != null ? scr.getStructureNotes() : "");
                populateStructureCurveFields(scr);
                updateStructureCurveUi();
                populateStructureFrameCombo(pFloorFrameType,
                        com.vjstb.ledscheme.model.StructureFrameType.Kind.FRAME, scr.getStructureFrameTypeId());
                populateStructureFrameCombo(pFloorCupType,
                        com.vjstb.ledscheme.model.StructureFrameType.Kind.CUP, scr.getStructureCupTypeId());
                pFloorTeeth.setValue(scr.getFloorTeethPerCabinet());
            }
            syncSurfaceSelection(false);
            inspectorLayers.refresh();
            applyMountTypeVisibility(scr != null ? scr.getMountType() : null, scr != null);
            if (inspectorRule != null && !hasScene && openInspectorLevel != null) hideInspector();
            if (inspectorRule != null && scr != null && openInspectorLevel == null && !screenDialogShowing()) {
                showInspector("screen");
            }

        } finally {
            refreshing = false;
        }
        revalidate();
        repaint();
    }

    private void rebuildPrerig() {
        SceneStats s = model.currentSceneStats();
        if (s == null) return;
        prerigScreens.setText(String.valueOf(s.screenCount()));
        prerigCabinets.setText(s.totalCabinetCount() + cabinetBreakdownSuffix(s));
        prerigPower.setText(UiKit.displayPower(s.totalPowerW(), settings.activeProfile().isPowerUnitKw()));
        prerigWeight.setText(UiText.get("stageSetup", "kg", UiKit.fmt(s.totalWeightKg())));
    }

    /** «(Base: 96, Heavy: 32)» — по одному типу на позицию, нулевые (их и не должно
     *  быть в карте) не выводятся; для пустой сцены — ничего. */
    private static String cabinetBreakdownSuffix(SceneStats s) {
        if (s.cabinetCountByType().isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(" (");
        boolean first = true;
        for (var entry : s.cabinetCountByType().entrySet()) {
            if (entry.getValue() <= 0) {
                continue;
            }
            if (!first) {
                sb.append(", ");
            }
            sb.append(entry.getKey().getName()).append(": ").append(entry.getValue());
            first = false;
        }
        sb.append(')');
        return sb.length() > 3 ? sb.toString() : "";
    }

    // ---- helpers ----

    private void populateTypeCombo(JComboBox<CabinetType> combo, CabinetType select) {
        DefaultComboBoxModel<CabinetType> m = new DefaultComboBoxModel<>();
        for (CabinetType ct : model.getCabinetTypes()) {
            m.addElement(ct);
        }
        combo.setModel(m);
        if (select != null) {
            combo.setSelectedItem(select);
        }
    }

    /** {@code null} в начале списка -- пункт «Ввести вручную», см. javadoc
     *  {@link #pRiggingHoistType}. {@code selectId} не найден в текущей библиотеке
     *  (запись удалена) -- остаёмся на «Ввести вручную», НЕ стираем
     *  {@code riggingHoistTypeId} молча (пользователь увидит несовпадение и решит сам). */
    private void populateHoistTypeCombo(String selectId) {
        DefaultComboBoxModel<com.vjstb.ledscheme.model.HoistType> m = new DefaultComboBoxModel<>();
        m.addElement(null);
        List<com.vjstb.ledscheme.model.HoistType> candidates = model.getHoistTypes();
        com.vjstb.ledscheme.model.HoistType toSelect = selectId == null ? pickDefault(candidates) : null;
        for (com.vjstb.ledscheme.model.HoistType h : candidates) {
            m.addElement(h);
            if (selectId != null && selectId.equals(h.getId())) {
                toSelect = h;
            }
        }
        pRiggingHoistType.setModel(m);
        pRiggingHoistType.setSelectedItem(toSelect);
    }

    /** {@code null} в начале списка -- «не выбрано», см. javadoc {@link #pRiggingTrussProfile}.
     *  {@code selectId} не найден в текущей библиотеке (запись удалена) -- остаёмся на «не
     *  выбрано», та же логика, что {@link #populateHoistTypeCombo}. */
    private void populateTrussProfileCombo(String selectId) {
        DefaultComboBoxModel<com.vjstb.ledscheme.model.TrussProfile> m = new DefaultComboBoxModel<>();
        m.addElement(null);
        List<com.vjstb.ledscheme.model.TrussProfile> candidates = model.getTrussProfiles();
        com.vjstb.ledscheme.model.TrussProfile toSelect = selectId == null ? pickDefault(candidates) : null;
        for (com.vjstb.ledscheme.model.TrussProfile t : candidates) {
            m.addElement(t);
            if (selectId != null && selectId.equals(t.getId())) {
                toSelect = t;
            }
        }
        pRiggingTrussProfile.setModel(m);
        pRiggingTrussProfile.setSelectedItem(toSelect);
    }

    /** Перестраивает {@link #navTree} с нуля из модели (Project/Scene/ScreenGroup/
     *  Screen — обычные доменные объекты, не отдельная view-модель) и
     *  восстанавливает то, что при полной пересборке узлов иначе терялось бы:
     *  раскрытые ветки проектов/сцен (по id, т.к. узлы — новые инстансы каждый
     *  вызов), свёрнутость групп (хранится в самой группе) и выделение. Выделение —
     *  либо «особое» запомненное пользователем ({@link #navSel}: несколько узлов
     *  или группа, модель их выразить не может), пока оно согласовано с моделью,
     *  либо путь к текущему выбору модели. Заодно синхронизирует состояние
     *  тулбара (плейсхолдер поля добавления, доступность кнопок) — раньше это
     *  было размазано по {@link #buildProjects}/{@link #buildScenes}/{@link
     *  #buildScreens}, теперь один проход. */
    private void syncTree() {
        Set<String> expandedProjects = new HashSet<>();
        Set<String> expandedScenes = new HashSet<>();
        for (int i = 0; i < navRoot.getChildCount(); i++) {
            DefaultMutableTreeNode pNode = (DefaultMutableTreeNode) navRoot.getChildAt(i);
            if (navTree.isExpanded(new TreePath(pNode.getPath()))) {
                expandedProjects.add(((Project) pNode.getUserObject()).getId());
            }
            for (int j = 0; j < pNode.getChildCount(); j++) {
                DefaultMutableTreeNode sNode = (DefaultMutableTreeNode) pNode.getChildAt(j);
                if (navTree.isExpanded(new TreePath(sNode.getPath()))) {
                    expandedScenes.add(((Scene) sNode.getUserObject()).getId());
                }
            }
        }

        // узел по доменному объекту (по идентичности) — для восстановления выделения
        java.util.Map<Object, DefaultMutableTreeNode> nodeOf = new java.util.IdentityHashMap<>();
        navRoot.removeAllChildren();
        for (Project p : model.getProjects()) {
            DefaultMutableTreeNode pNode = new DefaultMutableTreeNode(p);
            navRoot.add(pNode);
            nodeOf.put(p, pNode);
            for (Scene s : p.getScenes()) {
                DefaultMutableTreeNode sNode = new DefaultMutableTreeNode(s);
                pNode.add(sNode);
                nodeOf.put(s, sNode);
                for (Screen scr : s.getScreens()) {
                    // Узел группы создаётся на её первом экране, остальные члены дописываются
                    // в него — порядок строк совпадает с порядком экранов сцены (см.
                    // AppModel: члены группы идут подряд).
                    ScreenGroup g = s.groupOf(scr);
                    DefaultMutableTreeNode parent = sNode;
                    if (g != null) {
                        DefaultMutableTreeNode gNode = nodeOf.get(g);
                        if (gNode == null) {
                            gNode = new DefaultMutableTreeNode(g);
                            sNode.add(gNode);
                            nodeOf.put(g, gNode);
                        }
                        parent = gNode;
                    }
                    DefaultMutableTreeNode scrNode = new DefaultMutableTreeNode(scr);
                    parent.add(scrNode);
                    nodeOf.put(scr, scrNode);
                }
                // Проекционные плоскости — после экранов и групп, отдельным типом узла.
                for (ProjectionSurface ps : s.getProjectionSurfaces()) {
                    SurfaceGroup sg = s.surfaceGroupById(ps.getGroupId());
                    DefaultMutableTreeNode psParent = sNode;
                    if (sg != null) {
                        DefaultMutableTreeNode sgNode = nodeOf.get(sg);
                        if (sgNode == null) {
                            sgNode = new DefaultMutableTreeNode(sg);
                            sNode.add(sgNode);
                            nodeOf.put(sg, sgNode);
                        }
                        psParent = sgNode;
                    }
                    DefaultMutableTreeNode psNode = new DefaultMutableTreeNode(ps);
                    psParent.add(psNode);
                    nodeOf.put(ps, psNode);
                }
            }
        }

        List<TreePath> selection = restoreSpecialSelection(nodeOf);
        if (selection.isEmpty()) {
            DefaultMutableTreeNode selectNode = nodeOf.get(model.getCurrentScreen());
            if (selectNode == null) selectNode = nodeOf.get(currentSurface());
            if (selectNode == null) selectNode = nodeOf.get(model.getCurrentScene());
            if (selectNode == null) selectNode = nodeOf.get(model.getCurrentProject());
            if (selectNode != null) {
                selection.add(new TreePath(selectNode.getPath()));
            }
        }
        // выбранный экран внутри свёрнутой группы — раскрываем группу (только в
        // памяти, без сохранения: это «показать выбранное», а не действие пользователя)
        for (TreePath path : selection) {
            DefaultMutableTreeNode parent = (DefaultMutableTreeNode) ((DefaultMutableTreeNode) path
                    .getLastPathComponent()).getParent();
            if (userObj(path) instanceof Screen && parent != null && parent.getUserObject() instanceof ScreenGroup g) {
                g.setCollapsed(false);
            }
            if (userObj(path) instanceof ProjectionSurface && parent != null
                    && parent.getUserObject() instanceof SurfaceGroup sg) {
                sg.setCollapsed(false);
            }
        }

        navTreeModel.reload();

        for (int i = 0; i < navRoot.getChildCount(); i++) {
            DefaultMutableTreeNode pNode = (DefaultMutableTreeNode) navRoot.getChildAt(i);
            Project p = (Project) pNode.getUserObject();
            if (expandedProjects.contains(p.getId()) || p == model.getCurrentProject()) {
                navTree.expandPath(new TreePath(pNode.getPath()));
            }
            for (int j = 0; j < pNode.getChildCount(); j++) {
                DefaultMutableTreeNode sNode = (DefaultMutableTreeNode) pNode.getChildAt(j);
                Scene s = (Scene) sNode.getUserObject();
                if (expandedScenes.contains(s.getId()) || s == model.getCurrentScene()) {
                    navTree.expandPath(new TreePath(sNode.getPath()));
                }
                if (!navTree.isExpanded(new TreePath(sNode.getPath()))) {
                    continue; // expandPath группы раскрыл бы и свёрнутую сцену
                }
                for (int k = 0; k < sNode.getChildCount(); k++) {
                    DefaultMutableTreeNode child = (DefaultMutableTreeNode) sNode.getChildAt(k);
                    if (child.getUserObject() instanceof ScreenGroup g && !g.isCollapsed()) {
                        navTree.expandPath(new TreePath(child.getPath()));
                    }
                    if (child.getUserObject() instanceof SurfaceGroup sg && !sg.isCollapsed()) {
                        navTree.expandPath(new TreePath(child.getPath()));
                    }
                }
            }
        }

        if (!selection.isEmpty()) {
            navTree.setSelectionPaths(selection.toArray(new TreePath[0]));
            navTree.scrollPathToVisible(selection.get(selection.size() - 1));
        } else {
            navTree.clearSelection();
        }

        if (model.getCurrentScene() != null) {
            addNodeBtn.setText(UiText.get("stageSetup", "screen.add"));
            addNodeBtn.setToolTipText(UiText.get("stageSetup", "screen.addTip"));
        } else if (model.getCurrentProject() != null) {
            addNodeBtn.setText(UiText.get("stageSetup", "scene.add"));
            addNodeBtn.setToolTipText(UiText.get("stageSetup", "scene.addTip"));
        } else {
            addNodeBtn.setText(UiText.get("stageSetup", "project.add"));
            addNodeBtn.setToolTipText(UiText.get("stageSetup", "project.addTip"));
        }
        addSurfaceBtn.setEnabled(model.getCurrentScene() != null);
        arrangeScreensBtn.setEnabled(model.getCurrentScene() != null);
        exportScreensOverviewBtn.setEnabled(model.getCurrentScene() != null
                && !model.getCurrentScene().getScreens().isEmpty());
        updateNavButtons();
    }

    /** Пути «особого» выделения ({@link #navSel}) в свежепостроенном дереве — пустой
     *  список, если его нет или оно разошлось с моделью (другая сцена, активен экран
     *  не из выделения, объекты удалены) — тогда {@link #navSel} сбрасывается и
     *  выделение берётся из модели. */
    private List<TreePath> restoreSpecialSelection(java.util.Map<Object, DefaultMutableTreeNode> nodeOf) {
        List<TreePath> paths = new ArrayList<>();
        if (navSel.isEmpty()) {
            return paths;
        }
        Screen cur = model.getCurrentScreen();
        boolean consistent = model.getCurrentScene() != null;
        boolean curCovered = cur == null;
        for (Object o : navSel) {
            DefaultMutableTreeNode node = nodeOf.get(o);
            if (node == null) {
                continue;
            }
            TreePath path = new TreePath(node.getPath());
            if (ancestorOfType(path, Scene.class) != model.getCurrentScene()) {
                consistent = false;
            }
            paths.add(path);
            if (o == cur || (o instanceof ScreenGroup g && cur != null && g.getId().equals(cur.getGroupId()))) {
                curCovered = true;
            }
        }
        if (paths.isEmpty() || !consistent || !curCovered) {
            navSel.clear();
            paths.clear();
        }
        return paths;
    }

    private static String navTreeText(java.awt.Color muted, String title, String meta) {
        return "<html><b>" + escapeHtml(title) + "</b>&nbsp; <span style='color:" + toHex(muted)
                + ";font-size:9px;'>" + escapeHtml(meta) + "</span></html>";
    }

    private static String toHex(java.awt.Color c) {
        return String.format("#%06x", c.getRGB() & 0xFFFFFF);
    }

    private static String escapeHtml(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Квадратик цвета метки перед названием экрана/группы (и в пунктах меню
     *  выбора цвета). Пустой {@code color} — прозрачный: строки без метки остаются
     *  выровненными с окрашенными. */
    private static final class TagDotIcon implements javax.swing.Icon {
        private final java.awt.Color color;

        TagDotIcon(java.awt.Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(Component c, java.awt.Graphics g, int x, int y) {
            if (color == null) {
                return;
            }
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
                    java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.fillRoundRect(x, y, 10, 10, 3, 3);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 12;
        }

        @Override
        public int getIconHeight() {
            return 10;
        }
    }

    /** Значок проекционной плоскости в дереве: контур прямоугольника (чтобы строка отличалась от экрана с квадратиком
     *  метки), залитый цветом метки, если она назначена. */
    private static final class SurfaceDotIcon implements javax.swing.Icon {
        private final java.awt.Color color;

        SurfaceDotIcon(java.awt.Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(Component c, java.awt.Graphics g, int x, int y) {
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,
                    java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            if (color != null) {
                g2.setColor(color);
                g2.fillRect(x, y, 11, 10);
            }
            g2.setColor(Palette.MUTED);
            g2.drawRect(x, y, 11, 10);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 14;
        }

        @Override
        public int getIconHeight() {
            return 10;
        }
    }

    /** Значок группы плоскостей: два вложенных контура прямоугольника («стопка» плоскостей) — отличается и от значка
     *  плоскости, и от кружка-метки группы экранов. */
    private static final class SurfaceGroupIcon implements javax.swing.Icon {
        private final java.awt.Color color;

        SurfaceGroupIcon(java.awt.Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(Component c, java.awt.Graphics g, int x, int y) {
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(Palette.MUTED);
            g2.drawRect(x + 3, y, 10, 9);
            if (color != null) {
                g2.setColor(color);
                g2.fillRect(x, y + 3, 10, 9);
            }
            g2.setColor(Palette.MUTED);
            g2.drawRect(x, y + 3, 10, 9);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 16;
        }

        @Override
        public int getIconHeight() {
            return 13;
        }
    }

    /** Рендерер узла дерева — жирное название + серая мелкая строка-пояснение,
     *  как раньше {@code NamedRenderer} у трёх отдельных JList (см. git-историю);
     *  у экранов и групп — ещё цветной квадратик метки. */
    private class NavTreeCellRenderer extends DefaultTreeCellRenderer {
        NavTreeCellRenderer() {
            setLeafIcon(null);
            setClosedIcon(null);
            setOpenIcon(null);
        }

        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean sel, boolean expanded,
                boolean leaf, int row, boolean hasFocus) {
            super.getTreeCellRendererComponent(tree, value, sel, expanded, leaf, row, hasFocus);
            DefaultMutableTreeNode node = value instanceof DefaultMutableTreeNode n ? n : null;
            Object obj = node != null ? node.getUserObject() : null;
            if (obj instanceof Project p) {
                setText(navTreeText(Palette.MUTED, p.getName(), UiText.get("stageSetup", "tree.sceneCount", p.getScenes().size())));
            } else if (obj instanceof Scene s) {
                setText(navTreeText(Palette.MUTED, s.getName(), UiText.get("stageSetup", "tree.screenCount", s.getScreens().size(),
                        (s.getProjectionSurfaces().isEmpty() ? ""
                        : UiText.get("stageSetup", "tree.surfaceCount", s.getProjectionSurfaces().size())))));
            } else if (obj instanceof ProjectionSurface ps) {
                setText(navTreeText(Palette.MUTED, ps.getName(), SurfaceInspectorPanel.nodeMeta(ps)
                        + (ps.isHiddenInSetup() ? UiText.get("stageSetup", "tree.hidden") : "")));
                setIcon(new SurfaceDotIcon(ps.getTagColor().color()));
            } else if (obj instanceof SurfaceGroup sg) {
                setText(navTreeText(Palette.MUTED, sg.getName(), UiText.get("stageSetup", "tree.surfaceGroup", node.getChildCount())));
                setIcon(new SurfaceGroupIcon(sg.getTagColor().color()));
            } else if (obj instanceof ScreenGroup g) {
                setText(navTreeText(Palette.MUTED, g.getName(), UiText.get("stageSetup", "tree.screenGroup", node.getChildCount())));
                setIcon(new TagDotIcon(g.getTagColor().color()));
            } else if (obj instanceof Screen scr) {
                CabinetType ct = model.typeOf(scr);
                String meta = scr.getCols() + "×" + scr.getRows() + (ct != null ? " · " + ct.getName() : "");
                setText(navTreeText(Palette.MUTED, scr.getName(), meta));
                setIcon(new TagDotIcon(scr.getTagColor().color()));
            }
            String text = getText();
            if (text != null && text.startsWith("<html>") && node != null) {
                // перенос по ширине дерева: за вычетом отступа уровня и значка
                int depth = Math.max(0, node.getLevel() - 1);
                int avail = Math.max(120, (tree.getWidth() > 0 ? tree.getWidth() : 260) - 34 - depth * 20);
                setText("<html><div style='width:" + avail + "px'>" + text.substring(6));
            }
            return this;
        }
    }

    private JPanel statRow(String title, JLabel value) {
        JPanel row = new JPanel(new BorderLayout());
        row.setAlignmentX(LEFT_ALIGNMENT);
        JLabel t = new JLabel(title + ": ");
        t.setForeground(Palette.MUTED);
        row.add(t, BorderLayout.WEST);
        row.add(value, BorderLayout.CENTER);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 22));
        return row;
    }

    private java.awt.Window topWindow() {
        return javax.swing.SwingUtilities.getWindowAncestor(this);
    }

    private boolean confirm(String msg) {
        return JOptionPane.showConfirmDialog(this, msg, UiText.get("stageSetup", "confirm"), JOptionPane.OK_CANCEL_OPTION)
                == JOptionPane.OK_OPTION;
    }

    private void tryRun(Runnable r) {
        try {
            r.run();
        } catch (RuntimeException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), UiText.get("stageSetup", "error"), JOptionPane.ERROR_MESSAGE);
        }
    }

    private static String orDefault(String s, String def) {
        String t = s == null ? "" : s.trim();
        return t.isEmpty() ? def : t;
    }

    private static double parseDouble(String s) {
        Double v = com.vjstb.ledscheme.ui.MathExpr.tryEval(s);
        return v != null ? v : 0;
    }

    @Override
    public String stageId() {
        return com.vjstb.ledscheme.ui.StageSwitcher.SETUP;
    }
}
