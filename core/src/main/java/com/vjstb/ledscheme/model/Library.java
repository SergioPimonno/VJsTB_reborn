package com.vjstb.ledscheme.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Общие справочники (библиотека), не привязанные к конкретному проекту —
 * персистятся отдельно от {@link Workspace} (см. {@code store.LibraryStore}),
 * чтобы их можно было синхронизировать с сервером (v2.0) независимо от
 * проектов/сцен пользователя.
 */
public class Library {

    /** Personal, versioned visual templates; frozen project instances never resolve against this live list. */
    private List<FreeStructure.Template> freeStructureTemplates = List.of();
    public List<FreeStructure.Template> getFreeStructureTemplates() { return freeStructureTemplates; }
    public void setFreeStructureTemplates(List<FreeStructure.Template> templates) {
        var checked = templates == null ? List.<FreeStructure.Template>of() : List.copyOf(templates);
        var ids = new java.util.HashSet<String>();
        for (var t : checked) if (!ids.add(t.templateId())) throw new IllegalArgumentException("Duplicate template ID");
        freeStructureTemplates = checked;
    }
    /** Server-managed questionnaire, interpreted by the optional equipment addon. */
    private String equipmentChecklistJson;
    public String getEquipmentChecklistJson() { return equipmentChecklistJson; }
    public void setEquipmentChecklistJson(String value) { equipmentChecklistJson = value; }


    private List<CabinetType> cabinetTypes = new ArrayList<>();
    /** Библиотека типов контроллеров (аналог SmartLCT: модель, число портов, лимит на порт). */
    private List<ControllerType> controllerTypes = new ArrayList<>();
    /** Библиотека пресетов оборудования (медиасерверы/видеопроцессоры/конвертеры и т.д.)
     *  для быстрой вставки узлов общей схемы. */
    private List<EquipmentPreset> equipmentPresets = new ArrayList<>();
    /** Библиотека пользовательских кабелей/переходников (например «CEE 16A →
     *  TrueCON») — дополняет встроенные пресеты в WireLabelDialog/PowerConnectorsConfigDialog. */
    private List<CableType> cableTypes = new ArrayList<>();
    /** Справочник видов интерфейса (HDMI/DisplayPort/SDI/...) и их версий — общий
     *  для карт оборудования, кабелей и подписи связи схемы (см. InterfaceType). */
    private List<InterfaceType> interfaceTypes = new ArrayList<>();
    /** Каталоги доступных длин катушек по типам провода (см. CableLengthProfile) —
     *  для автоокругления в спецификации коммутации (service.CableSpecCalc). */
    private List<CableLengthProfile> cableLengthProfiles = new ArrayList<>();
    /** Библиотека моделей подъёмного оборудования (лебёдки/тали) с паспортной
     *  грузоподъёмностью (WLL) — см. HoistType, RIGGING_CALC_NOTES.md и
     *  {@code Screen#riggingHoistTypeId}. */
    private List<HoistType> hoistTypes = new ArrayList<>();
    /** Библиотека типоразмерных рядов ферм подвеса (список доступных длин сегментов) —
     *  см. TrussProfile, RIGGING_CALC_NOTES.md и {@code Screen#riggingTrussProfileId}. */
    private List<TrussProfile> trussProfiles = new ArrayList<>();
    /** Библиотека элементов наземного конструктива (рамы/короткие рамы/стаканы/
     *  контейнеры балласта) — см. StructureFrameType, STRUCTURE_CALC_NOTES.md и
     *  {@code Screen#structureFrameTypeId} и соседние FK-поля. */
    private List<StructureFrameType> structureFrameTypes = new ArrayList<>();
    /** Библиотека типов транспортировочных кофров (габариты/вес/лимит штабелирования) —
     *  см. CaseType и VEHICLE_CALC_NOTES.md. В отличие от hoistTypes/structureFrameTypes
     *  на эти id нет персистентных FK нигде в проектных данных. */
    private List<CaseType> caseTypes = new ArrayList<>();
    /** Библиотека типов машин (габариты кузова, грузоподъёмность) — см. VehicleType
     *  и VEHICLE_CALC_NOTES.md. */
    private List<VehicleType> vehicleTypes = new ArrayList<>();
    /** Библиотека типов сетевого оборудования (свитчи/роутеры/точки доступа/...) —
     *  см. NetworkDeviceType и NETWORK_MANAGER_NOTES.md. Как и caseTypes/vehicleTypes,
     *  на эти id нет персистентных FK нигде в проектных данных, кроме {@code
     *  NetworkDevicePlacement#deviceTypeId} (данные ПРОЕКТА, не библиотеки). */
    private List<NetworkDeviceType> networkDeviceTypes = new ArrayList<>();
    /** Прочее оборудование пультовой (пульты, мониторы-проверки, ИБП…) — см. RoomEquipmentType и
     *  docs/control-room-planner/PLAN.md. На id ссылаются раскладки пультовой ({@link RoomLibRef}); потерянная
     *  ссылка не ломает раскладку, позиция показывается как «неизвестная». */
    private List<RoomEquipmentType> roomEquipmentTypes = new ArrayList<>();
    /** Мебель, напольные станки и мониторы Планера пультовой — см. RoomFurnitureType. */
    private List<RoomFurnitureType> roomFurnitureTypes = new ArrayList<>();
    /** Приёмные карты модульных экранов (кабинеты с флагом {@code CabinetType#receiverCardSeparate}) — см.
     *  ReceiverCardType и docs/receiver-cards/PLAN.md. Старые library.json без поля читаются с пустым списком. */
    private List<ReceiverCardType> receiverCardTypes = new ArrayList<>();
    /** Блоки питания модульных экранов — см. PowerSupplyType и docs/receiver-cards/PLAN.md. */
    private List<PowerSupplyType> powerSupplyTypes = new ArrayList<>();
    /** Личные габариты позиций библиотеки, у которых общих данных нет (запрос 2026-10-23: пользователь указывает
     *  габариты сам, не дожидаясь сервера). Ключ — {@link RoomLibRef#key()}; используется Планером пультовой,
     *  только пока в самой позиции габаритов не хватает — как только администратор заполнит общие, они главнее. */
    private Map<String, PhysicalSpec> physicalOverrides = new LinkedHashMap<>();
    /** Серии оборудования (H-серия Novastar, VFC Disguise — общий каталог карт на модели, запрос
     *  2026-10-02). Личный список в клиенте пока не редактируется (серии заводятся в админ-консоли и
     *  приходят с сервера в {@link #sharedEquipmentSeries}); поле нужно механизму синхронизации
     *  ({@code AppModel#applyOne} работает с парой «общее + личное»). */
    private List<EquipmentSeries> equipmentSeries = new ArrayList<>();
    /** Подкатегории оборудования под "Прочее оборудование" — общая справочная
     *  данные (Task #135/v2.0), редактируется только через отдельную админ-консоль
     *  (ledscheme-admin), синхронизируется с сервера (вид EQUIPMENT_CUSTOM_CATEGORY,
     *  ключ карты — id записи на сервере, значение — текущее название) — см.
     *  EquipmentPreset.customCategoryLabel (которое хранит само название, не id;
     *  карта здесь нужна ТОЛЬКО чтобы переименование по id на сервере корректно
     *  подменяло старое название при повторном синке, а не плодило дубликат).
     *  Заменяет прежнее локальное customEquipmentCategories (Task #106/v1.6) —
     *  категория оборудования — это общий справочник, а не настройка воркспейса. */
    private Map<String, String> serverCustomEquipmentCategoriesById = new LinkedHashMap<>();
    /** Переопределение ПОДПИСИ встроенной категории оборудования (см. SchemaNodeType),
     *  ключ — имя константы enum (SOURCE, DISTRO, ...), значение — новый текст,
     *  который видит пользователь (см. AppModel.categoryLabel). Общая справочная
     *  данные, синхронизируется с сервера (синглтон-вид EQUIPMENT_CATEGORY_LABELS) —
     *  заменяет прежнее локальное equipmentCategoryLabelOverrides (Task #106/v1.6). */
    private Map<String, String> serverEquipmentCategoryLabels = new LinkedHashMap<>();
    /** Текст «Руководства»/«Приветствия» — общая справочная данные, синхронизируется
     *  с сервера (синглтон-виды GUIDE_TEXT/ONBOARDING_TEXT), редактируется только
     *  через ledscheme-admin (Task #135/v2.0). Пусто, пока ничего не синхронизировано —
     *  тогда GuideDialog/OnboardingDialog показывают свои встроенные DEFAULT_SECTIONS. */
    private List<ContentSection> guideSections = new ArrayList<>();
    private List<ContentSection> onboardingSections = new ArrayList<>();
    /** Пошаговые интерактивные сценарии (см. {@link Scenario}) — та же общая
     *  справочная данные, что и guideSections/onboardingSections, синглтон-вид
     *  INTERACTIVE_SCENARIOS, редактируется только через ledscheme-admin. */
    private List<Scenario> interactiveScenarios = new ArrayList<>();
    /** Каталог доступных подписей "Тип разъёма" в диалоге разъёмов питания
     *  распределения (см. PowerConnectorPreset, ui.PowerConnectorsConfigDialog) —
     *  раньше это был десяток имён, жёстко зашитых в код (баг-репорт 2026-09-30).
     *  Инициализатор поля — тот же набор, что был жёстко зашит, поэтому у ВСЕХ
     *  воркспейсов (и новых, и уже существующих файлов library.json, где этого
     *  поля ещё нет) список по умолчанию совпадает со старым поведением; явно
     *  сохранённый пользователем пустой список ({@code []} в JSON) уважается —
     *  Jackson тогда перезаписывает это значение при десериализации. */
    private List<PowerConnectorPreset> powerConnectorPresets = defaultPowerConnectorPresets();

    private static List<PowerConnectorPreset> defaultPowerConnectorPresets() {
        List<PowerConnectorPreset> defaults = new ArrayList<>();
        for (String name : new String[]{"PowerCon TRUE1", "PowerCon 20A", "CEE 16A", "CEE 32A", "CEE 63A",
                "CEE 125A", "Schuko", "IEC C13", "IEC C19", "Powerlock"}) {
            defaults.add(new PowerConnectorPreset(name));
        }
        return defaults;
    }

    /** Общая библиотека компании ("GTO") — кэш последней синхронизации с сервером
     *  (Task #135/v2.0: "личная библиотека у каждого нулевая"), read-only в клиенте
     *  (редактируется только через ledscheme-admin либо через "Предложить…" →
     *  одобрение). {@code cabinetTypes}/{@code controllerTypes}/... выше — ЛИЧНАЯ
     *  библиотека, свободно редактируется, стартует пустой у каждого пользователя;
     *  когда личная запись "продвигается" (одобрено предложение/то же имя пришло
     *  с сервера), она переезжает сюда и пропадает из личного списка — см.
     *  AppModel.applyOne. Объединённый вид для UI/пикеров — AppModel.getCabinetTypes()
     *  и аналоги (личное ++ общее). */
    private List<CabinetType> sharedCabinetTypes = new ArrayList<>();
    private List<ControllerType> sharedControllerTypes = new ArrayList<>();
    private List<EquipmentPreset> sharedEquipmentPresets = new ArrayList<>();
    private List<CableType> sharedCableTypes = new ArrayList<>();
    private List<InterfaceType> sharedInterfaceTypes = new ArrayList<>();
    private List<CableLengthProfile> sharedCableLengthProfiles = new ArrayList<>();
    private List<HoistType> sharedHoistTypes = new ArrayList<>();
    private List<TrussProfile> sharedTrussProfiles = new ArrayList<>();
    private List<StructureFrameType> sharedStructureFrameTypes = new ArrayList<>();
    private List<CaseType> sharedCaseTypes = new ArrayList<>();
    private List<VehicleType> sharedVehicleTypes = new ArrayList<>();
    private List<NetworkDeviceType> sharedNetworkDeviceTypes = new ArrayList<>();
    private List<RoomEquipmentType> sharedRoomEquipmentTypes = new ArrayList<>();
    private List<RoomFurnitureType> sharedRoomFurnitureTypes = new ArrayList<>();
    private List<ReceiverCardType> sharedReceiverCardTypes = new ArrayList<>();
    private List<PowerSupplyType> sharedPowerSupplyTypes = new ArrayList<>();
    private List<EquipmentSeries> sharedEquipmentSeries = new ArrayList<>();
    /** Шаблоны ТЗ на контент, пришедшие с сервера (вид {@code TZ_TEMPLATE}, шаблоны команды). Личные шаблоны лежат отдельно:
     *  {@code service.tz.TzTemplateStore} (файл {@code tz-templates.json}) — в общую библиотеку они попадают через предложение модератору. */
    private List<TzTemplate> sharedTzTemplates = new ArrayList<>();

    public List<CabinetType> getCabinetTypes() {
        return cabinetTypes;
    }

    public void setCabinetTypes(List<CabinetType> cabinetTypes) {
        this.cabinetTypes = cabinetTypes;
    }

    public List<ControllerType> getControllerTypes() {
        return controllerTypes;
    }

    public void setControllerTypes(List<ControllerType> controllerTypes) {
        this.controllerTypes = controllerTypes;
    }

    public List<EquipmentPreset> getEquipmentPresets() {
        return equipmentPresets;
    }

    public void setEquipmentPresets(List<EquipmentPreset> equipmentPresets) {
        this.equipmentPresets = equipmentPresets;
    }

    public List<CableType> getCableTypes() {
        return cableTypes;
    }

    public void setCableTypes(List<CableType> cableTypes) {
        this.cableTypes = cableTypes;
    }

    public List<InterfaceType> getInterfaceTypes() {
        return interfaceTypes;
    }

    public void setInterfaceTypes(List<InterfaceType> interfaceTypes) {
        this.interfaceTypes = interfaceTypes;
    }

    public List<CableLengthProfile> getCableLengthProfiles() {
        return cableLengthProfiles;
    }

    public void setCableLengthProfiles(List<CableLengthProfile> cableLengthProfiles) {
        this.cableLengthProfiles = cableLengthProfiles;
    }

    public List<HoistType> getHoistTypes() {
        return hoistTypes;
    }

    public void setHoistTypes(List<HoistType> hoistTypes) {
        this.hoistTypes = hoistTypes;
    }

    public List<TrussProfile> getTrussProfiles() {
        return trussProfiles;
    }

    public void setTrussProfiles(List<TrussProfile> trussProfiles) {
        this.trussProfiles = trussProfiles;
    }

    public List<StructureFrameType> getStructureFrameTypes() {
        return structureFrameTypes;
    }

    public void setStructureFrameTypes(List<StructureFrameType> structureFrameTypes) {
        this.structureFrameTypes = structureFrameTypes;
    }

    public List<CaseType> getCaseTypes() {
        return caseTypes;
    }

    public void setCaseTypes(List<CaseType> caseTypes) {
        this.caseTypes = caseTypes;
    }

    public List<VehicleType> getVehicleTypes() {
        return vehicleTypes;
    }

    public void setVehicleTypes(List<VehicleType> vehicleTypes) {
        this.vehicleTypes = vehicleTypes;
    }

    public List<EquipmentSeries> getEquipmentSeries() {
        return equipmentSeries;
    }

    public void setEquipmentSeries(List<EquipmentSeries> equipmentSeries) {
        this.equipmentSeries = equipmentSeries != null ? equipmentSeries : new ArrayList<>();
    }

    public List<EquipmentSeries> getSharedEquipmentSeries() {
        return sharedEquipmentSeries;
    }

    public void setSharedEquipmentSeries(List<EquipmentSeries> sharedEquipmentSeries) {
        this.sharedEquipmentSeries = sharedEquipmentSeries != null ? sharedEquipmentSeries : new ArrayList<>();
    }

    public List<NetworkDeviceType> getNetworkDeviceTypes() {
        return networkDeviceTypes;
    }

    public void setNetworkDeviceTypes(List<NetworkDeviceType> networkDeviceTypes) {
        this.networkDeviceTypes = networkDeviceTypes;
    }

    public Map<String, String> getServerCustomEquipmentCategoriesById() {
        return serverCustomEquipmentCategoriesById;
    }

    public void setServerCustomEquipmentCategoriesById(Map<String, String> serverCustomEquipmentCategoriesById) {
        this.serverCustomEquipmentCategoriesById = serverCustomEquipmentCategoriesById;
    }

    public Map<String, String> getServerEquipmentCategoryLabels() {
        return serverEquipmentCategoryLabels;
    }

    public void setServerEquipmentCategoryLabels(Map<String, String> serverEquipmentCategoryLabels) {
        this.serverEquipmentCategoryLabels = serverEquipmentCategoryLabels;
    }

    public List<ContentSection> getGuideSections() {
        return guideSections;
    }

    public void setGuideSections(List<ContentSection> guideSections) {
        this.guideSections = guideSections;
    }

    public List<ContentSection> getOnboardingSections() {
        return onboardingSections;
    }

    public void setOnboardingSections(List<ContentSection> onboardingSections) {
        this.onboardingSections = onboardingSections;
    }

    public List<Scenario> getInteractiveScenarios() {
        return interactiveScenarios;
    }

    public void setInteractiveScenarios(List<Scenario> interactiveScenarios) {
        this.interactiveScenarios = interactiveScenarios;
    }

    public List<PowerConnectorPreset> getPowerConnectorPresets() {
        return powerConnectorPresets;
    }

    public void setPowerConnectorPresets(List<PowerConnectorPreset> powerConnectorPresets) {
        this.powerConnectorPresets = powerConnectorPresets;
    }

    public List<CabinetType> getSharedCabinetTypes() {
        return sharedCabinetTypes;
    }

    public void setSharedCabinetTypes(List<CabinetType> sharedCabinetTypes) {
        this.sharedCabinetTypes = sharedCabinetTypes;
    }

    public List<ControllerType> getSharedControllerTypes() {
        return sharedControllerTypes;
    }

    public void setSharedControllerTypes(List<ControllerType> sharedControllerTypes) {
        this.sharedControllerTypes = sharedControllerTypes;
    }

    public List<EquipmentPreset> getSharedEquipmentPresets() {
        return sharedEquipmentPresets;
    }

    public void setSharedEquipmentPresets(List<EquipmentPreset> sharedEquipmentPresets) {
        this.sharedEquipmentPresets = sharedEquipmentPresets;
    }

    public List<CableType> getSharedCableTypes() {
        return sharedCableTypes;
    }

    public void setSharedCableTypes(List<CableType> sharedCableTypes) {
        this.sharedCableTypes = sharedCableTypes;
    }

    public List<InterfaceType> getSharedInterfaceTypes() {
        return sharedInterfaceTypes;
    }

    public void setSharedInterfaceTypes(List<InterfaceType> sharedInterfaceTypes) {
        this.sharedInterfaceTypes = sharedInterfaceTypes;
    }

    public List<CableLengthProfile> getSharedCableLengthProfiles() {
        return sharedCableLengthProfiles;
    }

    public void setSharedCableLengthProfiles(List<CableLengthProfile> sharedCableLengthProfiles) {
        this.sharedCableLengthProfiles = sharedCableLengthProfiles;
    }

    public List<HoistType> getSharedHoistTypes() {
        return sharedHoistTypes;
    }

    public void setSharedHoistTypes(List<HoistType> sharedHoistTypes) {
        this.sharedHoistTypes = sharedHoistTypes;
    }

    public List<TrussProfile> getSharedTrussProfiles() {
        return sharedTrussProfiles;
    }

    public void setSharedTrussProfiles(List<TrussProfile> sharedTrussProfiles) {
        this.sharedTrussProfiles = sharedTrussProfiles;
    }

    public List<StructureFrameType> getSharedStructureFrameTypes() {
        return sharedStructureFrameTypes;
    }

    public void setSharedStructureFrameTypes(List<StructureFrameType> sharedStructureFrameTypes) {
        this.sharedStructureFrameTypes = sharedStructureFrameTypes;
    }

    public List<CaseType> getSharedCaseTypes() {
        return sharedCaseTypes;
    }

    public void setSharedCaseTypes(List<CaseType> sharedCaseTypes) {
        this.sharedCaseTypes = sharedCaseTypes;
    }

    public List<VehicleType> getSharedVehicleTypes() {
        return sharedVehicleTypes;
    }

    public void setSharedVehicleTypes(List<VehicleType> sharedVehicleTypes) {
        this.sharedVehicleTypes = sharedVehicleTypes;
    }

    public List<NetworkDeviceType> getSharedNetworkDeviceTypes() {
        return sharedNetworkDeviceTypes;
    }

    public void setSharedNetworkDeviceTypes(List<NetworkDeviceType> sharedNetworkDeviceTypes) {
        this.sharedNetworkDeviceTypes = sharedNetworkDeviceTypes;
    }

    /** Общее, затем личное — см. class-javadoc про общую/личную библиотеку. */
    public CabinetType cabinetTypeById(String id) {
        if (id == null) {
            return null;
        }
        for (CabinetType ct : sharedCabinetTypes) {
            if (ct.getId().equals(id)) {
                return ct;
            }
        }
        for (CabinetType ct : cabinetTypes) {
            if (ct.getId().equals(id)) {
                return ct;
            }
        }
        return null;
    }

    public ControllerType controllerTypeById(String id) {
        if (id == null) {
            return null;
        }
        for (ControllerType ct : sharedControllerTypes) {
            if (ct.getId().equals(id)) {
                return ct;
            }
        }
        for (ControllerType ct : controllerTypes) {
            if (ct.getId().equals(id)) {
                return ct;
            }
        }
        return null;
    }

    /** Общее, затем личное — см. class-javadoc про общую/личную библиотеку. */
    public HoistType hoistTypeById(String id) {
        if (id == null) {
            return null;
        }
        for (HoistType h : sharedHoistTypes) {
            if (h.getId().equals(id)) {
                return h;
            }
        }
        for (HoistType h : hoistTypes) {
            if (h.getId().equals(id)) {
                return h;
            }
        }
        return null;
    }

    /** Общее, затем личное — см. class-javadoc про общую/личную библиотеку. */
    public TrussProfile trussProfileById(String id) {
        if (id == null) {
            return null;
        }
        for (TrussProfile t : sharedTrussProfiles) {
            if (t.getId().equals(id)) {
                return t;
            }
        }
        for (TrussProfile t : trussProfiles) {
            if (t.getId().equals(id)) {
                return t;
            }
        }
        return null;
    }

    /** Общее, затем личное — см. class-javadoc про общую/личную библиотеку. */
    public StructureFrameType structureFrameTypeById(String id) {
        if (id == null) {
            return null;
        }
        for (StructureFrameType t : sharedStructureFrameTypes) {
            if (t.getId().equals(id)) {
                return t;
            }
        }
        for (StructureFrameType t : structureFrameTypes) {
            if (t.getId().equals(id)) {
                return t;
            }
        }
        return null;
    }

    /** Общее, затем личное — см. class-javadoc про общую/личную библиотеку. */
    public CaseType caseTypeById(String id) {
        if (id == null) {
            return null;
        }
        for (CaseType c : sharedCaseTypes) {
            if (c.getId().equals(id)) {
                return c;
            }
        }
        for (CaseType c : caseTypes) {
            if (c.getId().equals(id)) {
                return c;
            }
        }
        return null;
    }

    public Map<String, PhysicalSpec> getPhysicalOverrides() {
        return physicalOverrides;
    }

    public void setPhysicalOverrides(Map<String, PhysicalSpec> physicalOverrides) {
        this.physicalOverrides = physicalOverrides == null ? new LinkedHashMap<>() : physicalOverrides;
    }

    public List<RoomEquipmentType> getRoomEquipmentTypes() {
        return roomEquipmentTypes;
    }

    public void setRoomEquipmentTypes(List<RoomEquipmentType> roomEquipmentTypes) {
        this.roomEquipmentTypes = roomEquipmentTypes;
    }

    public List<RoomFurnitureType> getRoomFurnitureTypes() {
        return roomFurnitureTypes;
    }

    public void setRoomFurnitureTypes(List<RoomFurnitureType> roomFurnitureTypes) {
        this.roomFurnitureTypes = roomFurnitureTypes;
    }

    public List<RoomEquipmentType> getSharedRoomEquipmentTypes() {
        return sharedRoomEquipmentTypes;
    }

    public void setSharedRoomEquipmentTypes(List<RoomEquipmentType> sharedRoomEquipmentTypes) {
        this.sharedRoomEquipmentTypes = sharedRoomEquipmentTypes;
    }

    public List<RoomFurnitureType> getSharedRoomFurnitureTypes() {
        return sharedRoomFurnitureTypes;
    }

    public void setSharedRoomFurnitureTypes(List<RoomFurnitureType> sharedRoomFurnitureTypes) {
        this.sharedRoomFurnitureTypes = sharedRoomFurnitureTypes;
    }

    public List<ReceiverCardType> getReceiverCardTypes() {
        return receiverCardTypes;
    }

    public void setReceiverCardTypes(List<ReceiverCardType> receiverCardTypes) {
        this.receiverCardTypes = receiverCardTypes == null ? new ArrayList<>() : receiverCardTypes;
    }

    public List<ReceiverCardType> getSharedReceiverCardTypes() {
        return sharedReceiverCardTypes;
    }

    public void setSharedReceiverCardTypes(List<ReceiverCardType> sharedReceiverCardTypes) {
        this.sharedReceiverCardTypes = sharedReceiverCardTypes == null ? new ArrayList<>() : sharedReceiverCardTypes;
    }

    public List<PowerSupplyType> getPowerSupplyTypes() {
        return powerSupplyTypes;
    }

    public void setPowerSupplyTypes(List<PowerSupplyType> powerSupplyTypes) {
        this.powerSupplyTypes = powerSupplyTypes == null ? new ArrayList<>() : powerSupplyTypes;
    }

    public List<TzTemplate> getSharedTzTemplates() {
        return sharedTzTemplates;
    }

    public void setSharedTzTemplates(List<TzTemplate> sharedTzTemplates) {
        this.sharedTzTemplates = sharedTzTemplates == null ? new ArrayList<>() : sharedTzTemplates;
    }

    public List<PowerSupplyType> getSharedPowerSupplyTypes() {
        return sharedPowerSupplyTypes;
    }

    public void setSharedPowerSupplyTypes(List<PowerSupplyType> sharedPowerSupplyTypes) {
        this.sharedPowerSupplyTypes = sharedPowerSupplyTypes == null ? new ArrayList<>() : sharedPowerSupplyTypes;
    }

    /** Общее, затем личное — см. class-javadoc про общую/личную библиотеку. */
    public ReceiverCardType receiverCardTypeById(String id) {
        if (id == null) {
            return null;
        }
        for (ReceiverCardType t : sharedReceiverCardTypes) {
            if (t.getId().equals(id)) {
                return t;
            }
        }
        for (ReceiverCardType t : receiverCardTypes) {
            if (t.getId().equals(id)) {
                return t;
            }
        }
        return null;
    }

    /** Общее, затем личное — см. class-javadoc про общую/личную библиотеку. */
    public PowerSupplyType powerSupplyTypeById(String id) {
        if (id == null) {
            return null;
        }
        for (PowerSupplyType t : sharedPowerSupplyTypes) {
            if (t.getId().equals(id)) {
                return t;
            }
        }
        for (PowerSupplyType t : powerSupplyTypes) {
            if (t.getId().equals(id)) {
                return t;
            }
        }
        return null;
    }

    /** Общее, затем личное — см. class-javadoc про общую/личную библиотеку. */
    public RoomEquipmentType roomEquipmentTypeById(String id) {
        if (id == null) {
            return null;
        }
        for (RoomEquipmentType t : sharedRoomEquipmentTypes) {
            if (t.getId().equals(id)) {
                return t;
            }
        }
        for (RoomEquipmentType t : roomEquipmentTypes) {
            if (t.getId().equals(id)) {
                return t;
            }
        }
        return null;
    }

    /** Общее, затем личное — см. class-javadoc про общую/личную библиотеку. */
    public RoomFurnitureType roomFurnitureTypeById(String id) {
        if (id == null) {
            return null;
        }
        for (RoomFurnitureType t : sharedRoomFurnitureTypes) {
            if (t.getId().equals(id)) {
                return t;
            }
        }
        for (RoomFurnitureType t : roomFurnitureTypes) {
            if (t.getId().equals(id)) {
                return t;
            }
        }
        return null;
    }

    /** Общее, затем личное — см. class-javadoc про общую/личную библиотеку. */
    public VehicleType vehicleTypeById(String id) {
        if (id == null) {
            return null;
        }
        for (VehicleType v : sharedVehicleTypes) {
            if (v.getId().equals(id)) {
                return v;
            }
        }
        for (VehicleType v : vehicleTypes) {
            if (v.getId().equals(id)) {
                return v;
            }
        }
        return null;
    }

    /** Общее, затем личное — см. class-javadoc про общую/личную библиотеку. */
    public NetworkDeviceType networkDeviceTypeById(String id) {
        if (id == null) {
            return null;
        }
        for (NetworkDeviceType t : sharedNetworkDeviceTypes) {
            if (t.getId().equals(id)) {
                return t;
            }
        }
        for (NetworkDeviceType t : networkDeviceTypes) {
            if (t.getId().equals(id)) {
                return t;
            }
        }
        return null;
    }
}
