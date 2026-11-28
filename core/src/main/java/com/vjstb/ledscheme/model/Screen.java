package com.vjstb.ledscheme.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Экран составляется из сетки rows x cols однотипных LED cabinets.
 * Ссылается на тип кабинета из библиотеки по cabinetTypeId; характеристики
 * (разрешение, габариты, вес, потребление) вычисляются из типа и размера сетки.
 */
public class Screen {

    /** Радиус изгиба по умолчанию (10 м) — подставляется, пока пользователь не ввёл свой. */
    public static final double DEFAULT_CURVE_RADIUS_MM = 10_000;
    /** Интервал авто-расстановки перемычек по умолчанию и нижняя граница, мм. */
    public static final double DEFAULT_PEREMYCHKA_INTERVAL_MM = 1500;
    /** Стяжек на стык башен по умолчанию и верхняя граница параметра. */
    public static final int DEFAULT_TIES_PER_CONTACT = 2;
    public static final int MAX_TIES_PER_CONTACT = 20;
    public static final double MIN_PEREMYCHKA_INTERVAL_MM = 300;

    private String id = UUID.randomUUID().toString();
    private String name = "";
    private String cabinetTypeId;
    private int rows;
    private int cols;
    /** Позиция левого верхнего угла экрана в сцене, мм. */
    private double posXMm;
    private double posYMm;
    /** Количество портов контроллера, доступных для расключения сигнала на этом экране. */
    private int signalPortCount = 8;
    /** Герцовка контента, Гц — влияет на реальную ёмкость порта контроллера в пикселях. */
    private int refreshRateHz = 60;
    /** Глубина цвета на канал, бит (8/10/12) — тоже влияет на ёмкость порта. */
    private int colorBitDepth = 8;

    /** Цвет чек-борда маски этого экрана (см. {@code ui.PixelGridRenderer}) — ОДИН на
     *  экран, применяется одинаково во ВСЕХ канвасах, где этот экран размещён (2026-08-13,
     *  баг-репорт: раньше цвет хранился per-{@code CanvasPlacement}, и один и тот же
     *  экран мог показывать разный цвет маски в разных канвасах — см. class-javadoc
     *  {@code CanvasPlacement} про историю этого поля). Меняется через
     *  {@code AppModel#setMaskColor}, не напрямую сеттером. */
    private MaskColorPreset background = MaskColorPreset.NORMAL;
    /** Своя пара цветов чек-борда (RGB, без альфы) — используется, только когда
     *  {@link #background} == {@link MaskColorPreset#CUSTOM} (2026-09-30, запрос
     *  пользователя). Хранятся и при переключении обратно на пресет, чтобы выбор не
     *  терялся; {@code null} — пара не задана. Так же, как и пресет, — свойство ЭКРАНА,
     *  одинаковое во всех канвасах. Меняются через {@code AppModel#setMaskCustomColors}. */
    private Integer maskColorA;
    private Integer maskColorB;

    /** Экран из кабинетов-«сеток» (2026-09-30, запрос пользователя: «маска в 2 раза
     *  выше») — маска экрана и ячейки кабинетов растягиваются по высоте в
     *  {@link #getMaskHeightMultiplier()} раз (см. {@code service.MaskGeometry}). Свойство
     *  ЭКРАНА (как цвет): одинаково во всех канвасах. false по умолчанию — старые проекты
     *  рисуются как раньше. На расчёты сигнала/питания не влияет. */
    private boolean maskMesh;
    /** Множитель высоты маски для экрана-сетки; по умолчанию 2 (решение D3 плана v2.6),
     *  минимум 1. Значение хранится и при выключенной сетке — включив её снова, пользователь
     *  получит прежний множитель. */
    private int maskHeightMultiplier = 2;

    /** Цветная метка зоны/площадки (v3.0, баг-репорт 2026-09-14) — только визуальная
     *  тонировка заливки на схеме сцены прерига, никак не влияет на расчёты; см.
     *  {@link ScreenTagColor}. {@code NONE} — метка не назначена (значение по
     *  умолчанию, старые проекты десериализуются с этим значением). */
    private ScreenTagColor tagColor = ScreenTagColor.NONE;

    /** Группа экранов сцены, в которую входит этот экран (см. {@link ScreenGroup},
     *  {@link Scene#getScreenGroups()}) — {@code null}: вне групп. Только
     *  организация дерева навигации, на расчёты не влияет. */
    private String groupId;

    /** Способ монтажа — влияет на применимость расчёта точек подвеса. */
    private ScreenMountType mountType = ScreenMountType.RIGGED;
    /** Свободные примечания к экрану — НЕ привязаны к способу монтажа (в отличие
     *  от {@link #riggingNotes}/{@link #structureNotes}, которые видны только при
     *  соответствующем {@link #mountType} и относятся к расчёту подвеса/наземного
     *  конструктива конкретно) — общее поле для чего угодно другого (баг-репорт:
     *  "для экранов сейчас негде писать примечания" — если экран смонтирован НЕ
     *  подвесом и не на конструктиве, писать было прямо некуда). Показывается в
     *  «Параметрах экрана» всегда, отдельно от точек подвеса/наземного конструктива. */
    private String notes;
    /** Количество точек подвеса — авторасчёт см. {@code service.RiggingCalc}/
     *  {@code ScreenLogic#suggestRiggingPoints}, либо вручную скорректировано
     *  пользователем под конкретную ферму/траверс. */
    private int riggingPointsCount = 0;
    private String riggingNotes;
    /** Минимальный требуемый коэффициент запаса прочности сертификации подъёмного
     *  оборудования (5:1 — типовой минимум для временного шоу-монтажа по PLASA/
     *  ESTA, 8:1+ — для стационарных/публичных инсталляций) — ТРЕБОВАНИЕ к тому,
     *  на что должно быть рассчитано выбранное оборудование (breaking strength ÷
     *  WLL), НЕ множитель, накручиваемый на вычисленную нагрузку поверх — WLL,
     *  указанный производителем/сертификатом, уже учитывает этот запас. Расчёт
     *  (см. {@code service.RiggingCalc#compute}) сравнивает нагрузку точки
     *  НАПРЯМУЮ с {@link #riggingHoistCapacityKg}, этот коэффициент — только
     *  напоминание/фильтр при выборе конкретной модели лебёдки/тали. */
    private double riggingSafetyFactorMin = 5.0;
    /** Грузоподъёмность (WLL, кг) реально выбранной лебёдки/тали — ОДНА модель на
     *  все точки подвеса этого экрана (типовая практика: одинаковое оборудование
     *  на всех точках одного экрана). null — не указана, расчёт покажет только
     *  нагрузку по точкам без проверки превышения. FALLBACK для проектов,
     *  сохранённых до появления {@link #riggingHoistTypeId} — если тот задан, он
     *  побеждает (см. {@code service.RiggingCalc#effectiveHoistCapacityKg}), это
     *  поле игнорируется, но НЕ стирается (позволяет откатиться, если библиотечная
     *  запись впоследствии удалена на сервере). */
    private Double riggingHoistCapacityKg;
    /** FK на {@code HoistType} общей библиотеки (см. RIGGING_CALC_NOTES.md) — по
     *  образцу {@link #cabinetTypeId}. null — оборудование не выбрано из каталога,
     *  используется {@link #riggingHoistCapacityKg} напрямую. */
    private String riggingHoistTypeId;

    /** Ферма подвеса (см. {@code service.TrussCalc}, RIGGING_CALC_NOTES.md) — FK на
     *  {@code TrussProfile} общей библиотеки (типоразмерный ряд длин сегментов). null —
     *  профиль не выбран, BOM фермы не считается, но геометрия (см. ниже) всё равно
     *  влияет на расстановку точек подвеса. */
    private String riggingTrussProfileId;
    /** Переопределение целевой длины фермы, мм — null/<=0 означает "авто" (см.
     *  {@code service.TrussCalc#suggestTrussLengthMm} — физическая ширина экрана). */
    private Double riggingTrussLengthMm;
    /** true — свес фермы за края экрана (или недостача, если ферма короче) делится
     *  поровну между левым и правым краем; false — левый отступ берётся из
     *  {@link #riggingTrussManualLeftOffsetMm} вручную. */
    private boolean riggingTrussSymmetricOffset = true;
    /** Ручной левый отступ фермы от левого края экрана, мм — используется только при
     *  {@link #riggingTrussSymmetricOffset} == false; положительное значение — ферма
     *  нависает левее края экрана. */
    private Double riggingTrussManualLeftOffsetMm;
    private String riggingTrussNotes;

    /** Наземный конструктив (см. {@code service.StructureCalc}, STRUCTURE_CALC_NOTES.md) —
     *  поля ниже осмысленны только при {@link #mountType} == STRUCTURE, тот же принцип, что
     *  и riggingXxx выше для RIGGED. Каждое число — авторасчитанный ДЕФОЛТ, который
     *  пользователь может напрямую переопределить (по явному требованию: сложные раскладки
     *  инженер чертит в Vectorworks и считает сам, калькулятор — только отправная точка). */
    private double structureTowerHeightMm = 3000;
    private int structureTowerCount = 0;
    private int structureVerticalFramesPerTower = 0;
    /** Число сегментов ЗАДНЕГО ряда (row=1) — Round 5, баг-репорт с фото реальной башни: с
     *  фронта видна ОДНА полноразмерная лестничная рама (передний ряд, {@code
     *  structureVerticalFramesPerTower}), задний ряд — короткий (~1-2м), просто опора для
     *  перемычек и выноса, НЕ полноразмерная вторая башня. Независим от переднего ряда, номинальная
     *  граница сетки для {@code service.ScreenLogic#regenerateStructureCells}. */
    private int structureBackRowSegments = 0;
    /** Число уровней перемычек (передний↔задний ряд внутри одной башни) по высоте — номинальная
     *  граница сетки для {@code service.ScreenLogic#regenerateStructureCells}, шаг между уровнями
     *  не хранится тут (Phase 2.2 — коэффициент 1.5 от высоты рамы, см. {@code service
     *  .StructureCalc#peremychkaIntervalMm}), только предложенное количество. */
    private int structurePeremychkaLevels = 0;
    /** Число ДОПОЛНИТЕЛЬНЫХ секций выноса базовой рамы под балласт (сверх обязательной секции
     *  0 — ядра под объёмом башни), каждая — ширина ОБЫЧНОЙ рамы (Round 16 — "короткая рама"
     *  как отдельный тип упразднена, см. {@code service.StructureCalc} class-javadoc, {@code
     *  ui.Structure3DPanel#computeGeometry}: перемычка/база/усилительные рамы делаются из того
     *  же {@link #structureFrameTypeId}, что и вертикальные рамы башни; количество реальных
     *  коротких рам, если инженер решит их использовать на месте, в модель не входит — только
     *  per-cell override конкретной ячейки, см. {@code StructureFrameCell#getFrameTypeId()}). */
    private int structureExtendedBaseSections = 0;
    /** «Вынос базы под балласт», мм — насколько дополнительно (сверх обязательного ядра под
     *  объёмом самой башни) базовая рама выступает вперёд-назад, чтобы под ней уместился
     *  нужный балласт (площадь опоры = рычаг устойчивости). Раньше здесь была НОМИНАЛЬНАЯ
     *  эвристика по высоте/ширине экрана ({@code StructureCalc#suggestExtendedBaseSections},
     *  удалена 2026-08-19) — по прямому указанию пользователя: "аппаратно не получается его
     *  просчитывать эффективно, будем указывать руками", заменяет прежний параметр «Шаг
     *  башен» в той же секции формы (тот, как выяснилось, реально ни на что не влиял — см.
     *  STRUCTURE_CALC_NOTES.md). {@link #structureExtendedBaseSections} (число реальных
     *  секций) теперь ВЫВОДИТСЯ из этого мм-значения делением на глубину модуля рамы, см.
     *  {@code AppModel#updateScreenStructure}. */
    private double structureBaseExtensionMm = 500;
    /** Коэффициент отношения требуемого веса балласта к суммарному весу отгружаемого экрана
     *  (см. {@code StructureCalc#compute}) — по прямому указанию пользователя: раньше было
     *  жёстко зашито 1:1 (коэффициент 1.0), но "в реальности хорошо если 6:10" — теперь
     *  редактируемый коэффициент вместо константы, дефолт 0.6 (6:10). */
    private double structureBallastRatio = 0.6;
    private String structureFrameTypeId;
    private String structureCupTypeId;
    private String structureBallastTypeId;
    /** Высота нижнего края экрана над землёй, мм — 0 = экран на земле. Влияет только на
     *  отображение в 3D (виден зазор между истинной землёй, на которой стоит основание башни,
     *  и приподнятым экраном) — см. {@code ui.Structure3DPanel}. НЕ участвует в проверке
     *  «высота башни строго меньше высоты экрана» (см. {@code service.StructureCalc#compute}) —
     *  та сравнивается с СОБСТВЕННОЙ высотой экрана, не с его положением над землёй. */
    private double structureScreenElevationMm;
    private String structureNotes;
    /** Форма экрана в плане для наземного конструктива (запрос 2026-10-01, см. {@link
     *  ScreenCurveType}, {@code service.StructureCurveMath}). {@code FLAT} по умолчанию —
     *  старые проекты без поля открываются прямыми и считаются как раньше. */
    private ScreenCurveType structureCurveType = ScreenCurveType.FLAT;
    /** Радиус изгиба к ЛИЦЕВОЙ поверхности экрана, мм — канонический параметр изгиба (по
     *  запросу 2026-10-01 пользователь может задавать изгиб И радиусом, И углом между соседними
     *  кабинетами; угол пересчитывается из радиуса {@code θ = 2·asin(w / 2R)}, поэтому
     *  хранится только радиус). Для {@code FLAT} не используется, но сохраняется — переключив
     *  форму обратно, пользователь получит прежний радиус. */
    private double structureCurveRadiusMm = DEFAULT_CURVE_RADIUS_MM;
    /** Изгиб задан УГЛОМ между кабинетами, а не радиусом — только для UI (показать то, что
     *  вводил пользователь), на расчёт не влияет: источник истины — {@link
     *  #structureCurveRadiusMm}. */
    private boolean structureCurveByAngle;
    private ScreenPath screenPath;
    private boolean prerigPlaced;
    public boolean isPrerigPlaced() { return prerigPlaced; }
    public void setPrerigPlaced(boolean value) { prerigPlaced = value; }
    public ScreenPath getScreenPath() { return screenPath; }
    public void setScreenPath(ScreenPath value) { screenPath = value; }
    /** Зазор между раздельными башнями, мм (запрос 2026-10-01, решение пользователя: у
     *  изогнутого экрана башни ВСЕГДА раздельные, с зазором от 0,5 м; у прямого 0 = прежняя
     *  «стена» с общими столбами, > 0 — тоже раздельные башни). 0 по умолчанию — старые
     *  проекты не меняются. Для изогнутого экрана расчёт использует не меньше
     *  {@code StructureCurveMath#MIN_TOWER_GAP_MM}, см. {@code StructureCurveMath#effectiveGapMm}. */
    private double structureTowerGapMm;
    /** Число БАШЕН (пар столбов) в раздельном режиме, 0 = авто (подбирается по ширине экрана,
     *  {@code StructureCurveMath#suggestTowerCount}). ОТДЕЛЬНОЕ поле, а не новое значение
     *  {@link #structureTowerCount}: то хранит число СТОЛБОВ (towerIndex ячеек) и в старых
     *  проектах трактуется именно так — в раздельном режиме {@code structureTowerCount}
     *  выводится как 2 × это число (см. {@code AppModel#updateScreenStructure}). */
    private int structureSeparateTowerCount;
    /** РУЧНАЯ расстановка башен (запрос 2026-10-22: «две башни встык под 90°, и сразу под любым
     *  углом»): вместо расчёта по форме экрана положение каждой башни берётся из {@link
     *  #structureTowerPlacements}. Всегда раздельные башни (пара столбов {@code 2k}/{@code 2k+1}),
     *  даже у прямого экрана с зазором 0 — см. {@code StructureCurveMath#separateTowers}. Включается
     *  через {@code AppModel#setStructureManualLayout}: текущая авто-раскладка копируется в список
     *  как стартовая. {@code false} по умолчанию — старые проекты считаются как раньше. */
    private boolean structureManualLayout;
    /** Стаканы между вертикальными рамами НЕ ставятся на всём экране (запрос 2026-10-22: «бывает что
     *  собираем без них»): верхняя рама стоит прямо на нижней, шаг рам равен высоте рамы (иначе —
     *  рама + стакан, 950 + 50 = 1 м). {@code false} по умолчанию — со стаканами, как собирают
     *  обычно. Отдельные стыки убираются через {@link #structureRemovedCups}. */
    private boolean structureWithoutCups;
    /** Связь «экран примыкает к другому под углом» (запрос 2026-10-22): поза этого экрана ВЫЧИСЛЯЕТСЯ от экрана
     *  {@link #structureAttachRefId} (сторона, угол между лицевыми поверхностями, загиб) и едет вместе с ним; ручная
     *  правка позы связь разрывает. {@code null} — экран стоит сам по себе. */
    private String structureAttachRefId;
    private boolean structureAttachRight = true;
    private double structureAttachAngleDeg = 90;
    private boolean structureAttachToward = true;
    /** Считать крепление (стяжки) между встык стоящими башнями — отдельная пометка, по умолчанию НЕТ (решение
     *  пользователя 2026-10-22): число стяжек в спецификации = стыки башен × стяжек на стык. */
    private boolean structureCountTies;
    /** Стяжек на один стык встык стоящих башен — РЕДАКТИРУЕМЫЙ параметр (запрос 2026-10-22; по умолчанию 2). */
    private int structureTiesPerContact = DEFAULT_TIES_PER_CONTACT;
    /** Интервал АВТО-расстановки перемычек, мм (запрос 2026-10-22): «Предварительный расчёт» ставит
     *  перемычки через этот шаг по высоте (1500, 3000, …), каждую — на ближайшую перекладину вертикальной
     *  рамы; руками перемычку можно поставить на любую перекладину (низ/середина/верх каждой рамы). По
     *  умолчанию 1500. */
    private double structurePeremychkaIntervalMm = DEFAULT_PEREMYCHKA_INTERVAL_MM;
    /** Номера перемычек {@link StructurePeremychkaCell#getLevelIndex()} — НОМЕРА ПЕРЕКЛАДИН
     *  ({@code рама·3 + 0 низ / 1 середина / 2 верх}), а не «уровень через 1,5 рамы» как в проектах до
     *  2026-10-22. {@code false} (поле в старом JSON нет) — записи в старом смысле, при первом обращении
     *  переводятся {@code ScreenLogic#migratePeremychkaToRungs}. */
    private boolean structurePeremychkaByRung;
    /** Узкие башни: рама горизонтальных элементов башни, отличная от стандартной (короткая 850), см.
     *  {@link StructureTowerWidth}. Пусто — все башни стандартной ширины. */
    private List<StructureTowerWidth> structureTowerWidths = new ArrayList<>();
    /** Стыки, на которых стакан убран вручную (ПКМ по стакану в 3D), см. {@link StructureCupRemoval}. */
    private List<StructureCupRemoval> structureRemovedCups = new ArrayList<>();
    /** Положения башен в ручном режиме (по одной записи на башню, {@code towerIndex} 0..n−1),
     *  в системе координат ЭКРАНА — см. {@link StructureTowerPlacement}. В авто-режиме не читается. */
    private List<StructureTowerPlacement> structureTowerPlacements = new ArrayList<>();
    /** Поза ЭКРАНА в плане конструктива ГРУППЫ экранов (вид сверху, система группы: x вправо, z к
     *  зрителю): {@code (structurePoseXMm, structurePoseZMm)} — где стоит начало координат экрана
     *  (левая точка лицевой поверхности), {@code structurePoseYawDeg} — поворот экрана вокруг
     *  вертикали (знак как у {@code glRotate(yaw, 0, 1, 0)}). Нужна только конструктиву: сигнал,
     *  питание, маски и сетка «Сцены» от неё не зависят ({@link #posXMm} — это положение на
     *  канвасе сцены, не здесь). У одиночного экрана всегда 0 — экран в центре своей системы. */
    private double structurePoseXMm;
    private double structurePoseZMm;
    private double structurePoseYawDeg;
    /** Реально существующие вертикальные сегменты/перемычки/секции базовых рам конструктива
     *  (Phase 2 — интерактивный 3D-редактор, Phase 2.1 — объёмная башня, см.
     *  STRUCTURE_CALC_NOTES.md) — источник истины о том, что физически стоит,
     *  structureTowerCount/VerticalFramesPerTower/PeremychkaLevels/ExtendedBaseSections выше
     *  остаются НОМИНАЛЬНЫМИ границами сетки для «Рассчитать конструктив» (см.
     *  {@code service.ScreenLogic#regenerateStructureCells}), а не однородной формулой
     *  количества — тот же принцип, что {@link #cabinets} для формы экрана. Меняются через
     *  {@code AppModel#toggleStructureFrameCell}/{@code toggleStructurePeremychkaCell}/
     *  {@code toggleStructureBaseFrameSection}, не напрямую сеттером. */
    private List<StructureFrameCell> structureFrameCells = new ArrayList<>();
    private List<StructurePeremychkaCell> structurePeremychkaCells = new ArrayList<>();
    private List<StructureBaseFrameCell> structureBaseFrameCells = new ArrayList<>();

    /** Напольный каркас ({@link ScreenMountType#FLOOR}, {@code service.FloorCalc}, запрос
     *  2026-10-01): сколько «зубов» (фиксаторов кабинета к раме) ставится на один опёртый
     *  кабинет — настройка ПОЛЬЗОВАТЕЛЯ на экран, 2..4 (по умолчанию 4, зажим в сеттере и
     *  геттере — старый JSON без поля или с мусорным значением открывается с корректным
     *  числом). Тип рамы и стакана для пола — НЕ отдельные поля: переиспользуются {@link
     *  #structureFrameTypeId}/{@link #structureCupTypeId} (это те же самые библиотечные
     *  записи, что и у наземного конструктива; у экрана одновременно действует только один
     *  способ монтажа, так что конфликта нет), а защищённое удаление/перенос ссылок
     *  библиотеки ({@code AppModel#isStructureFrameTypeReferenced}) работает для пола без
     *  единой правки. */
    private int floorTeethPerCabinet = 4;

    /** Рамы напольного каркаса (запрос 2026-10-01 — 3D-редактор пола, см. {@link FloorFrameCell}
     *  и раздел «Напольный каркас» в STRUCTURE_CALC_NOTES.md). Пустой список (старые проекты,
     *  экран ещё не считали) = «только автоматическая расстановка», как было до редактора;
     *  заполняется при «Рассчитать пол» ({@code AppModel#updateScreenFloor}) и правках в 3D
     *  ({@code AppModel#toggleFloorFrameCell}), не напрямую сеттером. */
    private List<FloorFrameCell> floorFrameCells = new ArrayList<>();

    /** Контроллеры, обслуживающие экран (может быть несколько). Если список не пуст,
     *  суммарное число их портов определяет доступные порты сигнала вместо signalPortCount. */
    private List<ControllerInstance> controllers = new ArrayList<>();

    private List<CabinetInstance> cabinets = new ArrayList<>();
    private List<PowerChain> powerChains = new ArrayList<>();
    private List<SignalChain> signalChains = new ArrayList<>();

    /** Модульный экран (docs/receiver-cards/PLAN.md, 4.2). «Модуль» — ячейка, чей эффективный тип кабинета имеет
     *  флаг {@code receiverCardSeparate}; сам набор модулей в данных не хранится (вычисляется из типов ячеек), хранятся
     *  только назначения. Приёмные карты экрана: каждый модуль — максимум в одной карте. Старые проекты (поля нет в
     *  JSON) открываются с пустым списком — Jackson оставляет значение инициализатора. */
    private List<ReceiverCardInstance> receiverCards = new ArrayList<>();
    /** Шаблон нумерации модулей в картах — один на весь экран (решение D7). */
    private ModuleNumberingPattern moduleNumbering = new ModuleNumberingPattern();
    /** Блоки питания экрана: каждый модуль — максимум в одном блоке. */
    private List<PowerSupplyInstance> powerSupplies = new ArrayList<>();
    /** Области, разбитые на блоки питания автоматически (нужны для пересчёта при смене типа блока, D19). */
    private List<PowerAutoArea> powerAutoAreas = new ArrayList<>();

    public Screen() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCabinetTypeId() {
        return cabinetTypeId;
    }

    public void setCabinetTypeId(String cabinetTypeId) {
        this.cabinetTypeId = cabinetTypeId;
    }

    public int getRows() {
        return rows;
    }

    public void setRows(int rows) {
        this.rows = rows;
    }

    public int getCols() {
        return cols;
    }

    public void setCols(int cols) {
        this.cols = cols;
    }

    public double getPosXMm() {
        return posXMm;
    }

    public void setPosXMm(double posXMm) {
        this.posXMm = posXMm;
    }

    public double getPosYMm() {
        return posYMm;
    }

    public void setPosYMm(double posYMm) {
        this.posYMm = posYMm;
    }

    public int getSignalPortCount() {
        return signalPortCount;
    }

    public void setSignalPortCount(int signalPortCount) {
        this.signalPortCount = signalPortCount;
    }

    public int getRefreshRateHz() {
        return refreshRateHz;
    }

    public void setRefreshRateHz(int refreshRateHz) {
        this.refreshRateHz = refreshRateHz;
    }

    public int getColorBitDepth() {
        return colorBitDepth;
    }

    public void setColorBitDepth(int colorBitDepth) {
        this.colorBitDepth = colorBitDepth;
    }

    public MaskColorPreset getBackground() {
        return background != null ? background : MaskColorPreset.NORMAL;
    }

    public void setBackground(MaskColorPreset background) {
        this.background = background != null ? background : MaskColorPreset.NORMAL;
    }

    public Integer getMaskColorA() {
        return maskColorA;
    }

    public void setMaskColorA(Integer maskColorA) {
        this.maskColorA = maskColorA;
    }

    public Integer getMaskColorB() {
        return maskColorB;
    }

    public void setMaskColorB(Integer maskColorB) {
        this.maskColorB = maskColorB;
    }

    /** Цвет клетки чек-борда по чётности (rowIndex + colIndex) % 2 — ЕДИНСТВЕННЫЙ способ
     *  получить его (рендер масок, 3D): учитывает и пресет, и собственную пару
     *  ({@link MaskColorPreset#CUSTOM}); без пары CUSTOM ведёт себя как «Обычный». */
    @JsonIgnore
    public java.awt.Color maskColor(int parity) {
        MaskColorPreset bg = getBackground();
        if (bg == MaskColorPreset.CUSTOM) {
            Integer rgb = parity == 0 ? maskColorA : maskColorB;
            if (rgb != null) {
                return new java.awt.Color(rgb & 0xFFFFFF);
            }
        }
        return bg.color(parity);
    }

    public boolean isMaskMesh() {
        return maskMesh;
    }

    public void setMaskMesh(boolean maskMesh) {
        this.maskMesh = maskMesh;
    }

    public int getMaskHeightMultiplier() {
        return maskHeightMultiplier;
    }

    public void setMaskHeightMultiplier(int maskHeightMultiplier) {
        this.maskHeightMultiplier = Math.max(1, maskHeightMultiplier);
    }

    /** Фактический множитель высоты маски: 1 для обычного экрана, {@link
     *  #getMaskHeightMultiplier()} для экрана-сетки. Старый JSON без поля даёт 2 (дефолт
     *  поля), а при {@code maskHeightMultiplier: 0} — защита {@code max(1, …)}. */
    @JsonIgnore
    public int effectiveMaskHeightMultiplier() {
        return maskMesh ? Math.max(1, maskHeightMultiplier) : 1;
    }

    public ScreenTagColor getTagColor() {
        return tagColor != null ? tagColor : ScreenTagColor.NONE;
    }

    public void setTagColor(ScreenTagColor tagColor) {
        this.tagColor = tagColor != null ? tagColor : ScreenTagColor.NONE;
    }

    public String getGroupId() {
        return groupId;
    }

    public void setGroupId(String groupId) {
        this.groupId = groupId;
    }

    public ScreenMountType getMountType() {
        return mountType;
    }

    public void setMountType(ScreenMountType mountType) {
        this.mountType = mountType;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public int getRiggingPointsCount() {
        return riggingPointsCount;
    }

    public void setRiggingPointsCount(int riggingPointsCount) {
        this.riggingPointsCount = riggingPointsCount;
    }

    public String getRiggingNotes() {
        return riggingNotes;
    }

    public void setRiggingNotes(String riggingNotes) {
        this.riggingNotes = riggingNotes;
    }

    public double getRiggingSafetyFactorMin() {
        return riggingSafetyFactorMin > 0 ? riggingSafetyFactorMin : 5.0;
    }

    public void setRiggingSafetyFactorMin(double riggingSafetyFactorMin) {
        this.riggingSafetyFactorMin = riggingSafetyFactorMin > 0 ? riggingSafetyFactorMin : 5.0;
    }

    public Double getRiggingHoistCapacityKg() {
        return riggingHoistCapacityKg;
    }

    public void setRiggingHoistCapacityKg(Double riggingHoistCapacityKg) {
        this.riggingHoistCapacityKg = riggingHoistCapacityKg;
    }

    public String getRiggingHoistTypeId() {
        return riggingHoistTypeId;
    }

    public void setRiggingHoistTypeId(String riggingHoistTypeId) {
        this.riggingHoistTypeId = riggingHoistTypeId;
    }

    public String getRiggingTrussProfileId() {
        return riggingTrussProfileId;
    }

    public void setRiggingTrussProfileId(String riggingTrussProfileId) {
        this.riggingTrussProfileId = riggingTrussProfileId;
    }

    public Double getRiggingTrussLengthMm() {
        return riggingTrussLengthMm;
    }

    public void setRiggingTrussLengthMm(Double riggingTrussLengthMm) {
        this.riggingTrussLengthMm = riggingTrussLengthMm;
    }

    public boolean isRiggingTrussSymmetricOffset() {
        return riggingTrussSymmetricOffset;
    }

    public void setRiggingTrussSymmetricOffset(boolean riggingTrussSymmetricOffset) {
        this.riggingTrussSymmetricOffset = riggingTrussSymmetricOffset;
    }

    public Double getRiggingTrussManualLeftOffsetMm() {
        return riggingTrussManualLeftOffsetMm;
    }

    public void setRiggingTrussManualLeftOffsetMm(Double riggingTrussManualLeftOffsetMm) {
        this.riggingTrussManualLeftOffsetMm = riggingTrussManualLeftOffsetMm;
    }

    public String getRiggingTrussNotes() {
        return riggingTrussNotes;
    }

    public void setRiggingTrussNotes(String riggingTrussNotes) {
        this.riggingTrussNotes = riggingTrussNotes;
    }

    public double getStructureTowerHeightMm() {
        return structureTowerHeightMm;
    }

    public void setStructureTowerHeightMm(double structureTowerHeightMm) {
        this.structureTowerHeightMm = structureTowerHeightMm;
    }

    public int getStructureTowerCount() {
        return structureTowerCount;
    }

    public void setStructureTowerCount(int structureTowerCount) {
        this.structureTowerCount = Math.max(0, structureTowerCount);
    }

    public int getStructureVerticalFramesPerTower() {
        return structureVerticalFramesPerTower;
    }

    public void setStructureVerticalFramesPerTower(int structureVerticalFramesPerTower) {
        this.structureVerticalFramesPerTower = Math.max(0, structureVerticalFramesPerTower);
    }

    public int getStructureBackRowSegments() {
        return structureBackRowSegments;
    }

    public void setStructureBackRowSegments(int structureBackRowSegments) {
        this.structureBackRowSegments = Math.max(0, structureBackRowSegments);
    }

    public int getStructurePeremychkaLevels() {
        return structurePeremychkaLevels;
    }

    public void setStructurePeremychkaLevels(int structurePeremychkaLevels) {
        this.structurePeremychkaLevels = Math.max(0, structurePeremychkaLevels);
    }

    public int getStructureExtendedBaseSections() {
        return structureExtendedBaseSections;
    }

    public void setStructureExtendedBaseSections(int structureExtendedBaseSections) {
        this.structureExtendedBaseSections = Math.max(0, structureExtendedBaseSections);
    }

    public double getStructureBaseExtensionMm() {
        return structureBaseExtensionMm;
    }

    public void setStructureBaseExtensionMm(double structureBaseExtensionMm) {
        this.structureBaseExtensionMm = Math.max(0, structureBaseExtensionMm);
    }

    public double getStructureBallastRatio() {
        return structureBallastRatio > 0 ? structureBallastRatio : 0.6;
    }

    public void setStructureBallastRatio(double structureBallastRatio) {
        this.structureBallastRatio = structureBallastRatio > 0 ? structureBallastRatio : 0.6;
    }

    public String getStructureFrameTypeId() {
        return structureFrameTypeId;
    }

    public void setStructureFrameTypeId(String structureFrameTypeId) {
        this.structureFrameTypeId = structureFrameTypeId;
    }

    public String getStructureCupTypeId() {
        return structureCupTypeId;
    }

    public void setStructureCupTypeId(String structureCupTypeId) {
        this.structureCupTypeId = structureCupTypeId;
    }

    public String getStructureBallastTypeId() {
        return structureBallastTypeId;
    }

    public void setStructureBallastTypeId(String structureBallastTypeId) {
        this.structureBallastTypeId = structureBallastTypeId;
    }

    public double getStructureScreenElevationMm() {
        return structureScreenElevationMm;
    }

    public void setStructureScreenElevationMm(double structureScreenElevationMm) {
        this.structureScreenElevationMm = Math.max(0, structureScreenElevationMm);
    }

    public String getStructureNotes() {
        return structureNotes;
    }

    public void setStructureNotes(String structureNotes) {
        this.structureNotes = structureNotes;
    }

    public ScreenCurveType getStructureCurveType() {
        return structureCurveType != null ? structureCurveType : ScreenCurveType.FLAT;
    }

    public void setStructureCurveType(ScreenCurveType structureCurveType) {
        this.structureCurveType = structureCurveType != null ? structureCurveType : ScreenCurveType.FLAT;
    }

    /** Мусорное/нулевое значение в JSON — радиус по умолчанию, а не деление на ноль в расчёте. */
    public double getStructureCurveRadiusMm() {
        return structureCurveRadiusMm > 0 && Double.isFinite(structureCurveRadiusMm)
                ? structureCurveRadiusMm : DEFAULT_CURVE_RADIUS_MM;
    }

    public void setStructureCurveRadiusMm(double structureCurveRadiusMm) {
        this.structureCurveRadiusMm = structureCurveRadiusMm > 0 && Double.isFinite(structureCurveRadiusMm)
                ? structureCurveRadiusMm : DEFAULT_CURVE_RADIUS_MM;
    }

    public boolean isStructureCurveByAngle() {
        return structureCurveByAngle;
    }

    public void setStructureCurveByAngle(boolean structureCurveByAngle) {
        this.structureCurveByAngle = structureCurveByAngle;
    }

    public double getStructureTowerGapMm() {
        return structureTowerGapMm;
    }

    public void setStructureTowerGapMm(double structureTowerGapMm) {
        this.structureTowerGapMm = Double.isFinite(structureTowerGapMm) ? Math.max(0, structureTowerGapMm) : 0;
    }

    public int getStructureSeparateTowerCount() {
        return structureSeparateTowerCount;
    }

    public void setStructureSeparateTowerCount(int structureSeparateTowerCount) {
        this.structureSeparateTowerCount = Math.max(0, structureSeparateTowerCount);
    }

    public boolean isStructureManualLayout() {
        return structureManualLayout;
    }

    public void setStructureManualLayout(boolean structureManualLayout) {
        this.structureManualLayout = structureManualLayout;
    }

    public double getStructurePeremychkaIntervalMm() {
        return structurePeremychkaIntervalMm >= MIN_PEREMYCHKA_INTERVAL_MM
                ? structurePeremychkaIntervalMm : DEFAULT_PEREMYCHKA_INTERVAL_MM;
    }

    public void setStructurePeremychkaIntervalMm(double mm) {
        this.structurePeremychkaIntervalMm = mm >= MIN_PEREMYCHKA_INTERVAL_MM ? mm : DEFAULT_PEREMYCHKA_INTERVAL_MM;
    }

    public boolean isStructurePeremychkaByRung() {
        return structurePeremychkaByRung;
    }

    public void setStructurePeremychkaByRung(boolean structurePeremychkaByRung) {
        this.structurePeremychkaByRung = structurePeremychkaByRung;
    }

    public String getStructureAttachRefId() {
        return structureAttachRefId;
    }

    public void setStructureAttachRefId(String id) {
        this.structureAttachRefId = id;
    }

    public boolean isStructureAttachRight() {
        return structureAttachRight;
    }

    public void setStructureAttachRight(boolean right) {
        this.structureAttachRight = right;
    }

    public double getStructureAttachAngleDeg() {
        return structureAttachAngleDeg;
    }

    public void setStructureAttachAngleDeg(double deg) {
        this.structureAttachAngleDeg = deg;
    }

    public boolean isStructureAttachToward() {
        return structureAttachToward;
    }

    public void setStructureAttachToward(boolean toward) {
        this.structureAttachToward = toward;
    }

    public int getStructureTiesPerContact() {
        return structureTiesPerContact >= 1 ? structureTiesPerContact : DEFAULT_TIES_PER_CONTACT;
    }

    public void setStructureTiesPerContact(int n) {
        this.structureTiesPerContact = Math.max(1, Math.min(MAX_TIES_PER_CONTACT, n));
    }

    public boolean isStructureCountTies() {
        return structureCountTies;
    }

    public void setStructureCountTies(boolean structureCountTies) {
        this.structureCountTies = structureCountTies;
    }

    public boolean isStructureWithoutCups() {
        return structureWithoutCups;
    }

    public void setStructureWithoutCups(boolean structureWithoutCups) {
        this.structureWithoutCups = structureWithoutCups;
    }

    public List<StructureTowerWidth> getStructureTowerWidths() {
        return structureTowerWidths;
    }

    public void setStructureTowerWidths(List<StructureTowerWidth> structureTowerWidths) {
        this.structureTowerWidths = structureTowerWidths != null ? structureTowerWidths : new ArrayList<>();
    }

    /** Рама ширины башни {@code tower} или {@code null} (стандартная). */
    public String towerWidthFrameTypeOf(int tower) {
        for (StructureTowerWidth w : structureTowerWidths) {
            if (w.getTowerIndex() == tower) {
                return w.getFrameTypeId();
            }
        }
        return null;
    }

    public List<StructureCupRemoval> getStructureRemovedCups() {
        return structureRemovedCups;
    }

    public void setStructureRemovedCups(List<StructureCupRemoval> structureRemovedCups) {
        this.structureRemovedCups = structureRemovedCups != null ? structureRemovedCups : new ArrayList<>();
    }

    public List<StructureTowerPlacement> getStructureTowerPlacements() {
        return structureTowerPlacements;
    }

    public void setStructureTowerPlacements(List<StructureTowerPlacement> structureTowerPlacements) {
        this.structureTowerPlacements = structureTowerPlacements != null
                ? structureTowerPlacements : new ArrayList<>();
    }

    /** Положение башни {@code towerIndex} в ручной расстановке или {@code null}, если записи нет. */
    public StructureTowerPlacement towerPlacementOf(int towerIndex) {
        for (StructureTowerPlacement p : structureTowerPlacements) {
            if (p.getTowerIndex() == towerIndex) {
                return p;
            }
        }
        return null;
    }

    public double getStructurePoseXMm() {
        return structurePoseXMm;
    }

    public void setStructurePoseXMm(double structurePoseXMm) {
        this.structurePoseXMm = structurePoseXMm;
    }

    public double getStructurePoseZMm() {
        return structurePoseZMm;
    }

    public void setStructurePoseZMm(double structurePoseZMm) {
        this.structurePoseZMm = structurePoseZMm;
    }

    public double getStructurePoseYawDeg() {
        return structurePoseYawDeg;
    }

    public void setStructurePoseYawDeg(double structurePoseYawDeg) {
        this.structurePoseYawDeg = structurePoseYawDeg;
    }

    public List<StructureFrameCell> getStructureFrameCells() {
        return structureFrameCells;
    }

    public void setStructureFrameCells(List<StructureFrameCell> structureFrameCells) {
        this.structureFrameCells = structureFrameCells != null ? structureFrameCells : new ArrayList<>();
    }

    public List<StructurePeremychkaCell> getStructurePeremychkaCells() {
        return structurePeremychkaCells;
    }

    public void setStructurePeremychkaCells(List<StructurePeremychkaCell> structurePeremychkaCells) {
        this.structurePeremychkaCells = structurePeremychkaCells != null ? structurePeremychkaCells : new ArrayList<>();
    }

    public List<StructureBaseFrameCell> getStructureBaseFrameCells() {
        return structureBaseFrameCells;
    }

    public void setStructureBaseFrameCells(List<StructureBaseFrameCell> structureBaseFrameCells) {
        this.structureBaseFrameCells = structureBaseFrameCells != null ? structureBaseFrameCells : new ArrayList<>();
    }

    public int getFloorTeethPerCabinet() {
        return clampFloorTeeth(floorTeethPerCabinet);
    }

    public void setFloorTeethPerCabinet(int floorTeethPerCabinet) {
        this.floorTeethPerCabinet = clampFloorTeeth(floorTeethPerCabinet);
    }

    public List<FloorFrameCell> getFloorFrameCells() {
        return floorFrameCells;
    }

    public void setFloorFrameCells(List<FloorFrameCell> floorFrameCells) {
        this.floorFrameCells = floorFrameCells != null ? floorFrameCells : new ArrayList<>();
    }

    /** Та же граница 2..4, что {@code service.FloorCalc#clampTeeth} — продублирована здесь,
     *  чтобы модель не зависела от сервисного слоя. */
    private static int clampFloorTeeth(int v) {
        return Math.max(2, Math.min(4, v));
    }

    public List<ControllerInstance> getControllers() {
        return controllers;
    }

    public void setControllers(List<ControllerInstance> controllers) {
        this.controllers = controllers;
    }

    public List<CabinetInstance> getCabinets() {
        return cabinets;
    }

    public void setCabinets(List<CabinetInstance> cabinets) {
        this.cabinets = cabinets;
    }

    public List<PowerChain> getPowerChains() {
        return powerChains;
    }

    public void setPowerChains(List<PowerChain> powerChains) {
        this.powerChains = powerChains;
    }

    public List<SignalChain> getSignalChains() {
        return signalChains;
    }

    public void setSignalChains(List<SignalChain> signalChains) {
        this.signalChains = signalChains;
    }

    public List<ReceiverCardInstance> getReceiverCards() {
        return receiverCards;
    }

    public void setReceiverCards(List<ReceiverCardInstance> receiverCards) {
        this.receiverCards = receiverCards != null ? receiverCards : new ArrayList<>();
    }

    public ModuleNumberingPattern getModuleNumbering() {
        return moduleNumbering != null ? moduleNumbering : new ModuleNumberingPattern();
    }

    public void setModuleNumbering(ModuleNumberingPattern moduleNumbering) {
        this.moduleNumbering = moduleNumbering != null ? moduleNumbering : new ModuleNumberingPattern();
    }

    public List<PowerSupplyInstance> getPowerSupplies() {
        return powerSupplies;
    }

    public void setPowerSupplies(List<PowerSupplyInstance> powerSupplies) {
        this.powerSupplies = powerSupplies != null ? powerSupplies : new ArrayList<>();
    }

    public List<PowerAutoArea> getPowerAutoAreas() {
        return powerAutoAreas;
    }

    public void setPowerAutoAreas(List<PowerAutoArea> powerAutoAreas) {
        this.powerAutoAreas = powerAutoAreas != null ? powerAutoAreas : new ArrayList<>();
    }

    // ---- вспомогательное ----

    @JsonIgnore
    public ReceiverCardInstance receiverCardById(String cardId) {
        for (ReceiverCardInstance c : receiverCards) {
            if (c.getId().equals(cardId)) {
                return c;
            }
        }
        return null;
    }

    @JsonIgnore
    public PowerSupplyInstance powerSupplyById(String supplyId) {
        for (PowerSupplyInstance p : powerSupplies) {
            if (p.getId().equals(supplyId)) {
                return p;
            }
        }
        return null;
    }

    @JsonIgnore
    public CabinetInstance cabinetById(String cabId) {
        for (CabinetInstance c : cabinets) {
            if (c.getId().equals(cabId)) {
                return c;
            }
        }
        return null;
    }

    @JsonIgnore
    public CabinetInstance cabinetAt(int row, int col) {
        for (CabinetInstance c : cabinets) {
            if (c.getRowIndex() == row && c.getColIndex() == col) {
                return c;
            }
        }
        return null;
    }

    public Screen copy() {
        Screen s = new Screen();
        s.id = id;
        s.name = name;
        s.cabinetTypeId = cabinetTypeId;
        s.rows = rows;
        s.cols = cols;
        s.posXMm = posXMm;
        s.posYMm = posYMm;
        s.signalPortCount = signalPortCount;
        s.refreshRateHz = refreshRateHz;
        s.colorBitDepth = colorBitDepth;
        s.background = background;
        s.maskColorA = maskColorA;
        s.maskColorB = maskColorB;
        s.maskMesh = maskMesh;
        s.maskHeightMultiplier = maskHeightMultiplier;
        s.tagColor = tagColor;
        s.groupId = groupId;
        s.mountType = mountType;
        s.notes = notes;
        s.riggingPointsCount = riggingPointsCount;
        s.riggingNotes = riggingNotes;
        s.riggingSafetyFactorMin = riggingSafetyFactorMin;
        s.riggingHoistCapacityKg = riggingHoistCapacityKg;
        s.riggingHoistTypeId = riggingHoistTypeId;
        s.riggingTrussProfileId = riggingTrussProfileId;
        s.riggingTrussLengthMm = riggingTrussLengthMm;
        s.riggingTrussSymmetricOffset = riggingTrussSymmetricOffset;
        s.riggingTrussManualLeftOffsetMm = riggingTrussManualLeftOffsetMm;
        s.riggingTrussNotes = riggingTrussNotes;
        s.structureTowerHeightMm = structureTowerHeightMm;
        s.structureTowerCount = structureTowerCount;
        s.structureVerticalFramesPerTower = structureVerticalFramesPerTower;
        s.structureBackRowSegments = structureBackRowSegments;
        s.structurePeremychkaLevels = structurePeremychkaLevels;
        s.structureExtendedBaseSections = structureExtendedBaseSections;
        s.structureBaseExtensionMm = structureBaseExtensionMm;
        s.structureBallastRatio = structureBallastRatio;
        s.structureFrameTypeId = structureFrameTypeId;
        s.structureCupTypeId = structureCupTypeId;
        s.structureBallastTypeId = structureBallastTypeId;
        s.structureScreenElevationMm = structureScreenElevationMm;
        s.structureNotes = structureNotes;
        s.structureCurveType = structureCurveType;
        s.structureCurveRadiusMm = structureCurveRadiusMm;
        s.structureCurveByAngle = structureCurveByAngle;
        s.screenPath = screenPath;
        s.prerigPlaced = prerigPlaced;
        s.structureTowerGapMm = structureTowerGapMm;
        s.structureSeparateTowerCount = structureSeparateTowerCount;
        s.structureManualLayout = structureManualLayout;
        s.structureWithoutCups = structureWithoutCups;
        s.structureAttachRefId = structureAttachRefId;
        s.structureAttachRight = structureAttachRight;
        s.structureAttachAngleDeg = structureAttachAngleDeg;
        s.structureAttachToward = structureAttachToward;
        s.structureCountTies = structureCountTies;
        s.structureTiesPerContact = structureTiesPerContact;
        s.structurePeremychkaIntervalMm = structurePeremychkaIntervalMm;
        s.structurePeremychkaByRung = structurePeremychkaByRung;
        s.structureTowerWidths = new ArrayList<>();
        for (StructureTowerWidth w : structureTowerWidths) {
            s.structureTowerWidths.add(w.copy());
        }
        s.structureRemovedCups = new ArrayList<>();
        for (StructureCupRemoval r : structureRemovedCups) {
            s.structureRemovedCups.add(r.copy());
        }
        s.structureTowerPlacements = new ArrayList<>();
        for (StructureTowerPlacement p : structureTowerPlacements) {
            s.structureTowerPlacements.add(p.copy());
        }
        s.structurePoseXMm = structurePoseXMm;
        s.structurePoseZMm = structurePoseZMm;
        s.structurePoseYawDeg = structurePoseYawDeg;
        s.structureFrameCells = new ArrayList<>();
        for (StructureFrameCell c : structureFrameCells) {
            // Баг-репорт (найден при переносе на объёмную башню): 2-арг конструктор не сохранял
            // hidden -- undo-снимок/черновая копия (см. calculateStructure()) молча "возвращали"
            // все убранные пользователем ячейки. Копируем через сеттер, чтобы hidden выжил.
            StructureFrameCell copy = new StructureFrameCell(c.getTowerIndex(), c.getRow(), c.getSegmentIndex());
            copy.setHidden(c.isHidden());
            copy.setFrameTypeId(c.getFrameTypeId());
            s.structureFrameCells.add(copy);
        }
        s.structurePeremychkaCells = new ArrayList<>();
        for (StructurePeremychkaCell c : structurePeremychkaCells) {
            StructurePeremychkaCell copy = new StructurePeremychkaCell(c.getTowerIndex(), c.getRow(), c.getLevelIndex());
            copy.setHidden(c.isHidden());
            s.structurePeremychkaCells.add(copy);
        }
        s.structureBaseFrameCells = new ArrayList<>();
        for (StructureBaseFrameCell c : structureBaseFrameCells) {
            StructureBaseFrameCell copy = new StructureBaseFrameCell(c.getTowerIndex(), c.getSectionIndex());
            copy.setHidden(c.isHidden());
            s.structureBaseFrameCells.add(copy);
        }
        s.floorTeethPerCabinet = floorTeethPerCabinet;
        // Глубокая копия с hidden/manual — тот же урок, что у structureFrameCells выше:
        // поверхностная копия делила бы записи между снимком отмены и живым экраном.
        s.floorFrameCells = new ArrayList<>();
        for (FloorFrameCell c : floorFrameCells) {
            s.floorFrameCells.add(c.copy());
        }
        s.controllers = new ArrayList<>();
        for (ControllerInstance c : controllers) {
            s.controllers.add(c.copy());
        }
        s.cabinets = new ArrayList<>();
        for (CabinetInstance c : cabinets) {
            s.cabinets.add(c.copy());
        }
        // Карты и блоки модульного экрана — глубокие копии: снимок отмены не должен делить записи с живым экраном.
        s.receiverCards = new ArrayList<>();
        for (ReceiverCardInstance c : receiverCards) {
            s.receiverCards.add(c.copy());
        }
        s.moduleNumbering = getModuleNumbering().copy();
        s.powerSupplies = new ArrayList<>();
        for (PowerSupplyInstance p : powerSupplies) {
            s.powerSupplies.add(p.copy());
        }
        s.powerAutoAreas = new ArrayList<>();
        for (PowerAutoArea a : powerAutoAreas) {
            s.powerAutoAreas.add(a.copy());
        }
        // powerChains/signalChains НЕ копируются здесь — цепочки хранятся на уровне
        // сцены, а не экрана (см. Task #78); эти поля на Screen остаются только для
        // чтения СТАРЫХ файлов проектов (миграция в WorkspaceStore переносит их на
        // сцену при загрузке), копия экрана (используется для undo-снимка) их больше
        // не касается — AppModel.undo() снимает/восстанавливает цепочки сцены отдельно.
        return s;
    }
}
