package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import java.util.*;

/** Physical controllers and explicit reservation ownership. Ports in requests are scene-wide, pools are zero-based. */
public final class ControllerOps {
    private ControllerOps() { }

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("controller.get",ApiScope.READ).title("Состав и порты контроллера")
                .description("Замороженная комплектация, карты, Ethernet-пулы (индекс от 0), сквозные и локальные "
                        + "порты (от 1), цепочки и все уровни резервирования. formatVersion=1. Не меняет выбор.")
                .params(controllerParams().build()).handler((c,p)->info(c.model(),MaskEditOps.scene(c.model(),p),ApiJson.requireText(p,"controllerId"))));
        r.register(ApiOperation.op("controller.assembly",ApiScope.READ).title("Каталог карт для комплектации")
                .description("Шаблоны карт модели и её серии, ограничения слотов, плоские порты модели. "
                        + "cardOrder для add/replace — id этих шаблонов в физическом порядке; повтор id означает "
                        + "несколько экземпляров карты. Карты экземпляра имеют новые id.")
                .params(ApiJson.object().string("presetId","Модель CONTROLLER",true).build()).handler((c,p)->assembly(c.model(),preset(c.model(),p))));
        r.register(ApiOperation.op("controller.replacement.preview",ApiScope.READ).title("Проверить замену контроллера")
                .description("Без изменений: подходящие модели, затронутые цепочки, блокировки резервирования. "
                        + "С presetId/cardOrder проверяет выбранную комплектацию и необходимое число карт. "
                        + "wiringProblem означает нехватку портов; resetWiringIfShort при replace явно разрешает "
                        + "удаление таких маршрутов. Контроллерный/карточный резерв перед заменой нужно снять и "
                        + "назначить заново по новой комплектации. Портовый резерв переносится вместе с портами.")
                .params(controllerParams().string("presetId","Новая модель; без неё — только список",false)
                        .array("cardOrder","Шаблоны карт в порядке сборки",false,ScreenEngineeringOps.stringItem()).build())
                .handler((c,p)-> {
                    AppModel m=c.model();Scene s=MaskEditOps.scene(m,p);String id=ApiJson.requireText(p,"controllerId");controller(m,s,id);
                    var options=m.controllerReplacementOptions(s,id);var out=ApiJson.MAPPER.createObjectNode().put("formatVersion",1);
                    out.set("options",ApiJson.MAPPER.valueToTree(options.suitable().stream().map(v->Map.of("id",v.getId(),"name",v.getName())).toList()));
                    out.put("hiddenOptions",options.hidden());out.set("affectedChains",ApiJson.MAPPER.valueToTree(m.chainsOnController(s,id)));
                    out.set("reservationsToClear",ApiJson.MAPPER.valueToTree(structuralReservations(m,s,id)));
                    if(p.has("presetId")) {
                        var preset=preset(m,p);var order=cardOrder(m,p,preset);out.set("assembly",assembly(m,preset));
                        out.set("wiringProblem",ApiJson.MAPPER.valueToTree(m.controllerReplacementProblem(s,id,preset.getId(),order)));
                        out.set("minimumCards",ApiJson.MAPPER.valueToTree(m.minimumCardsToKeepWiring(s,id,preset)));
                    } else if(p.has("cardOrder"))throw ApiException.badRequest("cardOrder требует presetId");
                    return out;
                }));
        r.register(write("controller.replace","Заменить модель/комплектацию")
                .description("Сохраняет id, позицию и переносит занятые порты; при необходимости уплотняет "
                        + "локальные номера. Сдвигает порты следующих контроллеров, обновляет связанные блоки схемы. "
                        + "resetWiringIfShort=true явно разрешает удалить маршруты при нехватке портов и их связи "
                        + "схемы; по умолчанию отказ. Структурный резерв сначала снять (preview). Один Ctrl+Z. "
                        + "Ответ: controller, localPortMapping и удалённые chainIds.")
                .params(controllerParams().string("presetId","Новая модель",true)
                        .array("cardOrder","Шаблоны карт, повтор разрешён",false,ScreenEngineeringOps.stringItem())
                        .bool("resetWiringIfShort","Разрешить сброс цепочек при нехватке портов",false).build())
                .handler((c,p)-> {
                    AppModel m=c.model();Scene s=m.getCurrentScene();String id=ApiJson.requireText(p,"controllerId");controller(m,s,id);
                    if(!structuralReservations(m,s,id).isEmpty())throw conflict("Сначала снимите контроллерный/карточный резерв: controller.replacement.preview");
                    var preset=preset(m,p);var order=cardOrder(m,p,preset);var before=s.getSignalChains().stream().map(SignalChain::getId).toList();
                    var mapping=m.replaceController(s,id,preset.getId(),order,p.path("resetWiringIfShort").asBoolean());
                    var after=new HashSet<>(s.getSignalChains().stream().map(SignalChain::getId).toList());
                    var out=ApiJson.MAPPER.createObjectNode();out.set("controller",info(m,s,id));out.set("localPortMapping",ApiJson.MAPPER.valueToTree(mapping));
                    out.set("deletedChainIds",ApiJson.MAPPER.valueToTree(before.stream().filter(v->!after.contains(v)).toList()));return out;
                }));
        r.register(write("controller.delete","Удалить контроллер")
                .description("Удаляет экземпляр, снимает его основные/резервные номера и ссылки резервирования. "
                        + "Маршруты сохраняет без привязки к удалённому порту; следующие контроллеры сохраняют "
                        + "физическое расключение при сдвиге номеров. Блоки схемы остаются самостоятельными. "
                        + "Ответ — оставшиеся контроллеры; один Ctrl+Z.")
                .params(controllerParams().build()).handler((c,p)-> {
                    var m=c.model();var s=m.getCurrentScene();String id=ApiJson.requireText(p,"controllerId");controller(m,s,id);m.removeControllerFromScene(s,id);return ChainOps.controllers(m,s);
                }));
        r.register(write("controller.reorder","Переставить контроллер")
                .description("Переносит перед beforeControllerId, без него — в конец списка сцены. Как в UI, "
                        + "владелец-экран может измениться вслед за позицией; физические порты маршрутов и резерва "
                        + "сохраняются. Возвращает новый список; один Ctrl+Z, выбор экрана сохраняется.")
                .params(controllerParams().string("beforeControllerId","Перед контроллером; нет — в конец",false).build()).handler((c,p)-> {
                    var m=c.model();var s=m.getCurrentScene();var list=m.controllersInScene(s);var moved=controller(m,s,ApiJson.requireText(p,"controllerId"));
                    int to=p.has("beforeControllerId")?list.indexOf(controller(m,s,ApiJson.requireText(p,"beforeControllerId"))):list.size();
                    if(to!=list.indexOf(moved))m.reorderControllerInScene(s,list.indexOf(moved),to);return ChainOps.controllers(m,s);
                }));
        r.register(write("controller.backup.set","Резервировать контроллер целиком")
                .description("backupControllerId — целиком свободный резервный контроллер; clear=true снимает "
                        + "связь. Соответствующие локальные Ethernet-порты должны существовать. Не перезаписывает "
                        + "карточный/портовый резерв, не допускает общих резервных ресурсов и циклов. Один Ctrl+Z.")
                .params(backupParams().build()).handler((c,p)-> {
                    var m=c.model();var s=m.getCurrentScene();var main=controller(m,s,ApiJson.requireText(p,"controllerId"));
                    String backupId=backupId(p);if(backupId!=null) {
                        var backup=controller(m,s,backupId);var map=new LinkedHashMap<Integer,Integer>();int offset=m.portOffsetOf(s,backup);
                        for(int port:ethernetPorts(m,s,main)) {int local=port-m.portOffsetOf(s,main);if(local>backup.effectivePortCount()||!backup.isEffectivePortEthernet(local))throw conflict("В резерве нет соответствующего Ethernet-порта "+local);map.put(port,offset+local);}
                        validateReservation(m,s,new Reservation(controllerKey(main.getId()),new ArrayList<>(map.keySet()),ethernetPorts(m,s,backup),map));
                    }
                    m.setControllerBackupLink(owner(s,main),main.getId(),backupId);return info(m,s,main.getId());
                }));
        r.register(write("controller.cardBackup.set","Резервировать выходную карту")
                .description("poolIndex/backupPoolIndex — индексы Ethernet-пулов от 0 из controller.get, а не "
                        + "индексы массива cards. Можно резервировать другой картой того же контроллера. "
                        + "Нужно не меньше портов; резервная карта должна быть свободна. clear=true снимает связь. "
                        + "Повтор той же связи допустим. Один Ctrl+Z.")
                .params(backupParams().integer("poolIndex","Основной Ethernet-пул от 0",true)
                        .integer("backupPoolIndex","Резервный Ethernet-пул от 0",false).build()).handler((c,p)-> {
                    var m=c.model();var s=m.getCurrentScene();var main=controller(m,s,ApiJson.requireText(p,"controllerId"));
                    int pool=pool(p,"poolIndex",main);String backupId=backupId(p);Integer backupPool=null;
                    if(backupId!=null) {
                        var backup=controller(m,s,backupId);backupPool=pool(p,"backupPoolIndex",backup);var from=poolPorts(m,s,main,pool);var to=poolPorts(m,s,backup,backupPool);
                        if(to.size()<from.size())throw conflict("В резервной карте меньше Ethernet-портов");var map=new LinkedHashMap<Integer,Integer>();for(int i=0;i<from.size();i++)map.put(from.get(i),to.get(i));
                        validateReservation(m,s,new Reservation(cardKey(main.getId(),pool),from,to,map));
                        var old=main.getCardBackupLinks().get(pool);if(old!=null&&backupId.equals(old.getControllerId())&&backupPool==old.getPoolIndex())return info(m,s,main.getId());
                    } else if(p.has("backupPoolIndex"))throw ApiException.badRequest("При clear не передавайте backupPoolIndex");
                    m.setCardBackupLink(owner(s,main),main.getId(),pool,backupId,backupPool);return info(m,s,main.getId());
                }));
        r.register(write("signal.portBackup.set","Назначить резервный порт")
                .description("port/backupPort — сквозные Ethernet-порты сцены от 1. clear=true снимает связь. "
                        + "Обновляет все фрагменты основного порта; если маршрута нет, создаёт пустую заглушку. "
                        + "Резерв целого контроллера/карты меняется на соответствующем уровне. Не занимает чужой "
                        + "резерв, не создаёт циклы. Возвращает controller основного порта; один Ctrl+Z.")
                .params(ScreenEngineeringOps.sceneParams().integer("port","Основной порт",true).integer("backupPort","Резервный порт",false).bool("clear","Снять связь",false).build())
                .handler((c,p)-> {
                    var m=c.model();var s=m.getCurrentScene();int port=MountOps.integer(p,"port",-1,1,Integer.MAX_VALUE);var main=portController(m,s,port);
                    boolean clear=p.path("clear").asBoolean();if(clear==p.has("backupPort"))throw ApiException.badRequest("Нужен backupPort или clear=true");
                    for(var group:reservations(m,s))if(!group.key().startsWith("port:")&&group.main().contains(port))throw conflict("Порт управляется резервом контроллера/карты: "+group.key());
                    Integer backupPort=clear?null:MountOps.integer(p,"backupPort",-1,1,Integer.MAX_VALUE);
                    if(backupPort!=null){portController(m,s,backupPort);validateReservation(m,s,new Reservation("port:"+port,List.of(port),List.of(backupPort),Map.of(port,backupPort)));}
                    m.selectScreen(owner(s,main));
                    if(backupPort!=null||s.getSignalChains().stream().anyMatch(v->!v.isBackup()&&Objects.equals(v.getPortNumber(),port)))m.setSignalBackupPortLink(port,backupPort);
                    // A split route has several fragments on the same physical port; AppModel's UI setter changes only the first.
                    for(var chain:s.getSignalChains())if(!chain.isBackup()&&Objects.equals(chain.getPortNumber(),port))chain.setBackupPortNumber(backupPort);
                    return info(m,s,main.getId());
                }));
    }

    static EquipmentPreset preset(AppModel m,JsonNode p) {
        String id=ApiJson.requireText(p,"presetId");return m.getEquipmentPresets().stream().filter(v->v.getId().equals(id)&&v.getCategory()==SchemaNodeType.CONTROLLER).findFirst().orElseThrow(()->ApiException.notFound("Нет модели CONTROLLER "+id));
    }
    /** AppModel silently skips unknown template ids; API rejects them before committing any partial assembly. */
    static List<String> cardOrder(AppModel m,JsonNode p,EquipmentPreset preset) {
        var templates=m.cardTemplatesOf(preset);List<String> order=null;var cards=new ArrayList<SchemaCard>();
        if(p.has("cardOrder")) {
            if(p.path("cardOrder").isEmpty()||p.path("cardOrder").size()>1000)throw ApiException.badRequest("cardOrder: 1..1000 шаблонов; без параметра — штатная комплектация");
            order=new ArrayList<>();for(var n:p.path("cardOrder")){String id=n.asText();var card=templates.stream().filter(v->v.getId().equals(id)).findFirst().orElseThrow(()->ApiException.notFound("Нет шаблона карты "+id));cards.add(card);order.add(id);}
        } else cards.addAll(templates);
        String problem=CardLoadout.problem(preset,cards);if(problem!=null)throw ApiException.badRequest(problem);
        long count=cards.isEmpty()?preset.getPortCount():cards.stream().mapToLong(SchemaCard::totalOutputs).sum();if(count<0||count>100_000)throw ApiException.badRequest("Комплектация допускает не более 100000 выходных портов");return order;
    }
    private static ObjectNode assembly(AppModel m,EquipmentPreset p) {
        var n=ApiJson.MAPPER.createObjectNode().put("formatVersion",1).put("presetId",p.getId()).put("name",p.getName());
        n.set("maxInputCards",ApiJson.MAPPER.valueToTree(p.getMaxInputCards()));n.set("maxOutputCards",ApiJson.MAPPER.valueToTree(p.getMaxOutputCards()));
        n.put("portCount",p.getPortCount()).put("inputPortCount",p.getInputPortCount()).put("portBandwidthMbps",p.getPortBandwidthMbps());
        n.set("templates",ApiJson.MAPPER.valueToTree(m.cardTemplatesOf(p)));return n;
    }
    private static ApiOperation.Builder write(String name,String title){return ApiOperation.op(name,ApiScope.WRITE).title(title).sceneGuard().undoScreens((c,p)->new ArrayList<>(c.model().getCurrentScene().getScreens()));}
    private static ApiJson.SchemaBuilder controllerParams(){return ScreenEngineeringOps.sceneParams().string("controllerId","Экземпляр контроллера сцены",true);}
    private static ApiJson.SchemaBuilder backupParams(){return controllerParams().string("backupControllerId","Резервный контроллер сцены",false).bool("clear","Снять резерв",false);}
    private static String backupId(JsonNode p){boolean clear=p.path("clear").asBoolean();if(clear==p.has("backupControllerId"))throw ApiException.badRequest("Нужен backupControllerId или clear=true");return clear?null:ApiJson.requireText(p,"backupControllerId");}
    private static int pool(JsonNode p,String key,ControllerInstance c){if(!p.has(key))throw ApiException.badRequest("Нужен "+key);return MountOps.integer(p,key,-1,0,c.ethernetPoolCount()-1);}
    private static ApiException conflict(String message){return new ApiException(409,"reservation_conflict",message);}
    private static ControllerInstance controller(AppModel m,Scene s,String id){return m.controllersInScene(s).stream().filter(v->v.getId().equals(id)).findFirst().orElseThrow(()->ApiException.notFound("Нет контроллера "+id));}
    private static ControllerInstance find(AppModel m,Scene s,String id){return id==null?null:m.controllersInScene(s).stream().filter(v->v.getId().equals(id)).findFirst().orElse(null);}
    private static Screen owner(Scene s,ControllerInstance c){return s.getScreens().stream().filter(v->v.getControllers().contains(c)).findFirst().orElseThrow();}
    private static ControllerInstance portController(AppModel m,Scene s,int port){for(var c:m.controllersInScene(s)){int local=port-m.portOffsetOf(s,c);if(local>=1&&local<=c.effectivePortCount()){if(!c.isEffectivePortEthernet(local))throw ApiException.badRequest("Порт не Ethernet: "+port);return c;}}throw ApiException.notFound("Нет порта "+port);}
    private static List<Integer> ethernetPorts(AppModel m,Scene s,ControllerInstance c){var out=new ArrayList<Integer>();int offset=m.portOffsetOf(s,c);for(int local=1;local<=c.effectivePortCount();local++)if(c.isEffectivePortEthernet(local))out.add(offset+local);return out;}
    private static List<Integer> poolPorts(AppModel m,Scene s,ControllerInstance c,int pool){var out=new ArrayList<Integer>();int offset=m.portOffsetOf(s,c);for(int local=1;local<=c.ethernetPortCountInPool(pool);local++)out.add(offset+c.globalPortFor(pool,local));return out;}
    private static String controllerKey(String id){return "controller:"+id;}
    private static String cardKey(String id,int pool){return "card:"+id+":"+pool;}
    private record Reservation(String key,List<Integer> main,List<Integer> backup,Map<Integer,Integer> mapping) { }

    /** Derived port links belonging to a whole-controller/card reservation are not independent reservations. */
    private static List<Reservation> reservations(AppModel m,Scene s) {
        var out=new ArrayList<Reservation>();for(var main:m.controllersInScene(s)) {
            var backup=find(m,s,main.getBackupControllerId());if(backup!=null) {
                var from=ethernetPorts(m,s,main);var map=new LinkedHashMap<Integer,Integer>();for(int port:from)map.put(port,m.portOffsetOf(s,backup)+port-m.portOffsetOf(s,main));
                out.add(new Reservation(controllerKey(main.getId()),from,ethernetPorts(m,s,backup),map));
            }
            for(var e:main.getCardBackupLinks().entrySet()) {
                if(e.getValue()==null)continue;var target=find(m,s,e.getValue().getControllerId());if(target==null)continue;
                var from=poolPorts(m,s,main,e.getKey());var to=poolPorts(m,s,target,e.getValue().getPoolIndex());var map=new LinkedHashMap<Integer,Integer>();for(int i=0;i<Math.min(from.size(),to.size());i++)map.put(from.get(i),to.get(i));
                out.add(new Reservation(cardKey(main.getId(),e.getKey()),from,to,map));
            }
        }
        var structural=List.copyOf(out);for(var chain:s.getSignalChains()) {
            Integer port=chain.getPortNumber(),backup=chain.getBackupPortNumber();if(port==null||backup==null)continue;
            if(structural.stream().noneMatch(v->Objects.equals(v.mapping().get(port),backup)))out.add(new Reservation("port:"+port,List.of(port),List.of(backup),Map.of(port,backup)));
        }
        return out;
    }
    private static void validateReservation(AppModel m,Scene s,Reservation proposed) {
        if(proposed.main().isEmpty())throw conflict("Нет Ethernet-портов для резервирования");
        if(!Collections.disjoint(proposed.main(),proposed.backup()))throw conflict("Основные и резервные порты пересекаются");
        for(var other:reservations(m,s))if(!other.key().equals(proposed.key())) {
            if(!Collections.disjoint(proposed.main(),other.main())||!Collections.disjoint(proposed.main(),other.backup())
                    ||!Collections.disjoint(proposed.backup(),other.main())||!Collections.disjoint(proposed.backup(),other.backup()))throw conflict("Порты уже участвуют в резерве: "+other.key());
        }
        for(var chain:s.getSignalChains())if(proposed.backup().contains(chain.getPortNumber())&&!chain.getCabinetInstanceIds().isEmpty())throw conflict("Резервный порт имеет собственную цепочку: "+chain.getPortNumber());
    }
    private static List<String> structuralReservations(AppModel m,Scene s,String id) {
        var keys=new ArrayList<String>();for(var main:m.controllersInScene(s)) {
            if(main.getBackupControllerId()!=null&&(main.getId().equals(id)||main.getBackupControllerId().equals(id)))keys.add(controllerKey(main.getId()));
            for(var e:main.getCardBackupLinks().entrySet())if(e.getValue()!=null&&(main.getId().equals(id)||id.equals(e.getValue().getControllerId())))keys.add(cardKey(main.getId(),e.getKey()));
        }return keys;
    }
    private static ObjectNode info(AppModel m,Scene s,String id) {
        var c=controller(m,s,id);var n=ApiJson.MAPPER.createObjectNode().put("formatVersion",1).put("id",id).put("presetId",c.getControllerTypeId()).put("label",c.getLabel()).put("screenId",owner(s,c).getId());
        n.put("portCount",c.effectivePortCount()).put("ethernetPortCount",c.effectiveEthernetPortCount()).put("inputPortCount",c.effectiveInputPortCount()).put("inputSummary",c.inputPortTypesSummary()).put("portBandwidthMbps",c.getPortBandwidthMbps());
        n.set("cards",ApiJson.MAPPER.valueToTree(c.getCards()));n.set("backupControllerId",ApiJson.MAPPER.valueToTree(c.getBackupControllerId()));n.set("cardBackupLinks",ApiJson.MAPPER.valueToTree(c.getCardBackupLinks()));
        var groups=reservations(m,s);int offset=m.portOffsetOf(s,c);var ports=n.putArray("ports");
        for(int local=1;local<=c.effectivePortCount();local++) {
            int global=offset+local;var port=ports.addObject().put("port",global).put("localPort",local).put("ethernet",c.isEffectivePortEthernet(local));var pool=c.ethernetPoolLocalPort(local);
            if(pool!=null)port.put("poolIndex",pool[0]).put("poolPort",pool[1]);
            port.set("chainIds",ApiJson.MAPPER.valueToTree(s.getSignalChains().stream().filter(v->Objects.equals(v.getPortNumber(),global)).map(SignalChain::getId).toList()));
            port.set("backupForChainIds",ApiJson.MAPPER.valueToTree(s.getSignalChains().stream().filter(v->Objects.equals(v.getBackupPortNumber(),global)).map(SignalChain::getId).toList()));
            port.set("reservations",ApiJson.MAPPER.valueToTree(groups.stream().filter(v->v.main().contains(global)||v.backup().contains(global)).map(Reservation::key).distinct().toList()));
            port.put("reservedAsBackup",groups.stream().anyMatch(v->v.backup().contains(global)));
        }
        var pools=n.putArray("pools");for(int i=0;i<c.ethernetPoolCount();i++) {var pool=pools.addObject().put("poolIndex",i);var card=c.sendingCardAt(i);pool.set("cardId",ApiJson.MAPPER.valueToTree(card==null?null:card.getId()));pool.set("ports",ApiJson.MAPPER.valueToTree(poolPorts(m,s,c,i)));}
        return n;
    }
}
