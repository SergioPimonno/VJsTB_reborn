package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.CardLoadout;
import java.util.*;
import java.util.function.*;

/** Library edits use explicit field schemas, detached validation and normal model persistence.
 * They never join scene undo/atomic batches. Shared records must be copied, never silently overwritten. */
public final class LibraryWriteOps {
    private LibraryWriteOps() { }
    record Kind<T>(String name,Class<T> type,Function<AppModel,List<T>> entries,
                           BiPredicate<AppModel,String> shared,BiFunction<AppModel,T,T> create,
                           BiConsumer<AppModel,T> update,BiConsumer<AppModel,String> delete) { }
    public static void register(ApiRegistry r) {
        for (Kind<?> k : kinds()) add(r,k);
        r.register(ApiOperation.op("library.interfaces.setDefaultRole",ApiScope.WRITE).title("Роль интерфейса по умолчанию")
                .description("Как в библиотеке UI: меняет только defaultRole, включая общий вид интерфейса. Имена/версии/серии редактирует администратор. Ctrl+Z нет.")
                .ownUndo().requiresRevision().params(ApiJson.object().string("id","id интерфейса",true)
                        .object("fields","defaultRole или null для автоматического",true,roleFields()).build())
                .handler((c,p)->{var t=find(c.model().getInterfaceTypes(),ApiJson.requireText(p,"id"));
                    JsonNode role=p.path("fields").get("defaultRole"); if(role==null)throw ApiException.badRequest("Укажите defaultRole");
                    c.model().updateInterfaceTypeDefaultRole(t,role.isNull()?null:InterfaceRole.valueOf(role.asText()));return tree(t); }));

        r.register(ApiOperation.op("library.interfaces.delete",ApiScope.WRITE).title("Удалить личный интерфейс")
                .description("Удаляет личную запись справочника интерфейсов как UI. Общие записи запрещены; подписи и роли уже созданных гнёзд сохраняются. Без Ctrl+Z, требуется baseRevision.")
                .ownUndo().requiresRevision().params(ApiJson.object().string("id","Личный интерфейс",true).build())
                .handler((c,p)->{String id=ApiJson.requireText(p,"id");find(c.model().getInterfaceTypes(),id);if(c.model().isSharedInterfaceType(id))throw ApiException.forbidden("Общий интерфейс удалить нельзя");c.model().deleteInterfaceType(id);return ApiJson.MAPPER.createObjectNode().put("deletedId",id);}));
        r.register(ApiOperation.op("library.cabinets.palette.enableAll",ApiScope.WRITE).title("Показать все личные кабинеты в палитре")
                .description("Штатная команда палитры: включает visibleInPalette у всех личных типов; общие не меняет. Для отдельных типов — library.cabinets.update. Без Ctrl+Z.")
                .ownUndo().requiresRevision().handler((c,p)->{c.model().enableAllInPalette();return ApiJson.MAPPER.valueToTree(c.model().getPaletteCabinetTypes());}));
        r.register(ApiOperation.op("library.physical.get",ApiScope.READ).title("Личные габариты позиции").description("Читает личное переопределение физических параметров и число раскладок, использующих запись; без изменения библиотеки.")
                .params(refParams().build()).handler((c,p)->{RoomLibRef ref=ref(c.model(),p);ObjectNode out=tree(ref);
                    out.set("override",treeOrNull(c.model().getPhysicalOverrides().get(ref.key())));out.put("layoutReferences",c.model().countRoomLayoutReferences(ref));return out;}));
        ObjectNode physicalFields=LibrarySchemas.obj();LibrarySchemas.field(physicalFields,"physical",LibrarySchemas.nullable(LibrarySchemas.physical()));
        physicalFields.putArray("required").add("physical");
        r.register(ApiOperation.op("library.physical.set",ApiScope.WRITE).title("Задать личные габариты позиции")
                .description("Личное переопределение габаритов и частей, в том числе общей записи. null удаляет переопределение. Применяется ко всем раскладкам, Ctrl+Z нет.")
                .ownUndo().requiresRevision().params(refParams().object("fields","Габариты",true,physicalFields).build())
                .handler((c,p)->{RoomLibRef ref=ref(c.model(),p);JsonNode n=p.path("fields").path("physical");
                    c.model().setPhysicalOverride(ref,n.isNull()?null:convert(n,PhysicalSpec.class));return treeOrNull(c.model().getPhysicalOverrides().get(ref.key()));}));
    }
    static List<Kind<?>> kinds() {
        List<Kind<?>> list = new ArrayList<>();
        list.add(new Kind<>("cabinets",CabinetType.class,AppModel::getCabinetTypes,AppModel::isSharedCabinetType,
                (m,x)->m.addCabinetType(x),AppModel::updateCabinetType,AppModel::deleteCabinetType));
        list.add(new Kind<>("cableLengths",CableLengthProfile.class,AppModel::getCableLengthProfiles,AppModel::isSharedCableLengthProfile,
                (m,x)->m.addCableLengthProfile(x),AppModel::updateCableLengthProfile,AppModel::deleteCableLengthProfile));
        list.add(new Kind<>("hoists",HoistType.class,AppModel::getHoistTypes,AppModel::isSharedHoistType,
                (m,x)->m.addHoistType(x),AppModel::updateHoistType,AppModel::deleteHoistType));
        list.add(new Kind<>("trusses",TrussProfile.class,AppModel::getTrussProfiles,AppModel::isSharedTrussProfile,
                (m,x)->m.addTrussProfile(x),AppModel::updateTrussProfile,AppModel::deleteTrussProfile));
        list.add(new Kind<>("structureFrames",StructureFrameType.class,AppModel::getStructureFrameTypes,AppModel::isSharedStructureFrameType,
                (m,x)->m.addStructureFrameType(x),AppModel::updateStructureFrameType,AppModel::deleteStructureFrameType));
        list.add(new Kind<>("cases",CaseType.class,AppModel::getCaseTypes,AppModel::isSharedCaseType,
                (m,x)->m.addCaseType(x),AppModel::updateCaseType,AppModel::deleteCaseType));
        list.add(new Kind<>("vehicles",VehicleType.class,AppModel::getVehicleTypes,AppModel::isSharedVehicleType,
                (m,x)->m.addVehicleType(x),AppModel::updateVehicleType,AppModel::deleteVehicleType));
        list.add(new Kind<>("roomEquipment",RoomEquipmentType.class,AppModel::getRoomEquipmentTypes,AppModel::isSharedRoomEquipmentType,
                (m,x)->m.addRoomEquipmentType(x),AppModel::updateRoomEquipmentType,AppModel::deleteRoomEquipmentType));
        list.add(new Kind<>("roomFurniture",RoomFurnitureType.class,AppModel::getRoomFurnitureTypes,AppModel::isSharedRoomFurnitureType,
                (m,x)->m.addRoomFurnitureType(x),AppModel::updateRoomFurnitureType,AppModel::deleteRoomFurnitureType));
        list.add(new Kind<>("receiverCards",ReceiverCardType.class,AppModel::getReceiverCardTypes,AppModel::isSharedReceiverCardType,
                (m,x)->m.addReceiverCardType(x),AppModel::updateReceiverCardType,AppModel::deleteReceiverCardType));
        list.add(new Kind<>("powerSupplies",PowerSupplyType.class,AppModel::getPowerSupplyTypes,AppModel::isSharedPowerSupplyType,
                (m,x)->m.addPowerSupplyType(x),AppModel::updatePowerSupplyType,AppModel::deletePowerSupplyType));
        list.add(new Kind<>("networkDevices",NetworkDeviceType.class,AppModel::getNetworkDeviceTypes,AppModel::isSharedNetworkDeviceType,
                (m,x)->m.addNetworkDeviceType(x),AppModel::updateNetworkDeviceType,AppModel::deleteNetworkDeviceType));
        list.add(new Kind<>("equipment",EquipmentPreset.class,AppModel::getEquipmentPresets,AppModel::isSharedEquipmentPreset,
                (m,x)->m.savePersonalEquipmentPreset(x,true),(m,x)->m.savePersonalEquipmentPreset(x,false),
                (m,id)->m.deleteEquipmentPreset(m.equipmentPresetById(id))));
        list.add(new Kind<>("cables",CableType.class,AppModel::getCableTypes,AppModel::isSharedCableType,
                (m,x)->m.addCableType(x.getMode(),x.getLabel(),x.getFixedLengthM()),
                (m,x)->m.updateCableType(find(m.getCableTypes(),x.getId()),x.getMode(),x.getLabel(),x.getFixedLengthM()),
                (m,id)->m.deleteCableType(find(m.getCableTypes(),id))));
        list.add(new Kind<>("powerConnectors",PowerConnectorPreset.class,AppModel::getPowerConnectorPresets,(m,id)->false,
                (m,x)->m.addPowerConnectorPreset(x.getName()),(m,x)->m.renamePowerConnectorPreset(find(m.getPowerConnectorPresets(),x.getId()),x.getName()),
                (m,id)->m.deletePowerConnectorPreset(find(m.getPowerConnectorPresets(),id))));
        return list;
    }
    private static ObjectNode roleFields(){ObjectNode s=LibrarySchemas.obj();LibrarySchemas.field(s,"defaultRole",LibrarySchemas.nullable(LibrarySchemas.enumeration(InterfaceRole.values())));return s;}
    private static ApiJson.SchemaBuilder refParams(){return ApiJson.object().enumString("kind","Источник позиции",true,Arrays.stream(RoomLibRef.Kind.values()).map(Enum::name).toArray(String[]::new)).string("id","id позиции",true);}
    private static RoomLibRef ref(AppModel m,JsonNode p){String id=ApiJson.requireText(p,"id");RoomLibRef.Kind kind=RoomLibRef.Kind.valueOf(ApiJson.requireText(p,"kind"));
        switch(kind){case CASE->find(m.getCaseTypes(),id);case EQUIPMENT->find(m.getEquipmentPresets(),id);case NETWORK_DEVICE->find(m.getNetworkDeviceTypes(),id);case ROOM_EQUIPMENT->find(m.getRoomEquipmentTypes(),id);case ROOM_FURNITURE->find(m.getRoomFurnitureTypes(),id);}return new RoomLibRef(kind,id);}
    private static <T> void add(ApiRegistry r,Kind<T> k){
        String prefix="library."+k.name();ObjectNode fields=LibrarySchemas.fields(k.name());
        r.register(ApiOperation.op(prefix+".preview",ApiScope.READ).title("Проверить изменение библиотеки: "+k.name())
                .description("Текущая запись, shared, ссылки всех проектов и последствия fields. Не изменяет библиотеку; previewRevision использовать как baseRevision.")
                .params(ApiJson.object().string("id","id записи",true).object("fields","Предполагаемые правки",false,fields).build())
                .handler((c,p)->{T old=find(k.entries().apply(c.model()),ApiJson.requireText(p,"id"));ObjectNode out=impact(c.model(),old,p.path("fields"));
                    out.put("shared",k.shared().test(c.model(),id(old))).put("previewRevision",c.runtime().revision());out.set("record",tree(old));return out;}));
        r.register(ApiOperation.op(prefix+".create",ApiScope.WRITE).title("Добавить в личную библиотеку: "+k.name())
                .description("Явные поля; обязательное непустое name (для cables — label). Неуказанные поля получают штатные значения. Ответ record; без Ctrl+Z. Размеры, где обязательны, должны быть положительны. id создаёт приложение.")
                .ownUndo().requiresRevision().params(ApiJson.object().object("fields","Поля новой записи",true,fields).build())
                .handler((c,p)->save(c.model(),k,null,p.path("fields"),false,false)));
        r.register(ApiOperation.op(prefix+".update",ApiScope.WRITE).title("Изменить личную запись: "+k.name())
                .description("Частичная правка: пропущенные поля сохраняются, null очищает только разрешённые необязательные поля. Вложенные объекты/списки заменяются целиком. "
                        +"Общие записи запрещены. Смена receiverCardSeparate/cardOutput требует preview и acknowledgeConsequences=true; может затронуть все проекты. Карты/гнёзда: сохраняйте существующие id, у новых id не передавать. Ctrl+Z нет.")
                .ownUndo().requiresRevision().params(ApiJson.object().string("id","id личной записи",true).object("fields","Правки",true,fields)
                        .bool("acknowledgeConsequences","Приняты последствия из preview",false).build())
                .handler((c,p)->{T old=personal(c.model(),k,p);return save(c.model(),k,old,p.path("fields"),p.path("acknowledgeConsequences").asBoolean(),false);}));
        r.register(ApiOperation.op(prefix+".duplicate",ApiScope.WRITE).title("Создать личную копию: "+k.name())
                .description("Можно копировать общую запись. Новые независимые id записи, карт и гнёзд; комплектация перепривязывается. Исходник, сцены и выбор сохраняются; Ctrl+Z нет.")
                .ownUndo().requiresRevision().params(ApiJson.object().string("id","id исходника",true).string("name","Новое имя/подпись",true).build())
                .handler((c,p)->{T old=find(k.entries().apply(c.model()),ApiJson.requireText(p,"id"));ObjectNode copy=editable(tree(old),fields);copy.put(k.name().equals("cables")?"label":"name",ApiJson.requireText(p,"name"));
                    remapSocketIds(copy);return save(c.model(),k,null,copy,false,true);}));
        r.register(ApiOperation.op(prefix+".delete",ApiScope.WRITE).title("Удалить личную запись: "+k.name())
                .description("Сначала preview. Кабинеты/карты/БП, используемые в проектах, удалять нельзя. Для остальных ссылок acknowledgeReferences=true разрешает штатное удаление, оставляя ссылки без библиотечных параметров. Ctrl+Z нет.")
                .ownUndo().requiresRevision().params(ApiJson.object().string("id","id личной записи",true).bool("acknowledgeReferences","Приняты оставшиеся ссылки из preview",false).build())
                .handler((c,p)->{T old=personal(c.model(),k,p);ObjectNode impact=impact(c.model(),old,ApiJson.noParams());
                    if(impact.path("referenceCount").asInt()>0 && (Set.of("cabinets","receiverCards","powerSupplies").contains(k.name())||!p.path("acknowledgeReferences").asBoolean()))
                        throw new ApiException(409,"library_in_use","Запись используется; проверьте preview и зависимости");
                    k.delete().accept(c.model(),id(old));return ApiJson.MAPPER.createObjectNode().put("deletedId",id(old)).put("undoSupported",false);}));
    }
    private static <T> T personal(AppModel m,Kind<T> k,JsonNode p){String id=ApiJson.requireText(p,"id");T old=find(k.entries().apply(m),id);if(k.shared().test(m,id))throw ApiException.forbidden("Общая запись: используйте duplicate");return old;}
    static <T> ObjectNode save(AppModel m,Kind<T> k,T old,JsonNode patch,boolean acknowledged,boolean copying){
        if(!patch.isObject()||patch.isEmpty())throw ApiException.badRequest("Нужны поля записи");
        ObjectNode schema=LibrarySchemas.fields(k.name());
        T defaults=convert(ApiJson.MAPPER.createObjectNode(),k.type());ObjectNode data=old==null?tree(defaults):tree(old);
        patch.fields().forEachRemaining(e->data.set(e.getKey(),e.getValue().deepCopy()));
        String nameKey=k.name().equals("cables")?"label":"name";
        String name=ApiJson.requireText(data,nameKey).trim();if(name.length()>200)throw ApiException.badRequest("Имя: до 200 символов");data.put(nameKey,name);
        ApiSchemaValidator.validate(old==null?editable(data,schema):patch,schema,"fields");
        for(T entry:k.entries().apply(m)){JsonNode e=tree(entry);if(old!=null&&id(entry).equals(id(old)))continue;
            boolean sameGroup=!k.name().equals("cables")||Objects.equals(data.get("mode"),e.get("mode"));
            if(k.name().equals("equipment"))sameGroup=Objects.equals(data.get("mode"),e.get("mode"))&&Objects.equals(data.get("category"),e.get("category"));
            if(sameGroup&&name.equalsIgnoreCase(e.path(nameKey).asText().trim()))throw new ApiException(409,"library_name_exists","Имя уже используется в библиотеке");}
        if(old!=null && impact(m,old,patch).path("requiresAcknowledgement").asBoolean()&&!acknowledged)
            throw new ApiException(409,"library_consequences","Сначала preview; изменение затрагивает расключение. Требуется acknowledgeConsequences=true");
        if(k.name().equals("equipment")){validateSockets(data,old==null?null:tree(old),copying);}
        T value=convert(data,k.type());
        if(value instanceof EquipmentPreset e)validateEquipment(m,e);
        if(value instanceof CabinetType e && !e.getAllowedShapes().isEmpty()&&!e.getAllowedShapes().contains(e.getShape()))throw ApiException.badRequest("shape должен входить в allowedShapes");
        if(value instanceof CaseType e&&e.isCarriesCabinets()&&e.getCabinetsPerCase()==null)throw ApiException.badRequest("Укажите cabinetsPerCase");
        if(old==null)value=k.create().apply(m,value);else k.update().accept(m,value);
        ObjectNode out=ApiJson.MAPPER.createObjectNode().put("undoSupported",false);out.set("record",tree(find(k.entries().apply(m),id(value))));return out;
    }
    private static void validateEquipment(AppModel m,EquipmentPreset e){
        if(e.getCategory()==SchemaNodeType.SCREEN)throw ApiException.badRequest("Экран создаётся в сетапе, не как пресет оборудования");
        if(e.getSeriesId()!=null && m.getEquipmentSeries().stream().noneMatch(s->s.getId().equals(e.getSeriesId())&&s.getCategory()==e.getCategory()))throw ApiException.badRequest("Серия не найдена или относится к другой категории");
        Map<String,SchemaCard> templates=new LinkedHashMap<>();for(var c:m.cardTemplatesOf(e))templates.put(c.getId(),c);
        List<SchemaCard> loadout=new ArrayList<>();for(String id:e.getDefaultCardTemplateIds()){var card=templates.get(id);if(card==null)throw ApiException.badRequest("Неизвестная карта в defaultCardTemplateIds: "+id);loadout.add(card);}
        String problem=CardLoadout.problem(e,loadout);if(problem!=null)throw ApiException.badRequest(problem);
    }
    private static void validateSockets(ObjectNode data,ObjectNode old,boolean copying){
        Set<String> previous=new HashSet<>();if(old!=null)collectSocketIds(old,previous);
        Set<String> seen=new HashSet<>();for(JsonNode card:data.path("cards")){socketId((ObjectNode)card,previous,seen,copying);for(JsonNode port:card.path("ports"))socketId((ObjectNode)port,previous,seen,copying);}
        for(JsonNode port:data.path("powerConnectors"))socketId((ObjectNode)port,previous,seen,copying);
    }
    private static void collectSocketIds(JsonNode data,Set<String> ids){for(JsonNode card:data.path("cards")){ids.add(card.path("id").asText());for(JsonNode port:card.path("ports"))ids.add(port.path("id").asText());}for(JsonNode port:data.path("powerConnectors"))ids.add(port.path("id").asText());}
    private static void socketId(ObjectNode n,Set<String> previous,Set<String> seen,boolean copying){String id=n.path("id").asText();if(n.has("id")&&!copying&&!previous.contains(id))throw ApiException.badRequest("У новой карты/гнезда не передавайте id");if(id.isBlank()){id=UUID.randomUUID().toString();n.put("id",id);}if(!seen.add(id))throw ApiException.badRequest("Повторяется id карты/гнезда");}
    static void remapSocketIds(ObjectNode data){Map<String,String> remap=new HashMap<>();for(JsonNode card:data.path("cards")){String fresh=UUID.randomUUID().toString();remap.put(card.path("id").asText(),fresh);((ObjectNode)card).put("id",fresh);for(JsonNode port:card.path("ports"))((ObjectNode)port).put("id",UUID.randomUUID().toString());}for(JsonNode port:data.path("powerConnectors"))((ObjectNode)port).put("id",UUID.randomUUID().toString());
        if(data.has("defaultCardTemplateIds")){ArrayNode ids=ApiJson.MAPPER.createArrayNode();for(JsonNode id:data.get("defaultCardTemplateIds"))ids.add(remap.getOrDefault(id.asText(),id.asText()));data.set("defaultCardTemplateIds",ids);}}
    static ObjectNode editable(JsonNode data,JsonNode schema){ObjectNode out=ApiJson.MAPPER.createObjectNode();schema.path("properties").fields().forEachRemaining(e->{JsonNode v=data.get(e.getKey());if(v!=null)out.set(e.getKey(),filter(v,e.getValue()));});return out;}
    private static JsonNode filter(JsonNode v,JsonNode schema){if(v.isObject())return editable(v,schema);if(v.isArray()){ArrayNode a=ApiJson.MAPPER.createArrayNode();for(JsonNode x:v)a.add(filter(x,schema.path("items")));return a;}return v.deepCopy();}
    static ObjectNode impact(AppModel m,Object old,JsonNode patch){ObjectNode out=ApiJson.MAPPER.createObjectNode().put("undoSupported",false);ArrayNode refs=out.putArray("references");int count=references(ApiJson.MAPPER.valueToTree(m.getProjects()),id(old),"projects",refs);out.put("referenceCount",count).put("referencesTruncated",count>refs.size());
        boolean module=old instanceof CabinetType t&&t.isReceiverCardSeparate()&&patch.has("receiverCardSeparate")&&!patch.path("receiverCardSeparate").asBoolean();
        boolean power=old instanceof PowerSupplyType t&&patch.has("cardOutput")&&t.isCardOutput()!=patch.path("cardOutput").asBoolean();
        out.put("requiresAcknowledgement",module||power);if(module)out.set("moduleFlagRemoval",ApiJson.MAPPER.valueToTree(m.moduleFlagRemovalImpact(id(old))));if(power)out.put("powerRecalculation","Автоматические области всех проектов пересчитываются; фазы пересозданных БП и их звенья в цепочках могут быть потеряны.");return out;}
    private static int references(JsonNode n,String id,String path,ArrayNode out){int count=0;if(n.isObject()){var it=n.fields();while(it.hasNext()){var e=it.next();if(!e.getKey().equals("id"))count+=references(e.getValue(),id,path+"."+e.getKey(),out);}}else if(n.isArray()){for(int i=0;i<n.size();i++)count+=references(n.get(i),id,path+"["+i+"]",out);}else if(n.isTextual()&&id.equals(n.asText())){count++;if(out.size()<100)out.add(path);}return count;}
    static <T> T find(List<T> values,String id){return values.stream().filter(x->id(x).equals(id)).findFirst().orElseThrow(()->ApiException.notFound("Запись библиотеки не найдена"));}
    static String id(Object x){return tree(x).path("id").asText();}
    static ObjectNode tree(Object x){return ApiJson.MAPPER.valueToTree(x);}
    private static JsonNode treeOrNull(Object x){return ApiJson.MAPPER.valueToTree(x);}
    static <T>T convert(JsonNode n,Class<T> type){try{return ApiJson.MAPPER.treeToValue(n,type);}catch(Exception e){throw ApiException.badRequest("Некорректные поля "+type.getSimpleName()+": "+e.getMessage());}}
}
