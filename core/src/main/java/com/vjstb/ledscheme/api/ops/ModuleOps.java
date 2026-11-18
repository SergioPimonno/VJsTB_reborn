package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import java.util.*;

/** Module assignments use the editor's replacement/reconciliation rules, with explicit targets and strict inputs. */
public final class ModuleOps {
    private ModuleOps() { }

    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("screen.modules.get", ApiScope.READ).module(Modules.RECEIVERS)
                .title("Модули, приёмные карты и блоки питания")
                .description("Полный снимок formatVersion=1: видимые модули и обычные кабинеты, назначения, порядок "
                        + "выходов, места карт/БП, автообласти, проверки перегруза/длины/пикселей. naming задаёт только "
                        + "нумерацию ответа (по умолчанию TL_ROWS), не настройки окна. Отсутствующий лимит типа не проверяется.")
                .params(MaskEditOps.screenParams().enumString("naming", "Нумерация К/БП только в ответе", false,
                        ScreenEngineeringOps.names(ReceiverCardNumbering.values())).build())
                .handler((c,p)->inspect(c.model(),MaskEditOps.screen(c.model(),p),p.has("naming")
                        ? ReceiverCardNumbering.valueOf(p.path("naming").asText()) : ReceiverCardNumbering.DEFAULT)));
        r.register(write("screen.receivers.assign", "Назначить приёмные карты")
                .description("MANUAL: одна карта на видимые модули rect; AUTO: блоки width×height, край меньше. "
                        + "Задетые прежние карты удаляются целиком; их модули вне rect остаются без карты, звенья "
                        + "удаляются из цепочек. Повтор идентичного назначения сохраняет id/подключения. Лимиты не "
                        + "запрещают назначение: смотрите checks. Ответ report и modules, один Ctrl+Z, выбор сохраняется.")
                .params(assignParams("receiverCardTypeId").integer("width", "AUTO: модулей по горизонтали", false)
                        .integer("height", "AUTO: модулей по вертикали", false).build())
                .handler((c,p)-> {
                    AppModel m=c.model();Screen s=screen(m,p);GridRect rect=rect(m,s,p);
                    String type=ApiJson.requireText(p,"receiverCardTypeId");
                    if(m.getWorkspace().receiverCardTypeById(type)==null)throw ApiException.notFound("Нет типа приёмной карты "+type);
                    boolean auto=p.path("mode").asText().equals("AUTO");
                    if(!auto&&(p.has("width")||p.has("height")))throw ApiException.badRequest("width/height допустимы только AUTO");
                    int w=auto?size(p,"width",true):1,h=auto?size(p,"height",true):1;
                    EditReport result=auto?m.assignReceiverCardsAuto(rect,type,w,h):m.assignReceiverCardsManual(rect,type);
                    return result(m,s,result);
                }));
        r.register(write("screen.receivers.delete", "Снять приёмные карты")
                .description("Удаляет cardIds и их звенья из всех цепочек сцены, модули сохраняет. Пакет проверяется "
                        + "до изменения, один Ctrl+Z. Ответ reports и modules.")
                .params(MaskEditOps.screenParams().array("cardIds", "Уникальные id карт", true, ScreenEngineeringOps.stringItem()).build())
                .handler((c,p)-> {
                    AppModel m=c.model();Screen s=screen(m,p);var ids=ScreenEngineeringOps.ids(p.path("cardIds"));
                    ids.forEach(id->card(s,id));var reports=ids.stream().map(m::removeReceiverCard).toList();
                    return Map.of("reports",reports,"modules",inspect(m,s));
                }));
        r.register(write("screen.receivers.place", "Задать место приёмной карты")
                .description("Место на одном из модулей карты или automatic=true для ближайшего к центру. "
                        + "Влияет на длины шлейфов и питание карты. Один Ctrl+Z; ответ modules.get.")
                .params(placeParams("cardId").build()).handler((c,p)-> {
                    AppModel m=c.model();Screen s=screen(m,p);var card=card(s,ApiJson.requireText(p,"cardId"));
                    String host=host(p,card.getModuleIds());
                    if(host==null)ReceiverCardEditor.resetHost(s,card.getId());else m.setReceiverCardPlace(card.getId(),host);
                    return inspect(m,s);
                }));
        r.register(write("screen.receivers.order", "Задать порядок выходов карты")
                .description("REPLACE задаёт moduleIds (пустой/частичный список оставляет остальные без номера); "
                        + "APPEND добавляет к ручному списку, из автоматического начинает новый. TEMPLATE сбрасывает "
                        + "к шаблону экрана и не принимает moduleIds. Чужие/повторные id запрещены. Один Ctrl+Z; ответ modules.get.")
                .params(MaskEditOps.screenParams().string("cardId","Карта",true)
                        .enumString("mode","Порядок",true,"REPLACE","APPEND","TEMPLATE")
                        .array("moduleIds","Уникальные модули карты, порядок выходов",false,ScreenEngineeringOps.stringItem()).build())
                .handler((c,p)-> {
                    AppModel m=c.model();Screen s=screen(m,p);var card=card(s,ApiJson.requireText(p,"cardId"));String mode=p.path("mode").asText();
                    if(mode.equals("TEMPLATE")) {
                        if(p.has("moduleIds"))throw ApiException.badRequest("TEMPLATE не принимает moduleIds");
                        m.resetReceiverCardOrder(card.getId());
                    } else {
                        if(!p.has("moduleIds"))throw ApiException.badRequest("Нужен moduleIds, допустим пустой массив");
                        List<String> ids=p.path("moduleIds").isEmpty()?List.of():ScreenEngineeringOps.ids(p.path("moduleIds"));
                        if(!new HashSet<>(card.getModuleIds()).containsAll(ids))throw ApiException.badRequest("moduleIds содержит модуль вне карты");
                        if(mode.equals("REPLACE"))m.setReceiverCardManualOrder(card.getId(),ids);
                        else {var order=new LinkedHashSet<String>();if(card.getManualPortOrder()!=null)order.addAll(card.getManualPortOrder());order.addAll(ids);m.setReceiverCardManualOrder(card.getId(),new ArrayList<>(order));}
                    }
                    return inspect(m,s);
                }));
        r.register(write("screen.modules.numbering.update", "Настроить нумерацию модулей")
                .description("Угол, направление строк/столбцов и змейка для всех карт экрана. Ручной порядок отдельных "
                        + "карт сохраняется; сброс — receivers.order TEMPLATE. Один Ctrl+Z; ответ modules.get.")
                .params(MaskEditOps.screenParams().enumString("corner","Начальный угол",false,ScreenEngineeringOps.names(ModuleNumberingPattern.Corner.values()))
                        .enumString("axis","Направление",false,ScreenEngineeringOps.names(ModuleNumberingPattern.Axis.values()))
                        .bool("snake","Змейка",false).build()).handler((c,p)-> {
                    AppModel m=c.model();Screen s=screen(m,p);var pattern=s.getModuleNumbering().copy();
                    if(p.has("corner"))pattern.setCorner(ModuleNumberingPattern.Corner.valueOf(p.path("corner").asText()));
                    if(p.has("axis"))pattern.setAxis(ModuleNumberingPattern.Axis.valueOf(p.path("axis").asText()));
                    if(p.has("snake"))pattern.setSnake(p.path("snake").asBoolean());m.setModuleNumbering(pattern);return inspect(m,s);
                }));
        r.register(write("screen.powerSupplies.assign", "Назначить блоки питания")
                .description("MANUAL: один БП на rect. AUTO: подбор размера по выходам, длине кабеля и питанию карт; "
                        + "maxWidth/maxHeight ограничивают размер. Нет outputs у типа — 400. Если даже 1×1 не проходит, "
                        + "назначается 1×1 с report.autoOk=false. Задетые БП заменяются целиком, подключения снимаются; "
                        + "autoAreas сохраняют правила пересчёта. Повтор сохраняет id. Один Ctrl+Z; ответ report и modules.")
                .params(assignParams("powerSupplyTypeId").integer("maxWidth","AUTO: не шире, модулей",false)
                        .integer("maxHeight","AUTO: не выше, модулей",false).build()).handler((c,p)-> {
                    AppModel m=c.model();Screen s=screen(m,p);GridRect rect=rect(m,s,p);String id=ApiJson.requireText(p,"powerSupplyTypeId");
                    var type=m.getWorkspace().powerSupplyTypeById(id);if(type==null)throw ApiException.notFound("Нет типа БП "+id);
                    boolean auto=p.path("mode").asText().equals("AUTO");
                    if(!auto&&(p.has("maxWidth")||p.has("maxHeight")))throw ApiException.badRequest("maxWidth/maxHeight допустимы только AUTO");
                    Integer w=p.has("maxWidth")?size(p,"maxWidth",true):null,h=p.has("maxHeight")?size(p,"maxHeight",true):null;
                    if(auto) {
                        if(type.getOutputs()==null)throw ApiException.badRequest("У типа БП не указано outputs; автоподбор невозможен, доступен MANUAL");
                        autoBudget(s,rect,type.getOutputs(),w,h);
                    }
                    EditReport report=auto?m.assignPowerSuppliesAuto(rect,id,w,h):m.assignPowerSuppliesManual(rect,id);
                    return result(m,s,report);
                }));
        r.register(write("screen.powerSupplies.delete", "Снять блоки питания")
                .description("Удаляет supplyIds, звенья цепочек и затронутые правила автообластей, чтобы БП не "
                        + "возникли заново при изменении библиотеки. Модули сохраняются. Один Ctrl+Z; reports и modules.")
                .params(MaskEditOps.screenParams().array("supplyIds","Уникальные id БП",true,ScreenEngineeringOps.stringItem()).build())
                .handler((c,p)-> {
                    AppModel m=c.model();Screen s=screen(m,p);var ids=ScreenEngineeringOps.ids(p.path("supplyIds"));ids.forEach(id->supply(s,id));
                    var reports=ids.stream().map(m::removePowerSupply).toList();return Map.of("reports",reports,"modules",inspect(m,s));
                }));
        r.register(write("screen.powerSupplies.place", "Задать место блока питания")
                .description("Модуль внутри области БП или automatic=true для ближайшего к центру. Влияет на длины "
                        + "кабелей и нумерацию БП, не переразбивает автообласть. Один Ctrl+Z; ответ modules.get.")
                .params(placeParams("supplyId").build()).handler((c,p)-> {
                    AppModel m=c.model();Screen s=screen(m,p);var supply=supply(s,ApiJson.requireText(p,"supplyId"));String host=host(p,supply.getModuleIds());
                    if(host==null)PowerSupplyEditor.resetHost(s,supply.getId());else m.setPowerSupplyPlace(supply.getId(),host);return inspect(m,s);
                }));
    }

    private static ApiOperation.Builder write(String name,String title) {return ScreenEngineeringOps.cabinetWrite(name,title).module(Modules.RECEIVERS);}
    private static ApiJson.SchemaBuilder placeParams(String id) {return MaskEditOps.screenParams().string(id,"id",true).string("moduleId","Модуль места",false).bool("automatic","Сбросить к автоматическому месту",false);}
    private static ApiJson.SchemaBuilder assignParams(String type) {
        return MaskEditOps.screenParams().string(type,"id типа из библиотеки",true).enumString("mode","Назначение",true,"MANUAL","AUTO")
                .object("rect","Прямоугольник включительно, индексы от 0; углы нормализуются",true,ApiJson.object()
                        .integer("row0","Первый угол: строка",true).integer("col0","Первый угол: столбец",true)
                        .integer("row1","Второй угол: строка",true).integer("col1","Второй угол: столбец",true).build());
    }
    private static Screen screen(AppModel m,JsonNode p) {return MaskEditOps.screen(m,p);}
    private static int size(JsonNode p,String name,boolean required) {if(required&&!p.has(name))throw ApiException.badRequest("Нужен "+name);return MountOps.integer(p,name,1,1,100_000);}
    private static GridRect rect(AppModel m,Screen s,JsonNode p) {
        JsonNode n=p.path("rect");int r0=MountOps.integer(n,"row0",-1,0,s.getRows()-1),r1=MountOps.integer(n,"row1",-1,0,s.getRows()-1);
        int c0=MountOps.integer(n,"col0",-1,0,s.getCols()-1),c1=MountOps.integer(n,"col1",-1,0,s.getCols()-1);
        var rect=new GridRect(r0,c0,r1,c1);
        if((long)rect.rowCount()*rect.colCount()>100_000)throw ApiException.badRequest("Не более 100000 ячеек в rect");
        if(ScreenModules.of(s,m.getWorkspace()).modulesIn(rect).isEmpty())throw ApiException.badRequest("В rect нет видимых модулей с receiverCardSeparate");return rect;
    }
    private static ReceiverCardInstance card(Screen s,String id) {var v=s.receiverCardById(id);if(v==null)throw ApiException.notFound("Нет карты на экране "+id);return v;}
    private static PowerSupplyInstance supply(Screen s,String id) {var v=s.powerSupplyById(id);if(v==null)throw ApiException.notFound("Нет БП на экране "+id);return v;}
    private static String host(JsonNode p,List<String> members) {
        ScreenEngineeringOps.exclusive(p,"automatic","moduleId");if(p.path("automatic").asBoolean())return null;
        String id=ApiJson.requireText(p,"moduleId");if(!members.contains(id))throw ApiException.badRequest("Место должно входить в назначенные модули");return id;
    }
    /** Bound the editor's synchronous search before it can monopolize the model thread. */
    private static void autoBudget(Screen s,GridRect rect,int outputs,Integer maxW,Integer maxH) {
        int w=Math.min(rect.colCount(),maxW==null?rect.colCount():maxW),h=Math.min(rect.rowCount(),maxH==null?rect.rowCount():maxH);long candidates=0;
        for(int i=1;i<=Math.min(w,outputs);i++)candidates+=Math.min(h,outputs/i);
        if(Math.max(1,candidates)*(s.getCabinets().size()+s.getReceiverCards().size()+s.getPowerSupplies().size())>10_000_000L)
            throw ApiException.badRequest("Слишком большой автоподбор: уменьшите maxWidth/maxHeight или разбейте rect на области");
    }
    private static Object result(AppModel m,Screen s,EditReport report) {return Map.of("report",report,"autoInfo",report.autoInfo(),"modules",inspect(m,s));}
    private static ObjectNode inspect(AppModel m,Screen s) {return inspect(m,s,ReceiverCardNumbering.DEFAULT);}
    private static ObjectNode inspect(AppModel m,Screen s,ReceiverCardNumbering naming) {
        var ws=m.getWorkspace();var sm=ScreenModules.of(s,ws);var out=ApiJson.MAPPER.createObjectNode();out.put("formatVersion",1);out.put("screenId",s.getId());
        out.put("unitNumbering",naming.name());out.set("moduleNumbering",ApiJson.MAPPER.valueToTree(s.getModuleNumbering()));
        var modules=out.putArray("modules");for(var v:sm.modules())modules.addObject().put("id",v.id()).put("row",v.row()).put("col",v.col()).put("cabinetTypeId",v.type().getId()).put("centerXMm",v.xMm()).put("centerYMm",v.yMm());
        out.set("ordinaryCabinetIds",ApiJson.MAPPER.valueToTree(sm.ordinaryCabinets().stream().map(CabinetInstance::getId).toList()));
        var checks=ReceiverCardChecks.check(s,ws);var names=UnitNames.cardNames(s,naming);var cards=out.putArray("receiverCards");var index=ScreenModules.index(s);
        boolean receiversOk=checks.ok();
        for(var v:UnitNames.orderedCards(s,naming)) {
            ObjectNode n=ApiJson.MAPPER.createObjectNode().put("id",v.getId()).put("receiverCardTypeId",v.getReceiverCardTypeId()).put("hostModuleId",v.getHostModuleId());
            n.set("moduleIds",ApiJson.MAPPER.valueToTree(v.getModuleIds()));n.set("manualPortOrder",ApiJson.MAPPER.valueToTree(v.getManualPortOrder()));boolean known=ws.receiverCardTypeById(v.getReceiverCardTypeId())!=null;
            n.put("name",names.get(v.getId()));n.put("typeKnown",known);n.put("placeModuleId",UnitNames.placeOf(index,v.getModuleIds(),v.getHostModuleId()));n.set("orderedModuleIds",ApiJson.MAPPER.valueToTree(ModuleNumbering.order(v,s,index)));
            var check=checks.card(v.getId());n.set("check",ApiJson.MAPPER.valueToTree(check));n.put("hasProblem",!known||check.hasProblem()||!check.unnumberedModuleIds().isEmpty());
            receiversOk&=!n.path("hasProblem").asBoolean();cards.add(n);
        }
        var power=PowerSupplyChecks.check(s,ws,naming);var supplies=out.putArray("powerSupplies");boolean suppliesOk=power.ok();
        for(var v:power.layout().supplies()) {
            var instance=v.instance();ObjectNode n=ApiJson.MAPPER.createObjectNode().put("id",instance.getId()).put("powerSupplyTypeId",instance.getPowerSupplyTypeId()).put("hostModuleId",instance.getHostModuleId());
            n.set("moduleIds",ApiJson.MAPPER.valueToTree(instance.getModuleIds()));n.put("name",v.name());n.put("typeKnown",v.type()!=null);n.put("placeModuleId",v.placeModuleId());
            n.set("cards",ApiJson.MAPPER.valueToTree(v.cards()));n.set("modules",ApiJson.MAPPER.valueToTree(v.modules()));n.put("used",v.used());n.set("outputs",ApiJson.MAPPER.valueToTree(v.outputs()));n.put("over",v.over());
            n.set("longModuleIds",ApiJson.MAPPER.valueToTree(v.longModuleIds()));n.put("hasDedicatedCard",v.hasDedicatedCard());n.put("hasProblem",v.type()==null||v.hasProblem());suppliesOk&=!n.path("hasProblem").asBoolean();supplies.add(n);
        }
        var areas=out.putArray("powerAutoAreas");for(var a:s.getPowerAutoAreas()) {
            var n=areas.addObject().put("powerSupplyTypeId",a.getPowerSupplyTypeId());n.set("maxWidth",ApiJson.MAPPER.valueToTree(a.getMaxWidth()));n.set("maxHeight",ApiJson.MAPPER.valueToTree(a.getMaxHeight()));
            var rect=a.getRect();n.putObject("rect").put("row0",rect.getRow0()).put("col0",rect.getCol0()).put("row1",rect.getRow1()).put("col1",rect.getCol1());
        }
        var status=out.putObject("checks");status.put("receiversOk",receiversOk);status.put("powerSuppliesOk",suppliesOk);
        status.set("modulesWithoutCard",ApiJson.MAPPER.valueToTree(checks.modulesWithoutCard()));status.set("modulesWithoutSupply",ApiJson.MAPPER.valueToTree(power.modulesWithoutSupply()));status.set("cardsWithoutSupply",ApiJson.MAPPER.valueToTree(power.cardsWithoutSupply()));return out;
    }
}
