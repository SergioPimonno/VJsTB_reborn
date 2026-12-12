package com.vjstb.ledscheme.settings;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.vjstb.ledscheme.model.InterfaceRole;

/**
 * Профиль пользовательских настроек: цвета интерфейса (переопределяют встроенную
 * палитру, null-поля = использовать встроенное значение) и запомненные позиции
 * перетаскиваемых разделителей раскладки этапов (доля [0..1], по ключу раздела).
 */
public class UserProfile {

    /** Обозначение номера модуля по умолчанию — просто число (D14). */
    public static final String DEFAULT_MODULE_NUMBER_FORMAT = "{n}";

    private String id = UUID.randomUUID().toString();
    private String name = "По умолчанию";

    private Integer phase1Color;
    private Integer phase2Color;
    private Integer phase3Color;
    private Integer phaseNoneColor;
    private Integer accentColor;
    /** Цвет «Приёмные карты» (null — встроенный, см. {@code Palette.RECEIVER_CARD}). */
    private Integer receiverCardColor;
    /** RGB for free diagram sockets. Missing values use the built-in directional colours. */
    private Integer schemaInputSocketColor;
    private Integer schemaOutputSocketColor;
    private List<Integer> signalColors;
    /** Свои цвета ролей гнёзд для новых/непереопределённых связей на общей схеме.
     *  Пусто у существующих профилей — используются цвета пресета оформления. */
    private Map<InterfaceRole, Integer> schemaRoleLineColors;
    /** «Недавние» цвета линии (см. {@code RecentColorsChooserPanel}) — ОБЩИЙ список
     *  для всех мест, что красят "линии" (цепочки питания/сигнала, связи общей
     *  схемы, связи сетевого менеджера), в порядке "последний выбранный — первый".
     *  Раньше жил только в статическом поле процесса и не переживал перезапуск
     *  (баг-репорт: "палитру нужно сохранять между перезапусками" — про
     *  переопределение цветов линий соединений/цепочек расключения, не про типы
     *  кабинетов) — эта утилита именно чтобы не подбирать один и тот же оттенок
     *  заново для каждой новой линии того же типа сигнала/номинала. {@code null}
     *  у старого профиля — то же самое, что пустой список. */
    private List<Integer> recentLineColors;

    /** «Недавние» цвета ПАР МАСОК (2026-09-30, запрос пользователя: «механизм палитры из
     *  общих схем, но память цветов масок — отдельная») — тот же принцип, что и
     *  {@link #recentLineColors}, но свой список: цвета шахматки масок и цвета линий схем
     *  не смешиваются. {@code null} у старого профиля — то же самое, что пустой список. */
    private List<Integer> recentMaskColors;

    private Map<String, Double> layout = new LinkedHashMap<>();

    /** Показывать ли всегда видимый мини-превью раскладки сцены в правом нижнем
     *  углу холста на этапах Питание/Сигнал (см. группу 2 плана правок). */
    private boolean previewWidgetEnabled = true;

    /** Закреплён ли инспектор «Подвес»/«Конструктив»/«Параметры экрана» колонкой
     *  справа от холста «Прериг сцены» (см. {@code ui.stage.SetupStagePanel#inspectorDocked}) —
     *  вместо плавающей карточки. Персистится, а не только внутрисессионное состояние
     *  — баг-репорт 2026-09-15: "переключение проекта закрывает закреплённый
     *  инспектор, повторное открытие — уже НЕ закреплённым"; смена контекста
     *  (другой экран/сцена/проект, другой способ монтажа) прячет панель, не трогая
     *  этот флаг — {@code SetupStagePanel#hideInspector()} против {@code
     *  #closeInspector()} (последний — явное открепление кнопкой «✕»). */
    private boolean inspectorDocked = false;
    private boolean projectTreePinned = false;

    /** Учитывать ли центр канваса как цель прилипания при Shift-перетаскивании
     *  экрана в редакторе канваса (помимо краёв уже размещённых экранов и краёв
     *  самого канваса, которые прилипают всегда). */
    private boolean canvasSnapToCenter = false;

    /** Рисовать ли в 3D-сцене гизмо (стрелки осей и кольцо поворота) у выбранных экранов: перетаскивание за ось
     *  двигает только по ней, за кольцо — вращает (запрос 2026-11-12). Выключено — экран тянется ЛКМ за корпус. */
    private boolean stageVizGizmo = false;

    /** Порог прилипания (px) — единый для всех трёх мест с Shift-перетаскиванием
     *  и прилипанием (канвас «Генерация масок», кабинеты внутри экрана, узлы общей
     *  схемы) — на каком расстоянии от цели начинает действовать притяжение. */
    private int snapThresholdPx = 10;

    /** Сила прилипания (0–100%) — насколько сильно притягивает курсор к найденной
     *  в пределах порога цели: 100% — курсор жёстко прилипает точно к цели (как
     *  было раньше, без этой настройки), меньше — курсор лишь частично «тянется»
     *  к цели, не прилипая намертво (см. SnapMath.blend). */
    private int snapStrengthPercent = 100;

    /** Коммутация через гнёзда разъёмов в общей схеме СИГНАЛА: если включено,
     *  соединение узлов в режиме «Соединение» цепляется за конкретный разъём
     *  (гнездо) карты оборудования, а не за узел целиком — так связь на схеме
     *  показывает, какой именно разъём с каким соединён. Выключено по умолчанию —
     *  обычное соединение «узел-узел» продолжает работать как раньше. Отдельная
     *  настройка от {@link #powerSocketWiringEnabled} — режимы схем устроены
     *  по-разному, инженеру может быть нужен режим гнёзд только для одного из них. */
    private boolean signalSocketWiringEnabled = false;

    /** То же самое для схемы ПИТАНИЯ — см. {@link #signalSocketWiringEnabled}
     *  (та же идея, отдельная настройка). */
    private boolean powerSocketWiringEnabled = false;

    /** Использовать вводные кабинеты цепочек СИГНАЛА как гнёзда подключения на общей
     *  схеме — независимо от {@link #signalSocketWiringEnabled} (та решает,
     *  цепляется ли связь за конкретное гнездо ВООБЩЕ; эта — какие гнёзда доступны). Вводной
     *  кабинет основной цепочки, и ДОПОЛНИТЕЛЬНО последний кабинет той же цепочки,
     *  если для порта задан резерв (см. {@code AppModel.chainEndpointSocketCabinetIds}).
     *  Гнёзда видны только поверх миниатюры расключения экрана (см.
     *  {@link #schemaScreensAsWiringDiagram}) — не отдельная визуализация. Отдельная
     *  настройка от {@link #powerChainEndpointSocketsEnabled} — режимы схем
     *  устроены по-разному (см. {@link #signalSchemaAutoPopulateEnabled}), инженеру
     *  может быть нужен режим гнёзд только для одного из них. Выключено по умолчанию. */
    private boolean signalChainEndpointSocketsEnabled = false;

    /** То же самое для схемы ПИТАНИЯ — см. {@link #signalChainEndpointSocketsEnabled}
     *  (та же идея, отдельная настройка). Вводной (первый в {@code cabinetInstanceIds})
     *  кабинет каждой {@code PowerChain}. */
    private boolean powerChainEndpointSocketsEnabled = false;

    /** Автозаполнение общей схемы СИГНАЛА: при переходе с расключения экрана на
     *  общую схему автоматически добавляет узлы уже расключенных экранов и
     *  использованных контроллеров сцены, которых там ещё нет — без ручного
     *  добавления каждого узла из панели «Добавить узел», зеркаля РЕАЛЬНУЮ
     *  комплектацию карт контроллера. Если ВДОБАВОК включено
     *  {@link #signalChainEndpointSocketsEnabled} — также проводит связи от гнёзд
     *  вводных/резервных кабинетов к соответствующей группе портов узла-контроллера,
     *  которому эта цепочка прописана (см. AppModel#autoPopulateSchema). Отдельная
     *  настройка от {@link #powerSchemaAutoPopulateEnabled} — расключение сигнала и
     *  питания устроено принципиально по-разному (контроллеры с реальными портами
     *  vs произвольные «проходные» щиты), инженеру может быть нужно только одно из
     *  двух. Доступно только когда включён {@link #signalSocketWiringEnabled} (см.
     *  PreferencesDialog — без него общая схема не различает конкретные гнёзда/порты
     *  вообще). Выключено по умолчанию. */
    private boolean signalSchemaAutoPopulateEnabled = false;

    /** Автозаполнение общей схемы ПИТАНИЯ — см. {@link #signalSchemaAutoPopulateEnabled}
     *  (та же идея, отдельная настройка). Добавляет только узлы расключенных экранов —
     *  у питания нет понятия контроллера (см. {@code PowerChain}). Если ВДОБАВОК
     *  включено {@link #powerChainEndpointSocketsEnabled} — распределяет вводные
     *  кабинеты цепочек по СВОБОДНЫМ разъёмам уже существующих на схеме узлов типа
     *  «Распределение» (щиты/проходные), максимально заполняя каждый по очереди,
     *  прежде чем переходить к следующему — новые узлы автоматически не создаются
     *  (см. AppModel#autoPopulateSchema). Доступно только когда включён
     *  {@link #powerSocketWiringEnabled}. Выключено по умолчанию. */
    private boolean powerSchemaAutoPopulateEnabled = false;

    /** "Защита от дурака" в общей схеме (обе схемы, общая настройка): если включено,
     *  соединение через гнёзда разъёмов (см. signal/powerSocketWiringEnabled)
     *  запрещает связывать ВХОД со ВХОДОМ или
     *  ВЫХОД с ВЫХОДОМ (сравнение {@link com.vjstb.ledscheme.model.CardPort#getDirection()}
     *  на обоих концах) — такое соединение физически бессмысленно. Включено по
     *  умолчанию — типичная ошибка новичка, защита не мешает опытному инженеру,
     *  который всегда может выключить её здесь для нестандартного случая. */
    private boolean foolProofWiringEnabled = true;

    /** Как рисовать узел-ссылку на экран в общей схеме: false — обычный блок
     *  (имя + краткая статистика, компактно, годится для больших схем со многими
     *  экранами); true — уменьшенная схема расключения этого экрана (заливка
     *  ячеек по цепочкам, путь подключения, панель контроллеров) — см. Task #83/v1.4.
     *  Применяется и к живому редактору схемы, и к экспорту пакета документации. */
    private boolean schemaScreensAsWiringDiagram = false;

    /** Легаси-флаг «рисовать ли мостики» — оставлен только для чтения профилей,
     *  сохранённых до появления {@link #schemaWireHopStyle}, и для обратной
     *  совместимости при откате на старый клиент (тот читает лишь этот boolean).
     *  Актуальное значение — {@link #getSchemaWireHopStyle()}; сеттеры держат оба
     *  поля синхронно. */
    private boolean schemaWireHops = false;

    /** Форма «мостиков» — обходов в местах пересечения соединительных линий общей
     *  схемы, как принято в ГОСТ (не рисовать / полукруглая дуга / усечённая дуга
     *  с плоской вершиной). «Сверху» (рисует дугу) считается линия, чей сегмент в
     *  точке пересечения длиннее, вторая проходит насквозь. Чисто визуально, на
     *  обе схемы (сигнал/питание) сразу — отдельной копии на этап нет. {@code null}
     *  в поле = профиль сохранён до этой настройки: тогда режим выводится из
     *  легаси-{@link #schemaWireHops} (см. {@link #getSchemaWireHopStyle()}).
     *  Для новых профилей по умолчанию {@link WireHopStyle#NONE}: на плотной
     *  схеме десятки дуг скорее мешают, инженер включает по желанию. */
    private WireHopStyle schemaWireHopStyle = null;

    /** Раскладка окна «Персонализация — предпочтения»: false (по умолчанию) —
     *  список, сгруппированный по этапу; true — таблица-матрица «настройка ×
     *  этап» (колонки Общие/Сигнал/Питание), где зеркальные пары сигнал/питание
     *  стоят в одной строке и «—» отмечает неприменимые этапы. Переключается
     *  дропдауном в окне «цвета и профили» ({@code ui.PersonalizationDialog}),
     *  само окно предпочтений своего переключателя не имеет. */
    private boolean preferencesMatrixView = false;

    /** Как показывается палитра кабинетов в меню выбора типа на ячейке —
     *  {@code null} (профиль сохранён до появления этой настройки) трактуется
     *  как {@link CabinetPaletteViewMode#RADIAL} — прежнее (единственное)
     *  поведение. Переключается дропдауном в «Цветах и профилях» ({@code
     *  ui.PersonalizationDialog}), рядом с {@link #preferencesMatrixView}. */
    private CabinetPaletteViewMode cabinetPaletteViewMode;

    /** Как показываются НЕзадействованные группы разъёмов на блоке общей схемы
     *  СИГНАЛА (docs/schema-ports-rework/PLAN.md, задача T1.5) — реальное хранимое
     *  значение; старые {@link #getSignalConnectorDisplayMode()}/{@link
     *  #setSignalConnectorDisplayMode(ConnectorDisplayMode)} (использует ещё не
     *  переписанный на новую модель код — {@code PreferencesDialog}/{@code
     *  SchemaCanvasPanel}, см. этап 3 PLAN.md) — теперь только СОВМЕСТИМЫЙ фасад над
     *  этим полем (GROUPED↔{@link GroupDisplayMode#AUTO}, INDIVIDUAL↔{@link
     *  GroupDisplayMode#ALWAYS_EXPANDED}). {@code null} трактуется как {@link
     *  GroupDisplayMode#AUTO} (см. {@link #getSignalGroupDisplay()}) — прежнее
     *  умолчание GROUPED означало «одна строка на группу», что при переходе на новую
     *  раскладку означает именно «сворачивать незадействованные» (AUTO), а не
     *  «всегда развёрнуто». */
    private GroupDisplayMode signalGroupDisplay;

    /** То же самое для схемы ПИТАНИЯ — см. {@link #signalGroupDisplay}. */
    private GroupDisplayMode powerGroupDisplay;

    /** Ориентация потока НОВЫХ узлов общей схемы СИГНАЛА по умолчанию (docs/schema-
     *  ports-rework/PLAN.md, задача T1.5, заменяет собой Task #2/v1.6 часть 2) —
     *  реальное хранимое значение; старые {@link #isSignalConnectorsVertical()}/
     *  {@link #setSignalConnectorsVertical(boolean)} (использует ещё не переписанный
     *  код, см. этап 3 PLAN.md) — теперь только СОВМЕСТИМЫЙ фасад над двумя из четырёх
     *  состояний этого поля (RIGHT/DOWN). {@code null} трактуется как {@link
     *  com.vjstb.ledscheme.model.NodeOrientation#RIGHT} (см. {@link
     *  #getSignalDefaultOrientation()}) — прежнее умолчание "false" (гнёзда слева/
     *  справа). У КОНКРЕТНОГО узла эта настройка ничего не решает, если ориентация
     *  задана на самом узле ({@link com.vjstb.ledscheme.model.SchemaNode#getOrientation()}
     *  — не {@code null}) — тогда используется она. */
    private com.vjstb.ledscheme.model.NodeOrientation signalDefaultOrientation;

    /** То же самое для схемы ПИТАНИЯ — см. {@link #signalDefaultOrientation}. */
    private com.vjstb.ledscheme.model.NodeOrientation powerDefaultOrientation;

    /** УСТАРЕВШЕЕ поле — единая настройка ориентации разъёмов на обе схемы,
     *  существовавшая до разделения на сигнал/питание. Не читается и не пишется
     *  напрямую нигде, кроме {@link #setLegacyConnectorsVertical} — тот принимает
     *  старое имя поля из уже сохранённого JSON (Jackson, FAIL_ON_UNKNOWN_PROPERTIES
     *  выключен, иначе значение молча терялось бы) и переносит его — теперь уже на
     *  {@link #signalDefaultOrientation}/{@link #powerDefaultOrientation} через
     *  публичные сеттеры (см. {@link #setSignalConnectorsVertical(boolean)}) — чтобы
     *  у ранее сохранённых профилей поведение не изменилось молча после обновления. */
    @com.fasterxml.jackson.annotation.JsonSetter("connectorsVertical")
    private void setLegacyConnectorsVertical(boolean vertical) {
        setSignalConnectorsVertical(vertical);
        setPowerConnectorsVertical(vertical);
    }

    /** Режим прокладки маршрута НОВЫХ связей общей схемы (docs/schema-ports-rework/
     *  PLAN.md, задача T1.5/§2.6/D6) — {@link com.vjstb.ledscheme.model.EdgeRouteMode#MANUAL}
     *  сюда не подходит смыслово (это состояние возникает из правки конкретной связи
     *  пользователем, не из умолчания для новых) — сеттер понижает его до {@link
     *  com.vjstb.ledscheme.model.EdgeRouteMode#STRAIGHT}. {@code null}/не задано —
     *  {@link com.vjstb.ledscheme.model.EdgeRouteMode#AUTO} (см. D6/D7 PLAN.md: новые
     *  связи по умолчанию прокладываются под 90°, как в yEd). */
    private com.vjstb.ledscheme.model.EdgeRouteMode newEdgeRouteMode;

    /** Где рисовать стрелку направления связи общей схемы (docs/schema-ports-rework/
     *  PLAN.md, задача T1.5/D15) — {@code null} трактуется как {@link
     *  ArrowPlacement#TARGET} (см. {@link #getSchemaArrowPlacement()}) — новое
     *  умолчание "стрелка у приёмника", как на референсных схемах пользователя из
     *  yEd; текущий код холста (до этапа 4 PLAN.md) стрелку по-прежнему рисует на
     *  каждом отрезке — поле пока ничем не читается. */
    private ArrowPlacement schemaArrowPlacement;

    /** Режим «ортогональные связи» — при перемещении узла соседний излом ЕГО связей
     *  подтягивается так, чтобы линия осталась под 90° (docs/schema-ports-rework/
     *  PLAN.md, задача T1.5/D7/§2.6, поведение как в yEd). По умолчанию включён —
     *  поле пока ничем не читается (реализация — этап 4 PLAN.md). */
    private boolean orthogonalEdgeEditing = true;

    /** Пресет оформления общей схемы (docs/schema-ports-rework/PLAN.md, задача
     *  T1.5/D12) — {@code null} трактуется как {@link SchemaStylePreset#SCREEN} (см.
     *  {@link #getSchemaStylePreset()}), текущий вид схемы на экране. Реализация
     *  (вынос цветов холста в объект стиля, пресет "Печатный") — этап 3/6 PLAN.md,
     *  поле пока ничем не читается. */
    private SchemaStylePreset schemaStylePreset;

    /** Режим отрисовки общей схемы (docs/schema-ports-rework/PLAN.md, задача
     *  T5.5, D16) — {@code null} трактуется как {@link SchemaRenderMode#MODERN}
     *  (см. {@link #getSchemaRenderMode()}), т.е. поведение по умолчанию не
     *  меняется — сегодняшний единственный рендер и есть MODERN. Переключатель
     *  добавлен пользователем ПОСЛЕ того, как этапы 1–4 этого же плана заменили
     *  дорефакторинговый рендер новым без сохранения старого пути (DIALOG.md,
     *  реплика 4). Глобально в профиле, не по проекту/сцене — прямой ответ
     *  пользователя на вопрос координатора. */
    private SchemaRenderMode schemaRenderMode;

    /** Оформление схем при экспорте (см. {@link ExportSchemaStyle}); {@code null} в старых
     *  профилях = {@link ExportSchemaStyle#FOLLOW}, т.е. поведение прежнее. */
    private ExportSchemaStyle exportSchemaStyle;

    /** Отступ связи общей схемы от блоков (px) — двойное назначение (docs/schema-
     *  ports-rework/PLAN.md доводка, два пожелания пользователя 2026-09-18): (1)
     *  длина "уса" — прямого отрезка строго перпендикулярно стороне гнезда перед
     *  первым/последним поворотом маршрута (раньше жёстко зашит в {@code
     *  OrthogonalRouter.STUB = 12} — поворот "жался" вплотную к блоку своего же
     *  конца связи); (2) отступ, с которым тот же маршрут огибает ЧУЖИЕ блоки на
     *  своём пути ("чтобы этот отступ применялся к блокам целиком", раньше —
     *  отдельная жёстко зашитая {@code SchemaCanvasPanel.ROUTE_OBSTACLE_MARGIN =
     *  10}, не связанная с усом). По умолчанию заметно больше прежних 10/12.
     *  Действует только на {@link com.vjstb.ledscheme.model.EdgeRouteMode#AUTO}-
     *  связи в MODERN — см. {@code SchemaCanvasPanel#autoRoutePoints}. */
    private int schemaRouteStubPx = 24;

    /** С какой стороны связи (режим «Авто под 90°») заходят в блоки экранов (запрос пользователя
     *  2026-10-02: «чтобы линии старались заходить в блоки экранов снизу — так визуально красивее»,
     *  по образцу «Ориентация блоков по умолчанию»); {@code null} (профиль без поля) = {@link
     *  ScreenEntrySide#BOTTOM}. Узлы оборудования с настоящими гнёздами не затрагиваются — их сторону
     *  задаёт раскладка гнёзд. Отдельная копия для схемы питания — {@link #schemaScreenEntrySidePower}. */
    private ScreenEntrySide schemaScreenEntrySideSignal;
    private ScreenEntrySide schemaScreenEntrySidePower;

    /** Отступ (px) текста от края блока/гнезда на общей схеме — заголовок карты и
     *  подписи её портов, и в MODERN (заголовок отсека {@code drawBay}, подпись
     *  гнезда {@code drawPin}), и в CLASSIC режиме отрисовки ({@code
     *  paintCardBlockHeaderClassic}/{@code drawConnectorRowsClassic}) — см. {@link
     *  #getSchemaRenderMode()}. Раньше был жёстко зашит (2px, запрос пользователя
     *  "для красоты", раньше текст сидел вплотную к краю/гнезду), потом сам
     *  запросил вынести в настройки. */
    private int schemaLabelPaddingPx = 2;

    /** Скорость прокрутки колесом боковой панели этапа «Сигнал» (список
     *  контроллеров + сетка портов {@code PortPickerPanel}) — пикселей на ОДНУ
     *  «единицу» колеса (обычный щелчок = 3 единицы, см. {@code
     *  MouseWheelEvent#getUnitsToScroll}). Раньше не задавалась вовсе: у
     *  {@code JScrollPane} нет своего значения, а панель — обычный {@code JPanel},
     *  не {@code Scrollable}, поэтому Swing брал 1 px на единицу (~3 px на щелчок),
     *  и у контроллера со многими картами (высокая сетка портов) прокрутка вниз
     *  еле ползла (баг-репорт). По умолчанию 16 — как у остальных окон приложения
     *  (см. {@code setUnitIncrement(16)} в LibrariesStagePanel/SetupStagePanel). */
    private int signalSideScrollUnitPx = 16;

    /** Контроль электрической/сигнальной нагрузки (Task #80/#81/#86/#87): сравнение
     *  тока цепочки/суммарной нагрузки силового узла схемы с ёмкостью разъёма/автомата,
     *  предупреждения в списке цепочек и на схеме, блокировка экспорта при
     *  неподтверждённой перегрузке. Включено по умолчанию; инженер выключает здесь
     *  целиком для нестандартного случая, который расчёт не покрывает (см. GuideDialog),
     *  и дальше считает нагрузку сам. */
    private boolean loadTrackingEnabled = true;

    /** Рисовать ли круговые индикаторы загрузки силовых блоков в ЭКСПОРТЕ общей схемы
     *  (PDF/PNG). На экране кольцо видно всегда; в печатной схеме оно раньше пропускалось
     *  (оставался только треугольник перегрузки), и инженеры, которым загрузка нужна в
     *  выгрузке («Жара Сила», 2026-10-22), просили вернуть — поэтому переключатель, а не
     *  жёсткое правило. Включено по умолчанию. */
    private boolean exportLoadRingsEnabled = true;

    /** Единицы отображения мощности/нагрузки везде в UI (карточки узлов, статистика
     *  этапов Питание/Сигнал, экспортные документы) — false (по умолчанию) = ватты,
     *  true = киловатты. Влияет ТОЛЬКО на отображение — внутренний расчёт и хранение
     *  (CabinetType.powerConsumptionW и производные) остаются в ваттах, см.
     *  {@code ui.UiKit#fmtPower}. */
    private boolean powerUnitKw = false;

    /** Облик главного окна ({@code ui.UiShellKind}: classic/guide/workspaces); пусто — классический. Применяется при запуске. */
    private String uiShell = "classic";

    /** Закреплённые на быстрой панели общие команды ({@code ui.AppCommands}, id команд); по умолчанию пусто. */
    private java.util.List<String> quickCommands = new java.util.ArrayList<>();

    /** «Маршрут»: простой режим (без этапа «Библиотеки» среди шагов). Пусто в старых профилях = простой. */
    private Boolean guideSimple;

    /** Столы облика «Рабочие столы», строки {@code "Имя|этап,этап"} ({@code ui.WorkspaceDesks}); пусто — столы по умолчанию. */
    private java.util.List<String> workspaceDesks = new java.util.ArrayList<>();

    /** Переназначенные горячие клавиши, по id {@link HotkeyAction}. Действие, для
     *  которого здесь нет записи, использует {@link HotkeyAction#getDefaultCombo()}. */
    private Map<String, KeyCombo> keyBindings = new LinkedHashMap<>();

    /** Путь к файлу логотипа для маски «Генерация масок» (см.
     *  PixelGridRenderer.GridRenderOptions) — индивидуален для пользователя (этого
     *  профиля), настраивается один раз в «Предпочтениях» и дальше автоматически
     *  применяется на любом гриде с включённым чекбоксом «Лого», в любом проекте —
     *  не нужно выбирать файл заново на каждом канвасе. null — логотип не задан. */
    private String maskLogoImagePath;

    /** Разрешение превью масок на этапе «Генерация масок» — имя константы
     *  {@code ui.MaskPreviewResolution} (FULL/HALF/THIRD/QUARTER/EIGHTH/AUTO), как
     *  «Resolution» в After Effects. Запрос 2026-09-30 (решение D7): после снятия предела 16k
     *  превью больше не держится в полном разрешении. По умолчанию «Авто» — маска рисуется
     *  в размере отображения; старые профили без поля получают его же. */
    private String maskPreviewResolution = "AUTO";

    /** Корневая папка по умолчанию для экспортов (маски/пресеты/пакет документации,
     *  см. {@code ui.OutputPaths#defaultFolder}) — {@code null}/пусто = встроенный
     *  дефолт {@code ~/Documents/Video} (запрос пользователя: "добавить путь по
     *  умолчанию для экспорта схем... в предпочтениях" — раньше это было жёстко
     *  зашитое значение без возможности сменить один раз на весь профиль). Явный
     *  выбор папки кнопкой «Папка…» на конкретном этапе (Вывод/Генерация масок)
     *  по-прежнему приоритетнее — эта настройка влияет только на АВТОПОДСТАВЛЯЕМОЕ
     *  значение, когда пользователь ещё ничего не выбрал в текущей сессии. */
    private String exportRootFolder;


    /** Показывать ли блок «Статистика сцены» (под «Статистика экрана») на этапах
     *  Питание/Сигнал — раздельно, т.к. пользователю может быть нужна сводка по
     *  сцене только в одном из режимов (запрос: «сделай статистику сцены
     *  переключаемой через галочку в предпочтениях, раздельно для силы и
     *  сигнала»). По умолчанию включено — блок появился как всегда видимый
     *  (см. {@code PowerStagePanel}/{@code SignalStagePanel}), выключение —
     *  осознанный шаг пользователя, не смена поведения по умолчанию. */
    private boolean powerSceneStatsEnabled = true;
    private boolean phaseImbalanceEnabled = true;
    private double phaseImbalanceThresholdPercent = 10.0;
    private boolean signalSceneStatsEnabled = true;

    /** Id варианта отрисовки FlatLaf (см. {@code ui.LafStyle}) — свободная строка,
     *  а не FK на enum UI-слоя (та же конвенция, что и у остальных моделей, см.
     *  {@code ProjectorInstance#ambientLight}). "flatdark" по умолчанию — раньше
     *  переключатель в MainMenuBar ничего не сохранял (при каждом запуске сбрасывался
     *  на тёмную, независимо от последнего выбора). */
    private String lafStyle = "flatdark";

    /** Название семейства шрифта для {@code FlatLaf.setPreferredFontFamily} —
     *  null/пусто = использовать встроенный шрифт FlatLaf, ничего не переопределять. */
    private String fontFamily;

    /** Плотность пикселей (DPI) для JPEG-схем пакета документации (питание/сигнал
     *  экранов, блок-схема площадки, обзор сцены — см. {@code OutputStagePanel}/
     *  {@code SchemeRenderer}), 72 по умолчанию — прежнее поведение (без явных
     *  метаданных DPI, большинство просмотрщиков в этом случае показывают 72).
     *  НЕ применяется к маскам (см. {@code PixelGridRenderer}) — их пиксельный
     *  размер жёстко привязан к реальному разрешению LED-панели, увеличивать его
     *  "под печать" физически бессмысленно (растянуло бы контент с панели). */
    private int docExportDpi = 72;

    /** Формат схем пакета документации (окно «Параметры экспорта» этапа «Вывод»):
     *  "JPG" (по умолчанию — прежнее поведение), "PNG", "WEBP", "PDF" — см.
     *  {@code ui.SchemeImageWriter.Format}. Строкой, а не enum'ом, чтобы профиль из
     *  будущей версии с новым форматом не ломал чтение (неизвестное → JPG). Маски
     *  всегда PNG независимо от этой настройки. */
    private String docExportFormat = "JPG";

    /** Качество сжатия с потерями (JPG/WebP), 1..100; 92 — прежнее жёстко
     *  зашитое значение {@code SchemeRenderer.writeJpeg}. */
    private int docExportQuality = 92;

    /** Масштаб всего интерфейса в процентах (см. {@code App.main} — устанавливается
     *  системным свойством {@code flatlaf.uiScale} ДО создания L&F), 100 по
     *  умолчанию = без масштабирования. Как и {@link #lafStyle} (см. javadoc
     *  {@code MainMenuBar#applyTheme}), применяется только при следующем запуске:
     *  масштаб влияет на размеры/координаты холстов с собственной отрисовкой не
     *  меньше, чем цвет темы — живое переключение рискованно тем же классом бага
     *  ("залипания"), только для геометрии, а не цвета. */
    private int uiScalePercent = 100;

    /** Режим окна плана напольного каркаса — 2D схема или 3D редактор (запрос 2026-10-01).
     *  {@code null} (профиль сохранён до этой настройки) трактуется как {@link
     *  FloorPlanViewMode#PLAN_2D} — прежнее поведение окна. */
    private FloorPlanViewMode floorPlanViewMode;
    /** Обозначение номера модуля в приёмной карте (решение D14 плана docs/receiver-cards/PLAN.md): шаблон с
     *  подстановками {@code {n}} — номер выхода карты — и {@code {card}} — имя карты («К3»); «{n}» → «1», «J{n}» → «J1»,
     *  «{card}.{n}» → «К3.1». {@code null}/пусто (профиль без поля) = «{n}», просто число. */
    private String moduleNumberFormat = DEFAULT_MODULE_NUMBER_FORMAT;
    /** Порядок нумерации приёмных карт К1…КN и блоков питания БП1…БПn (решения D15/D21). {@code null} (профиль без
     *  поля) = {@link com.vjstb.ledscheme.model.ReceiverCardNumbering#DEFAULT}. */
    private com.vjstb.ledscheme.model.ReceiverCardNumbering receiverCardNumbering;
    /** Что печатать в экспорте таблицы экранов (запрос 2026-10-02: «при экспорте экранов надо
     *  спрашивать, печатать ли легенду кабинетов и/или статистику по сцене»): последний выбор в
     *  диалоге, по умолчанию (профиль без полей) — печатать оба блока. */
    /** Виды Планера пультовой для вывода (имена {@code ControlRoomExporter.View}); {@code null} — выбор не делали. */
    private List<String> controlRoomExportViews;
    /** Нужна ли спецификация раскладки текстом в выводе Планера пультовой; {@code null} — да. */
    private Boolean controlRoomExportSpec;
    private Boolean screensExportLegend;
    private Boolean screensExportStats;
    /** Фермы подвеса в экспорте таблицы экранов и легенда ферм (запрос 2026-10-05): по умолчанию
     *  (профиль без полей) — рисовать и фермы, и их легенду. */
    private Boolean screensExportTrusses;
    private Boolean screensExportTrussLegend;
    /** Какие части входят в «Сформировать пакет документации» (имена {@code ui.stage.OutputPart},
     *  запрос 2026-10-05, галочки в таблице «Состав вывода»). {@code null} — выбор не делали, действует
     *  состав по умолчанию (то, что входило в пакет до галочек); пустой список — не отмечено ничего. */
    private List<String> outputParts;

    public UserProfile() {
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

    public Integer getPhase1Color() {
        return phase1Color;
    }

    public void setPhase1Color(Integer phase1Color) {
        this.phase1Color = phase1Color;
    }

    public Integer getPhase2Color() {
        return phase2Color;
    }

    public void setPhase2Color(Integer phase2Color) {
        this.phase2Color = phase2Color;
    }

    public Integer getPhase3Color() {
        return phase3Color;
    }

    public void setPhase3Color(Integer phase3Color) {
        this.phase3Color = phase3Color;
    }

    public Integer getPhaseNoneColor() {
        return phaseNoneColor;
    }

    public void setPhaseNoneColor(Integer phaseNoneColor) {
        this.phaseNoneColor = phaseNoneColor;
    }

    public Integer getAccentColor() {
        return accentColor;
    }

    public void setAccentColor(Integer accentColor) {
        this.accentColor = accentColor;
    }

    public Integer getReceiverCardColor() {
        return receiverCardColor;
    }

    public void setReceiverCardColor(Integer receiverCardColor) {
        this.receiverCardColor = receiverCardColor;
    }

    public Integer getSchemaInputSocketColor() { return schemaInputSocketColor; }
    public void setSchemaInputSocketColor(Integer rgb) { schemaInputSocketColor = rgb; }
    public Integer getSchemaOutputSocketColor() { return schemaOutputSocketColor; }
    public void setSchemaOutputSocketColor(Integer rgb) { schemaOutputSocketColor = rgb; }

    public List<Integer> getSignalColors() {
        return signalColors;
    }

    public void setSignalColors(List<Integer> signalColors) {
        this.signalColors = signalColors;
    }

    /** Вид оптических линий общей схемы; {@code null} (профиль до появления поля) — по умолчанию «Трубка». */
    private OpticalLineStyle opticalLineStyle;

    public OpticalLineStyle getOpticalLineStyle() {
        return opticalLineStyle != null ? opticalLineStyle : OpticalLineStyle.TUBE;
    }

    public void setOpticalLineStyle(OpticalLineStyle style) {
        this.opticalLineStyle = style;
    }

    /** Цвет линий по ТИПУ кабеля (подпись типа из {@code SchemaEdge#getWireType}) → RGB; пусто — цвет по роли/номиналу,
     *  как раньше. Задаётся в таблице «Цвета кабелей» (ПКМ по легенде линий) и красит все связи этого типа, у которых нет
     *  собственного цвета ({@code SchemaEdge#getColor() != null} — «цвет назначен вручную», он главнее). */
    private Map<String, Integer> schemaCableLineColors;

    public Map<String, Integer> getSchemaCableLineColors() {
        return schemaCableLineColors != null ? new java.util.LinkedHashMap<>(schemaCableLineColors)
                : new java.util.LinkedHashMap<>();
    }

    /** Jackson-сеттер: старый профиль без поля остаётся с пустой картой. */
    public void setSchemaCableLineColors(Map<String, Integer> colors) {
        this.schemaCableLineColors = colors == null || colors.isEmpty() ? null : new java.util.LinkedHashMap<>(colors);
    }

    public Integer getSchemaCableLineColor(String cableType) {
        return schemaCableLineColors != null && cableType != null ? schemaCableLineColors.get(cableType) : null;
    }

    public void setSchemaCableLineColor(String cableType, Integer rgb) {
        if (cableType == null) {
            return;
        }
        if (schemaCableLineColors == null) {
            schemaCableLineColors = new java.util.LinkedHashMap<>();
        }
        if (rgb == null) {
            schemaCableLineColors.remove(cableType);
        } else {
            schemaCableLineColors.put(cableType, rgb);
        }
    }

    public Map<InterfaceRole, Integer> getSchemaRoleLineColors() {
        return schemaRoleLineColors != null ? new java.util.EnumMap<>(schemaRoleLineColors)
                : new java.util.EnumMap<>(InterfaceRole.class);
    }

    /** Jackson-сеттер: старый профиль без поля остаётся с пустой картой. */
    public void setSchemaRoleLineColors(Map<InterfaceRole, Integer> schemaRoleLineColors) {
        this.schemaRoleLineColors = schemaRoleLineColors == null || schemaRoleLineColors.isEmpty() ? null
                : new java.util.EnumMap<>(schemaRoleLineColors);
    }

    public Integer getSchemaRoleLineColor(InterfaceRole role) {
        return schemaRoleLineColors != null ? schemaRoleLineColors.get(role) : null;
    }

    public void setSchemaRoleLineColor(InterfaceRole role, Integer rgb) {
        if (schemaRoleLineColors == null) {
            schemaRoleLineColors = new java.util.EnumMap<>(InterfaceRole.class);
        }
        if (rgb == null) {
            schemaRoleLineColors.remove(role);
        } else {
            schemaRoleLineColors.put(role, rgb);
        }
    }

    public void clearSchemaRoleLineColors() {
        schemaRoleLineColors = null;
    }

    public List<Integer> getRecentLineColors() {
        return recentLineColors != null ? recentLineColors : new ArrayList<>();
    }

    public void setRecentLineColors(List<Integer> recentLineColors) {
        this.recentLineColors = recentLineColors;
    }

    public List<Integer> getRecentMaskColors() {
        return recentMaskColors != null ? recentMaskColors : new ArrayList<>();
    }

    public void setRecentMaskColors(List<Integer> recentMaskColors) {
        this.recentMaskColors = recentMaskColors;
    }

    public Map<String, Double> getLayout() {
        return layout;
    }

    public void setLayout(Map<String, Double> layout) {
        this.layout = layout;
    }

    public boolean isPreviewWidgetEnabled() {
        return previewWidgetEnabled;
    }

    public void setPreviewWidgetEnabled(boolean previewWidgetEnabled) {
        this.previewWidgetEnabled = previewWidgetEnabled;
    }

    public boolean isInspectorDocked() {
        return inspectorDocked;
    }

    public boolean isProjectTreePinned() { return projectTreePinned; }
    public void setProjectTreePinned(boolean pinned) { projectTreePinned = pinned; }

    public void setInspectorDocked(boolean inspectorDocked) {
        this.inspectorDocked = inspectorDocked;
    }

    public boolean isCanvasSnapToCenter() {
        return canvasSnapToCenter;
    }

    public void setCanvasSnapToCenter(boolean canvasSnapToCenter) {
        this.canvasSnapToCenter = canvasSnapToCenter;
    }

    public boolean isStageVizGizmo() {
        return stageVizGizmo;
    }

    public void setStageVizGizmo(boolean stageVizGizmo) {
        this.stageVizGizmo = stageVizGizmo;
    }

    public int getSnapThresholdPx() {
        return snapThresholdPx;
    }

    public void setSnapThresholdPx(int snapThresholdPx) {
        this.snapThresholdPx = snapThresholdPx;
    }

    public int getSnapStrengthPercent() {
        return snapStrengthPercent;
    }

    public void setSnapStrengthPercent(int snapStrengthPercent) {
        this.snapStrengthPercent = snapStrengthPercent;
    }

    public boolean isSignalSocketWiringEnabled() {
        return signalSocketWiringEnabled;
    }

    public void setSignalSocketWiringEnabled(boolean signalSocketWiringEnabled) {
        this.signalSocketWiringEnabled = signalSocketWiringEnabled;
    }

    public boolean isPowerSocketWiringEnabled() {
        return powerSocketWiringEnabled;
    }

    public void setPowerSocketWiringEnabled(boolean powerSocketWiringEnabled) {
        this.powerSocketWiringEnabled = powerSocketWiringEnabled;
    }

    /** Режим коммутации через гнёзда для {@code mode} — удобный маршрутизатор, см.
     *  {@link #getConnectorDisplayMode(com.vjstb.ledscheme.model.SchemaMode)}. */
    public boolean isSocketWiringEnabled(com.vjstb.ledscheme.model.SchemaMode mode) {
        return mode == com.vjstb.ledscheme.model.SchemaMode.POWER
                ? isPowerSocketWiringEnabled() : isSignalSocketWiringEnabled();
    }

    public boolean isSignalChainEndpointSocketsEnabled() {
        return signalChainEndpointSocketsEnabled;
    }

    public void setSignalChainEndpointSocketsEnabled(boolean signalChainEndpointSocketsEnabled) {
        this.signalChainEndpointSocketsEnabled = signalChainEndpointSocketsEnabled;
    }

    public boolean isPowerChainEndpointSocketsEnabled() {
        return powerChainEndpointSocketsEnabled;
    }

    public void setPowerChainEndpointSocketsEnabled(boolean powerChainEndpointSocketsEnabled) {
        this.powerChainEndpointSocketsEnabled = powerChainEndpointSocketsEnabled;
    }

    /** Режим гнёзд подключения для {@code mode} — удобный маршрутизатор, см.
     *  {@link #getConnectorDisplayMode(com.vjstb.ledscheme.model.SchemaMode)}. */
    public boolean isChainEndpointSocketsEnabled(com.vjstb.ledscheme.model.SchemaMode mode) {
        return mode == com.vjstb.ledscheme.model.SchemaMode.POWER
                ? isPowerChainEndpointSocketsEnabled() : isSignalChainEndpointSocketsEnabled();
    }

    public boolean isSignalSchemaAutoPopulateEnabled() {
        return signalSchemaAutoPopulateEnabled;
    }

    public void setSignalSchemaAutoPopulateEnabled(boolean signalSchemaAutoPopulateEnabled) {
        this.signalSchemaAutoPopulateEnabled = signalSchemaAutoPopulateEnabled;
    }

    public boolean isPowerSchemaAutoPopulateEnabled() {
        return powerSchemaAutoPopulateEnabled;
    }

    public void setPowerSchemaAutoPopulateEnabled(boolean powerSchemaAutoPopulateEnabled) {
        this.powerSchemaAutoPopulateEnabled = powerSchemaAutoPopulateEnabled;
    }

    public boolean isFoolProofWiringEnabled() {
        return foolProofWiringEnabled;
    }

    public void setFoolProofWiringEnabled(boolean foolProofWiringEnabled) {
        this.foolProofWiringEnabled = foolProofWiringEnabled;
    }

    public boolean isSchemaScreensAsWiringDiagram() {
        return schemaScreensAsWiringDiagram;
    }

    public void setSchemaScreensAsWiringDiagram(boolean schemaScreensAsWiringDiagram) {
        this.schemaScreensAsWiringDiagram = schemaScreensAsWiringDiagram;
    }

    /** {@code true}, если обходы рисуются в любой форme — тонкий обёрточный вопрос
     *  над {@link #getSchemaWireHopStyle()} для кода, которому важен лишь факт
     *  «мостики включены». */
    public boolean isSchemaWireHops() {
        return getSchemaWireHopStyle() != WireHopStyle.NONE;
    }

    /** Легаси-сеттер: {@code true} → {@link WireHopStyle#ARC}, {@code false} →
     *  {@link WireHopStyle#NONE}. Новый код зовёт {@link #setSchemaWireHopStyle}. */
    public void setSchemaWireHops(boolean schemaWireHops) {
        setSchemaWireHopStyle(schemaWireHops ? WireHopStyle.ARC : WireHopStyle.NONE);
    }

    /** Актуальная форма мостиков. Профиль без явного значения (сохранён до этой
     *  настройки) отдаёт режим по легаси-флагу: {@code schemaWireHops ? ARC : NONE}.
     *  Никогда не {@code null}. */
    public WireHopStyle getSchemaWireHopStyle() {
        if (schemaWireHopStyle != null) {
            return schemaWireHopStyle;
        }
        return schemaWireHops ? WireHopStyle.ARC : WireHopStyle.NONE;
    }

    /** Ставит форму мостиков и держит легаси-{@link #schemaWireHops} в синхроне
     *  (чтобы откат на старый клиент сохранил хотя бы факт вкл/выкл). {@code null}
     *  трактуется как {@link WireHopStyle#NONE}. */
    public void setSchemaWireHopStyle(WireHopStyle style) {
        this.schemaWireHopStyle = style == null ? WireHopStyle.NONE : style;
        this.schemaWireHops = this.schemaWireHopStyle != WireHopStyle.NONE;
    }

    public boolean isPreferencesMatrixView() {
        return preferencesMatrixView;
    }

    public void setPreferencesMatrixView(boolean preferencesMatrixView) {
        this.preferencesMatrixView = preferencesMatrixView;
    }

    public CabinetPaletteViewMode getCabinetPaletteViewMode() {
        return cabinetPaletteViewMode != null ? cabinetPaletteViewMode : CabinetPaletteViewMode.RADIAL;
    }

    public void setCabinetPaletteViewMode(CabinetPaletteViewMode mode) {
        this.cabinetPaletteViewMode = mode != null ? mode : CabinetPaletteViewMode.RADIAL;
    }

    /** СОВМЕСТИМЫЙ фасад — см. javadoc {@link #signalGroupDisplay}. Новый код должен
     *  звать {@link #getSignalGroupDisplay()}. {@code @JsonIgnore} на ОБОИХ методах —
     *  иначе Jackson завёл бы для этой пары ЕЩЁ одно поле JSON "signalConnectorDisplayMode"
     *  ПОВЕРХ настоящего "signalGroupDisplay", и при следующей загрузке порядок разбора
     *  двух полей одного смысла был бы не гарантирован — то самое, что раньше сломало
     *  круговое сохранение ориентации (см. {@link #setLegacySignalConnectorsVertical}).
     *  Чтение СТАРОГО JSON с ключом "signalConnectorDisplayMode" — отдельным приватным
     *  сеттером ниже, тем же приёмом, что и {@link #setLegacyConnectorsVertical}. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public ConnectorDisplayMode getSignalConnectorDisplayMode() {
        return getSignalGroupDisplay() == GroupDisplayMode.ALWAYS_EXPANDED
                ? ConnectorDisplayMode.INDIVIDUAL : ConnectorDisplayMode.GROUPED;
    }

    /** GROUPED → {@link GroupDisplayMode#ALWAYS_COLLAPSED}, НЕ {@code AUTO} — старый
     *  режим GROUPED буквально означал "одна строка «N×Тип» всегда", без учёта
     *  занятости связями, ровно как {@code ALWAYS_COLLAPSED} сейчас (см. его
     *  javadoc) — открытие старого проекта должно выглядеть как раньше. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public void setSignalConnectorDisplayMode(ConnectorDisplayMode mode) {
        setSignalGroupDisplay(mode == ConnectorDisplayMode.INDIVIDUAL
                ? GroupDisplayMode.ALWAYS_EXPANDED : GroupDisplayMode.ALWAYS_COLLAPSED);
    }

    @com.fasterxml.jackson.annotation.JsonSetter("signalConnectorDisplayMode")
    private void setLegacySignalConnectorDisplayMode(ConnectorDisplayMode mode) {
        setSignalConnectorDisplayMode(mode);
    }

    @com.fasterxml.jackson.annotation.JsonIgnore
    public ConnectorDisplayMode getPowerConnectorDisplayMode() {
        return getPowerGroupDisplay() == GroupDisplayMode.ALWAYS_EXPANDED
                ? ConnectorDisplayMode.INDIVIDUAL : ConnectorDisplayMode.GROUPED;
    }

    /** GROUPED → {@link GroupDisplayMode#ALWAYS_COLLAPSED} — см. javadoc {@link
     *  #setSignalConnectorDisplayMode}. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public void setPowerConnectorDisplayMode(ConnectorDisplayMode mode) {
        setPowerGroupDisplay(mode == ConnectorDisplayMode.INDIVIDUAL
                ? GroupDisplayMode.ALWAYS_EXPANDED : GroupDisplayMode.ALWAYS_COLLAPSED);
    }

    @com.fasterxml.jackson.annotation.JsonSetter("powerConnectorDisplayMode")
    private void setLegacyPowerConnectorDisplayMode(ConnectorDisplayMode mode) {
        setPowerConnectorDisplayMode(mode);
    }

    /** Режим отображения разъёмов для {@code mode} — удобный маршрутизатор для
     *  UI-кода вроде SchemaCanvasPanel, у которого уже есть конкретный SchemaMode
     *  и не хочется дублировать if/else на каждом месте вызова. */
    public ConnectorDisplayMode getConnectorDisplayMode(com.vjstb.ledscheme.model.SchemaMode mode) {
        return mode == com.vjstb.ledscheme.model.SchemaMode.POWER
                ? getPowerConnectorDisplayMode() : getSignalConnectorDisplayMode();
    }

    public GroupDisplayMode getSignalGroupDisplay() {
        return signalGroupDisplay != null ? signalGroupDisplay : GroupDisplayMode.ALWAYS_COLLAPSED;
    }

    public void setSignalGroupDisplay(GroupDisplayMode signalGroupDisplay) {
        this.signalGroupDisplay = signalGroupDisplay != null ? signalGroupDisplay : GroupDisplayMode.ALWAYS_COLLAPSED;
    }

    public GroupDisplayMode getPowerGroupDisplay() {
        return powerGroupDisplay != null ? powerGroupDisplay : GroupDisplayMode.ALWAYS_COLLAPSED;
    }

    public void setPowerGroupDisplay(GroupDisplayMode powerGroupDisplay) {
        this.powerGroupDisplay = powerGroupDisplay != null ? powerGroupDisplay : GroupDisplayMode.ALWAYS_COLLAPSED;
    }

    /** Как показываются незадействованные группы гнёзд для {@code mode} —
     *  маршрутизатор, тот же приём, что и {@link #getConnectorDisplayMode}. */
    public GroupDisplayMode getGroupDisplay(com.vjstb.ledscheme.model.SchemaMode mode) {
        return mode == com.vjstb.ledscheme.model.SchemaMode.POWER ? getPowerGroupDisplay() : getSignalGroupDisplay();
    }

    /** СОВМЕСТИМЫЙ фасад — см. javadoc {@link #signalDefaultOrientation}. Новый код
     *  должен звать {@link #getSignalDefaultOrientation()} (различает все четыре
     *  ориентации, не только "гнёзда сбоку/сверху-снизу"). {@code @JsonIgnore} на
     *  ОБОИХ методах по той же причине, что и у {@link #getSignalConnectorDisplayMode()}
     *  выше — иначе эта пара завела бы конкурирующее с {@link #signalDefaultOrientation}
     *  поле JSON "signalConnectorsVertical", и порядок разбора двух полей одного
     *  смысла при следующей загрузке был бы не гарантирован. Чтение СТАРОГО JSON —
     *  отдельным приватным сеттером ниже. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isSignalConnectorsVertical() {
        return getSignalDefaultOrientation() == com.vjstb.ledscheme.model.NodeOrientation.DOWN;
    }

    @com.fasterxml.jackson.annotation.JsonIgnore
    public void setSignalConnectorsVertical(boolean vertical) {
        setSignalDefaultOrientation(vertical
                ? com.vjstb.ledscheme.model.NodeOrientation.DOWN : com.vjstb.ledscheme.model.NodeOrientation.RIGHT);
    }

    @com.fasterxml.jackson.annotation.JsonSetter("signalConnectorsVertical")
    private void setLegacySignalConnectorsVertical(boolean vertical) {
        setSignalConnectorsVertical(vertical);
    }

    @com.fasterxml.jackson.annotation.JsonIgnore
    public boolean isPowerConnectorsVertical() {
        return getPowerDefaultOrientation() == com.vjstb.ledscheme.model.NodeOrientation.DOWN;
    }

    @com.fasterxml.jackson.annotation.JsonIgnore
    public void setPowerConnectorsVertical(boolean vertical) {
        setPowerDefaultOrientation(vertical
                ? com.vjstb.ledscheme.model.NodeOrientation.DOWN : com.vjstb.ledscheme.model.NodeOrientation.RIGHT);
    }

    @com.fasterxml.jackson.annotation.JsonSetter("powerConnectorsVertical")
    private void setLegacyPowerConnectorsVertical(boolean vertical) {
        setPowerConnectorsVertical(vertical);
    }

    /** Ориентация разъёмов для {@code mode} — маршрутизатор, см.
     *  {@link #getConnectorDisplayMode(com.vjstb.ledscheme.model.SchemaMode)}
     *  (тот же приём для соседней настройки). */
    public boolean isConnectorsVertical(com.vjstb.ledscheme.model.SchemaMode mode) {
        return mode == com.vjstb.ledscheme.model.SchemaMode.POWER
                ? isPowerConnectorsVertical() : isSignalConnectorsVertical();
    }

    public com.vjstb.ledscheme.model.NodeOrientation getSignalDefaultOrientation() {
        return signalDefaultOrientation != null ? signalDefaultOrientation : com.vjstb.ledscheme.model.NodeOrientation.RIGHT;
    }

    public void setSignalDefaultOrientation(com.vjstb.ledscheme.model.NodeOrientation orientation) {
        this.signalDefaultOrientation = orientation != null
                ? orientation : com.vjstb.ledscheme.model.NodeOrientation.RIGHT;
    }

    public com.vjstb.ledscheme.model.NodeOrientation getPowerDefaultOrientation() {
        return powerDefaultOrientation != null ? powerDefaultOrientation : com.vjstb.ledscheme.model.NodeOrientation.RIGHT;
    }

    public void setPowerDefaultOrientation(com.vjstb.ledscheme.model.NodeOrientation orientation) {
        this.powerDefaultOrientation = orientation != null
                ? orientation : com.vjstb.ledscheme.model.NodeOrientation.RIGHT;
    }

    /** Ориентация НОВЫХ узлов по умолчанию для {@code mode} — маршрутизатор, тот же
     *  приём, что и {@link #getConnectorDisplayMode}. */
    public com.vjstb.ledscheme.model.NodeOrientation getDefaultOrientation(com.vjstb.ledscheme.model.SchemaMode mode) {
        return mode == com.vjstb.ledscheme.model.SchemaMode.POWER
                ? getPowerDefaultOrientation() : getSignalDefaultOrientation();
    }

    public com.vjstb.ledscheme.model.EdgeRouteMode getNewEdgeRouteMode() {
        return newEdgeRouteMode != null ? newEdgeRouteMode : com.vjstb.ledscheme.model.EdgeRouteMode.AUTO;
    }

    public void setNewEdgeRouteMode(com.vjstb.ledscheme.model.EdgeRouteMode mode) {
        this.newEdgeRouteMode = mode == com.vjstb.ledscheme.model.EdgeRouteMode.MANUAL
                ? com.vjstb.ledscheme.model.EdgeRouteMode.STRAIGHT : mode;
    }

    public ArrowPlacement getSchemaArrowPlacement() {
        return schemaArrowPlacement != null ? schemaArrowPlacement : ArrowPlacement.TARGET;
    }

    public void setSchemaArrowPlacement(ArrowPlacement placement) {
        this.schemaArrowPlacement = placement != null ? placement : ArrowPlacement.TARGET;
    }

    public boolean isOrthogonalEdgeEditing() {
        return orthogonalEdgeEditing;
    }

    public void setOrthogonalEdgeEditing(boolean orthogonalEdgeEditing) {
        this.orthogonalEdgeEditing = orthogonalEdgeEditing;
    }

    public SchemaStylePreset getSchemaStylePreset() {
        return schemaStylePreset != null ? schemaStylePreset : SchemaStylePreset.SCREEN;
    }

    public void setSchemaStylePreset(SchemaStylePreset preset) {
        this.schemaStylePreset = preset != null ? preset : SchemaStylePreset.SCREEN;
    }

    public ExportSchemaStyle getExportSchemaStyle() {
        return exportSchemaStyle != null ? exportSchemaStyle : ExportSchemaStyle.FOLLOW;
    }

    public void setExportSchemaStyle(ExportSchemaStyle style) {
        this.exportSchemaStyle = style != null ? style : ExportSchemaStyle.FOLLOW;
    }

    /** Пресет общей схемы, которым она рисуется ПРИ ЭКСПОРТЕ. */
    public SchemaStylePreset effectiveExportSchemaStylePreset() {
        return getExportSchemaStyle().resolve(getSchemaStylePreset());
    }

    public SchemaRenderMode getSchemaRenderMode() {
        return schemaRenderMode != null ? schemaRenderMode : SchemaRenderMode.MODERN;
    }

    public void setSchemaRenderMode(SchemaRenderMode mode) {
        this.schemaRenderMode = mode != null ? mode : SchemaRenderMode.MODERN;
    }

    public int getSchemaRouteStubPx() {
        return schemaRouteStubPx;
    }

    public void setSchemaRouteStubPx(int px) {
        this.schemaRouteStubPx = Math.max(0, px);
    }

    /** Bean-аксессоры ради JSON: Jackson сохраняет в профиль только свойства с геттером/сеттером БЕЗ
     *  параметров — маршрутизаторы по {@code SchemaMode} ниже для него не свойства, и без этих четырёх
     *  методов выбор терялся при перезапуске (баг-репорт 2026-10-03). Тот же приём, что у
     *  {@link #getSignalDefaultOrientation()}/{@link #getPowerDefaultOrientation()}. */
    public ScreenEntrySide getSchemaScreenEntrySideSignal() {
        return schemaScreenEntrySideSignal != null ? schemaScreenEntrySideSignal : ScreenEntrySide.BOTTOM;
    }

    public void setSchemaScreenEntrySideSignal(ScreenEntrySide side) {
        this.schemaScreenEntrySideSignal = side != null ? side : ScreenEntrySide.BOTTOM;
    }

    public ScreenEntrySide getSchemaScreenEntrySidePower() {
        return schemaScreenEntrySidePower != null ? schemaScreenEntrySidePower : ScreenEntrySide.BOTTOM;
    }

    public void setSchemaScreenEntrySidePower(ScreenEntrySide side) {
        this.schemaScreenEntrySidePower = side != null ? side : ScreenEntrySide.BOTTOM;
    }

    public ScreenEntrySide getSchemaScreenEntrySide(com.vjstb.ledscheme.model.SchemaMode mode) {
        ScreenEntrySide side = mode == com.vjstb.ledscheme.model.SchemaMode.POWER
                ? schemaScreenEntrySidePower : schemaScreenEntrySideSignal;
        return side != null ? side : ScreenEntrySide.BOTTOM;
    }

    public void setSchemaScreenEntrySide(com.vjstb.ledscheme.model.SchemaMode mode, ScreenEntrySide side) {
        ScreenEntrySide value = side != null ? side : ScreenEntrySide.BOTTOM;
        if (mode == com.vjstb.ledscheme.model.SchemaMode.POWER) {
            this.schemaScreenEntrySidePower = value;
        } else {
            this.schemaScreenEntrySideSignal = value;
        }
    }

    public int getSchemaLabelPaddingPx() {
        return schemaLabelPaddingPx;
    }

    public void setSchemaLabelPaddingPx(int px) {
        this.schemaLabelPaddingPx = Math.max(0, px);
    }

    public int getSignalSideScrollUnitPx() {
        // 0 (не должен встречаться — поле с инициализатором по умолчанию) на всякий
        // случай трактуем как "не задано", а не как "прокрутка выключена".
        return signalSideScrollUnitPx > 0 ? signalSideScrollUnitPx : 16;
    }

    public void setSignalSideScrollUnitPx(int px) {
        this.signalSideScrollUnitPx = Math.max(1, Math.min(200, px));
    }

    public boolean isLoadTrackingEnabled() {
        return loadTrackingEnabled;
    }

    public void setLoadTrackingEnabled(boolean loadTrackingEnabled) {
        this.loadTrackingEnabled = loadTrackingEnabled;
    }

    public boolean isExportLoadRingsEnabled() {
        return exportLoadRingsEnabled;
    }

    public void setExportLoadRingsEnabled(boolean exportLoadRingsEnabled) {
        this.exportLoadRingsEnabled = exportLoadRingsEnabled;
    }

    public boolean isPowerUnitKw() {
        return powerUnitKw;
    }

    public void setPowerUnitKw(boolean powerUnitKw) {
        this.powerUnitKw = powerUnitKw;
    }

    public java.util.List<String> getQuickCommands() {
        return quickCommands != null ? quickCommands : new java.util.ArrayList<>();
    }

    public void setQuickCommands(java.util.List<String> ids) {
        this.quickCommands = ids != null ? new java.util.ArrayList<>(ids) : new java.util.ArrayList<>();
    }

    public boolean isGuideSimple() {
        return guideSimple == null || guideSimple;
    }

    public void setGuideSimple(boolean simple) {
        this.guideSimple = simple;
    }

    public String getUiShell() {
        return uiShell != null ? uiShell : "classic";
    }

    public void setUiShell(String uiShell) {
        this.uiShell = uiShell;
    }

    public java.util.List<String> getWorkspaceDesks() {
        return workspaceDesks != null ? workspaceDesks : new java.util.ArrayList<>();
    }

    public void setWorkspaceDesks(java.util.List<String> workspaceDesks) {
        this.workspaceDesks = workspaceDesks != null ? new java.util.ArrayList<>(workspaceDesks) : new java.util.ArrayList<>();
    }

    public String getMaskLogoImagePath() {
        return maskLogoImagePath;
    }

    public void setMaskLogoImagePath(String maskLogoImagePath) {
        this.maskLogoImagePath = maskLogoImagePath;
    }

    public String getMaskPreviewResolution() {
        return maskPreviewResolution == null || maskPreviewResolution.isBlank() ? "AUTO" : maskPreviewResolution;
    }

    public void setMaskPreviewResolution(String maskPreviewResolution) {
        this.maskPreviewResolution = maskPreviewResolution == null || maskPreviewResolution.isBlank()
                ? "AUTO" : maskPreviewResolution;
    }

    public String getExportRootFolder() {
        return exportRootFolder;
    }

    public void setExportRootFolder(String exportRootFolder) {
        this.exportRootFolder = exportRootFolder;
    }

    public boolean isPowerSceneStatsEnabled() {
        return powerSceneStatsEnabled;
    }

    public void setPowerSceneStatsEnabled(boolean powerSceneStatsEnabled) {
        this.powerSceneStatsEnabled = powerSceneStatsEnabled;
    }

    public boolean isSignalSceneStatsEnabled() {
        return signalSceneStatsEnabled;
    }

    public boolean isPhaseImbalanceEnabled() { return phaseImbalanceEnabled; }
    public void setPhaseImbalanceEnabled(boolean enabled) { phaseImbalanceEnabled = enabled; }
    public double getPhaseImbalanceThresholdPercent() { return phaseImbalanceThresholdPercent; }
    public void setPhaseImbalanceThresholdPercent(double percent) {
        phaseImbalanceThresholdPercent = Double.isFinite(percent)
                ? Math.round(Math.max(0, Math.min(200, percent)) * 10) / 10.0 : 10.0;
    }

    public void setSignalSceneStatsEnabled(boolean signalSceneStatsEnabled) {
        this.signalSceneStatsEnabled = signalSceneStatsEnabled;
    }

    public String getLafStyle() {
        return lafStyle != null && !lafStyle.isBlank() ? lafStyle : "flatdark";
    }

    public void setLafStyle(String lafStyle) {
        this.lafStyle = lafStyle == null || lafStyle.isBlank() ? "flatdark" : lafStyle;
    }

    public String getFontFamily() {
        return fontFamily;
    }

    public void setFontFamily(String fontFamily) {
        this.fontFamily = fontFamily == null || fontFamily.isBlank() ? null : fontFamily;
    }

    public int getDocExportDpi() {
        return docExportDpi > 0 ? docExportDpi : 72;
    }

    public void setDocExportDpi(int docExportDpi) {
        this.docExportDpi = docExportDpi > 0 ? docExportDpi : 72;
    }

    public String getDocExportFormat() {
        return docExportFormat == null || docExportFormat.isBlank() ? "JPG" : docExportFormat;
    }

    public void setDocExportFormat(String docExportFormat) {
        this.docExportFormat = docExportFormat;
    }

    public int getDocExportQuality() {
        return docExportQuality >= 1 && docExportQuality <= 100 ? docExportQuality : 92;
    }

    public void setDocExportQuality(int docExportQuality) {
        this.docExportQuality = Math.max(1, Math.min(100, docExportQuality));
    }

    public int getUiScalePercent() {
        return uiScalePercent > 0 ? uiScalePercent : 100;
    }

    public void setUiScalePercent(int uiScalePercent) {
        this.uiScalePercent = uiScalePercent > 0 ? uiScalePercent : 100;
    }

    public FloorPlanViewMode getFloorPlanViewMode() {
        return floorPlanViewMode != null ? floorPlanViewMode : FloorPlanViewMode.PLAN_2D;
    }

    public void setFloorPlanViewMode(FloorPlanViewMode mode) {
        this.floorPlanViewMode = mode != null ? mode : FloorPlanViewMode.PLAN_2D;
    }

    public String getModuleNumberFormat() {
        return moduleNumberFormat != null && !moduleNumberFormat.isBlank()
                ? moduleNumberFormat : DEFAULT_MODULE_NUMBER_FORMAT;
    }

    public void setModuleNumberFormat(String format) {
        this.moduleNumberFormat = format != null && !format.isBlank() ? format : DEFAULT_MODULE_NUMBER_FORMAT;
    }

    public com.vjstb.ledscheme.model.ReceiverCardNumbering getReceiverCardNumbering() {
        return receiverCardNumbering != null
                ? receiverCardNumbering : com.vjstb.ledscheme.model.ReceiverCardNumbering.DEFAULT;
    }

    public void setReceiverCardNumbering(com.vjstb.ledscheme.model.ReceiverCardNumbering numbering) {
        this.receiverCardNumbering = numbering != null
                ? numbering : com.vjstb.ledscheme.model.ReceiverCardNumbering.DEFAULT;
    }

    public List<String> getControlRoomExportViews() {
        return controlRoomExportViews;
    }

    public void setControlRoomExportViews(List<String> controlRoomExportViews) {
        this.controlRoomExportViews = controlRoomExportViews;
    }

    public boolean isControlRoomExportSpec() {
        return controlRoomExportSpec == null || controlRoomExportSpec;
    }

    public void setControlRoomExportSpec(boolean value) {
        this.controlRoomExportSpec = value;
    }

    public boolean isScreensExportLegend() {
        return screensExportLegend == null || screensExportLegend;
    }

    public void setScreensExportLegend(boolean value) {
        this.screensExportLegend = value;
    }

    public boolean isScreensExportStats() {
        return screensExportStats == null || screensExportStats;
    }

    public void setScreensExportStats(boolean value) {
        this.screensExportStats = value;
    }

    /** См. {@link #outputParts}: {@code null} — выбор не делали. */
    public List<String> getOutputParts() {
        return outputParts;
    }

    public void setOutputParts(List<String> outputParts) {
        this.outputParts = outputParts;
    }

    public boolean isScreensExportTrusses() {
        return screensExportTrusses == null || screensExportTrusses;
    }

    public void setScreensExportTrusses(boolean value) {
        this.screensExportTrusses = value;
    }

    public boolean isScreensExportTrussLegend() {
        return screensExportTrussLegend == null || screensExportTrussLegend;
    }

    public void setScreensExportTrussLegend(boolean value) {
        this.screensExportTrussLegend = value;
    }

    /** true — тёмный бакет цветов Palette (см. Palette#applyTheme); ПРОИЗВОДНОЕ от
     *  {@link #lafStyle}, не отдельное состояние (Darcula считается тёмным,
     *  IntelliJ — светлым, см. {@code ui.LafStyle#isDark}). */
    public boolean isDarkTheme() {
        return !"flatlight".equals(getLafStyle()) && !"intellij".equals(getLafStyle());
    }

    /** Быстрый переключатель (см. MainMenuBar) — сбрасывает на "стандартный"
     *  вариант выбранной темы (flatdark/flatlight), теряя выбор Darcula/IntelliJ,
     *  если он был. Полный выбор из 4 вариантов — в PersonalizationDialog. */
    public void setDarkTheme(boolean darkTheme) {
        this.lafStyle = darkTheme ? "flatdark" : "flatlight";
    }

    public Map<String, KeyCombo> getKeyBindings() {
        return keyBindings;
    }

    public void setKeyBindings(Map<String, KeyCombo> keyBindings) {
        this.keyBindings = keyBindings != null ? keyBindings : new LinkedHashMap<>();
    }

    /** Действующая комбинация для действия — переназначенная пользователем, или
     *  встроенная по умолчанию, если пользователь её не менял. */
    public KeyCombo bindingFor(HotkeyAction action) {
        KeyCombo custom = keyBindings.get(action.getId());
        return custom != null ? custom : action.getDefaultCombo();
    }

    public UserProfile copy() {
        UserProfile p = new UserProfile();
        p.id = id;
        p.name = name;
        p.phase1Color = phase1Color;
        p.phase2Color = phase2Color;
        p.phase3Color = phase3Color;
        p.phaseNoneColor = phaseNoneColor;
        p.accentColor = accentColor;
        p.schemaInputSocketColor = schemaInputSocketColor;
        p.schemaOutputSocketColor = schemaOutputSocketColor;
        p.signalColors = signalColors != null ? new ArrayList<>(signalColors) : null;
        p.schemaRoleLineColors = schemaRoleLineColors != null ? new java.util.EnumMap<>(schemaRoleLineColors) : null;
        p.recentLineColors = recentLineColors != null ? new ArrayList<>(recentLineColors) : null;
        p.recentMaskColors = recentMaskColors != null ? new ArrayList<>(recentMaskColors) : null;
        p.layout = new LinkedHashMap<>(layout);
        p.previewWidgetEnabled = previewWidgetEnabled;
        p.inspectorDocked = inspectorDocked;
        p.projectTreePinned = projectTreePinned;
        p.canvasSnapToCenter = canvasSnapToCenter;
        p.stageVizGizmo = stageVizGizmo;
        p.snapThresholdPx = snapThresholdPx;
        p.snapStrengthPercent = snapStrengthPercent;
        p.signalSocketWiringEnabled = signalSocketWiringEnabled;
        p.powerSocketWiringEnabled = powerSocketWiringEnabled;
        p.signalChainEndpointSocketsEnabled = signalChainEndpointSocketsEnabled;
        p.powerChainEndpointSocketsEnabled = powerChainEndpointSocketsEnabled;
        p.signalSchemaAutoPopulateEnabled = signalSchemaAutoPopulateEnabled;
        p.powerSchemaAutoPopulateEnabled = powerSchemaAutoPopulateEnabled;
        p.foolProofWiringEnabled = foolProofWiringEnabled;
        p.schemaScreensAsWiringDiagram = schemaScreensAsWiringDiagram;
        p.schemaWireHops = schemaWireHops;
        p.schemaWireHopStyle = schemaWireHopStyle;
        p.preferencesMatrixView = preferencesMatrixView;
        p.cabinetPaletteViewMode = cabinetPaletteViewMode;
        p.signalGroupDisplay = signalGroupDisplay;
        p.powerGroupDisplay = powerGroupDisplay;
        p.signalDefaultOrientation = signalDefaultOrientation;
        p.powerDefaultOrientation = powerDefaultOrientation;
        p.newEdgeRouteMode = newEdgeRouteMode;
        p.schemaArrowPlacement = schemaArrowPlacement;
        p.orthogonalEdgeEditing = orthogonalEdgeEditing;
        p.schemaStylePreset = schemaStylePreset;
        p.schemaRenderMode = schemaRenderMode;
        p.exportSchemaStyle = exportSchemaStyle;
        p.schemaRouteStubPx = schemaRouteStubPx;
        p.schemaScreenEntrySideSignal = schemaScreenEntrySideSignal;
        p.schemaScreenEntrySidePower = schemaScreenEntrySidePower;
        p.schemaLabelPaddingPx = schemaLabelPaddingPx;
        p.signalSideScrollUnitPx = signalSideScrollUnitPx;
        p.loadTrackingEnabled = loadTrackingEnabled;
        p.exportLoadRingsEnabled = exportLoadRingsEnabled;
        p.powerUnitKw = powerUnitKw;
        p.uiShell = uiShell;
        p.quickCommands = new java.util.ArrayList<>(getQuickCommands());
        p.guideSimple = guideSimple;
        p.workspaceDesks = new java.util.ArrayList<>(getWorkspaceDesks());
        p.maskLogoImagePath = maskLogoImagePath;
        p.maskPreviewResolution = maskPreviewResolution;
        p.exportRootFolder = exportRootFolder;
        p.powerSceneStatsEnabled = powerSceneStatsEnabled;
        p.phaseImbalanceEnabled = phaseImbalanceEnabled;
        p.phaseImbalanceThresholdPercent = phaseImbalanceThresholdPercent;
        p.signalSceneStatsEnabled = signalSceneStatsEnabled;
        p.lafStyle = lafStyle;
        p.fontFamily = fontFamily;
        p.docExportDpi = docExportDpi;
        p.docExportFormat = docExportFormat;
        p.docExportQuality = docExportQuality;
        p.uiScalePercent = uiScalePercent;
        p.floorPlanViewMode = floorPlanViewMode;
        p.moduleNumberFormat = moduleNumberFormat;
        p.receiverCardNumbering = receiverCardNumbering;
        p.screensExportLegend = screensExportLegend;
        p.screensExportStats = screensExportStats;
        p.outputParts = outputParts != null ? new ArrayList<>(outputParts) : null;
        p.screensExportTrusses = screensExportTrusses;
        p.screensExportTrussLegend = screensExportTrussLegend;
        p.controlRoomExportViews = controlRoomExportViews != null ? new ArrayList<>(controlRoomExportViews) : null;
        p.controlRoomExportSpec = controlRoomExportSpec;
        p.keyBindings = new LinkedHashMap<>();
        for (Map.Entry<String, KeyCombo> en : keyBindings.entrySet()) {
            p.keyBindings.put(en.getKey(), en.getValue().copy());
        }
        return p;
    }
}
