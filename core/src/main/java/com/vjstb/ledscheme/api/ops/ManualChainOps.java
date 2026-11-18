package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import java.util.*;

/** Ordered physical routes. The public ids are chain units (cabinet/card/PSU), never individual bare modules. */
public final class ManualChainOps {
    private ManualChainOps() { }
    public static void register(ApiRegistry r) {
        r.register(ApiOperation.op("chains.units",ApiScope.READ).title("Доступные звенья расключения")
                .description("Звенья сцены: обычные кабинеты, карты для signal, БП для power; отдельные модули "
                        + "не являются звеньями. id, тип, экран, модули, центр мм, пиксели/Вт и занявшие цепочки. "
                        + "screenId необязателен и ограничивает чтение одним экраном; имена К/БП по TL_ROWS.")
                .params(params().string("screenId","Экран фильтра",false).build()).handler((c,p)-> {
                    Scene scene=MaskEditOps.scene(c.model(),p);Screen filter=p.has("screenId")?ScreenEngineeringOps.screen(scene,ApiJson.requireText(p,"screenId")):null;
                    var out=ApiJson.MAPPER.createArrayNode();boolean power=power(p);
                    for(Screen s:scene.getScreens())if(filter==null||filter==s) {
                        var units=ChainUnits.of(s,c.model().getWorkspace());for(var u:units.units(power?ChainUnits.Mode.POWER:ChainUnits.Mode.SIGNAL)) {
                            var n=out.addObject().put("id",u.id()).put("kind",u.kind().name()).put("screenId",s.getId()).put("name",units.name(u));
                            n.set("cabinetIds",ApiJson.MAPPER.valueToTree(u.cabinets().stream().map(CabinetInstance::getId).toList()));double[] xy=units.anchor(u);
                            n.put("centerXMm",xy[0]).put("centerYMm",xy[1]).put("pixels",units.pixels(u)).put("watts",units.watts(u));
                            var chainIds=n.putArray("chainIds");if(power)for(var chain:scene.getPowerChains()){if(chain.getCabinetInstanceIds().contains(u.id()))chainIds.add(chain.getId());}
                            else for(var chain:scene.getSignalChains()){if(chain.getCabinetInstanceIds().contains(u.id()))chainIds.add(chain.getId());}
                        }
                    }
                    return out;
                }));
        r.register(ApiOperation.op("chains.get",ApiScope.READ).title("Маршруты и свойства цепочек")
                .description("Все цепочки режима сцены, включая пустые заглушки резервных портов: id, unitIds по "
                        + "порядку, фаза/порт/резерв, цвет, порог подтверждения и штатный расчёт load. Связь с экраном — chains.units.")
                .params(params().build()).handler((c,p)->inspect(c.model(),MaskEditOps.scene(c.model(),p),power(p))));
        r.register(write("chains.create","Проложить цепочку вручную").prepare((c,p)-> {
                    var ids=ScreenEngineeringOps.ids(p.path("unitIds"));var units=units(c.model(),c.model().getCurrentScene(),power(p));
                    var first=units.get(ids.get(0));if(first==null)throw ApiException.notFound("Нет звена "+ids.get(0));c.model().selectScreen(first.screen());return null;
                })
                .description("unitIds — непустой точный маршрут, можно через несколько экранов. power: phase 1..3 "
                        + "(по умолчанию 1); signal: port необязателен, backup по умолчанию false. Порт не должен "
                        + "быть занят/зарезервирован; звено не должно входить в другую цепочку этого режима/вида "
                        + "резерва. Перегруз допускается и явно возвращается в load, автоматически не подтверждается. "
                        + "Один Ctrl+Z, выбор сохраняется; ответ — созданная цепочка.")
                .params(params().array("unitIds","Уникальные id из chains.units",true,ScreenEngineeringOps.stringItem())
                        .integer("phase","Питание: фаза 1..3",false).integer("port","Сигнал: сквозной порт сцены",false).bool("backup","Отдельная резервная цепочка",false).build())
                .handler((c,p)-> {
                    AppModel m=c.model();Scene s=m.getCurrentScene();boolean power=power(p);var ids=ScreenEngineeringOps.ids(p.path("unitIds"));boolean backup=p.path("backup").asBoolean();
                    validateModeFields(p,power);validateRoute(m,s,power,ids,Set.of(),backup);
                    if(power) {
                        m.addPowerChain(MountOps.integer(p,"phase",1,1,3),ids);var chain=s.getPowerChains().get(s.getPowerChains().size()-1);
                        m.updatePowerChain(chain.getId(),ids);return powerInfo(m,s,chain);
                    }
                    Integer port=p.has("port")?MountOps.integer(p,"port",1,1,Integer.MAX_VALUE):null;
                    if(port!=null)validatePort(m,s,port,Set.of());
                    m.addSignalChain(port,backup,ids);var chain=s.getSignalChains().stream().filter(v->Objects.equals(v.getPortNumber(),port)&&v.isBackup()==backup&&v.getCabinetInstanceIds().equals(ids)).findFirst().orElseThrow();
                    m.updateSignalChain(chain.getId(),ids);return signalInfo(m,s,chain);
                }));
        r.register(write("chains.update","Изменить маршрут, фазу и цвет")
                .description("Меняет только unitIds/phase/color, сохраняет id и остальные свойства. phase только "
                        + "для power; resetColor возвращает цвет по умолчанию. Порт и резерв сохраняются; перенос "
                        + "на другой порт выполняется отдельным созданием маршрута после удаления прежнего. "
                        + "Возросшая нагрузка выше подтверждённого порога снова предупреждает. Один Ctrl+Z.")
                .params(params().string("chainId","Цепочка",true).array("unitIds","Новый непустой маршрут",false,ScreenEngineeringOps.stringItem())
                        .integer("phase","Питание: 1..3",false).integer("color","RGB 0..16777215",false).bool("resetColor","Цвет по умолчанию",false).build())
                .handler((c,p)-> {
                    AppModel m=c.model();Scene s=m.getCurrentScene();boolean power=power(p);String id=ApiJson.requireText(p,"chainId");
                    ScreenEngineeringOps.exclusive(p,"resetColor","color");Integer color=p.has("color")?MountOps.integer(p,"color",0,0,0xffffff):null;
                    if(power) {
                        var chain=power(s,id);var ids=p.has("unitIds")?ScreenEngineeringOps.ids(p.path("unitIds")):new ArrayList<>(chain.getCabinetInstanceIds());
                        validateRoute(m,s,true,ids,Set.of(id),false);int phase=MountOps.integer(p,"phase",chain.getPhase(),1,3);
                        if(p.has("phase"))chain.setPhase(phase);if(p.has("phase")||p.has("unitIds"))m.updatePowerChain(id,ids);
                        if(p.has("color")||p.path("resetColor").asBoolean())m.setPowerChainColor(chain,color);return powerInfo(m,s,chain);
                    }
                    if(p.has("phase"))throw ApiException.badRequest("phase допустима только для power");var chain=signal(s,id);
                    if(p.has("unitIds")){var ids=ScreenEngineeringOps.ids(p.path("unitIds"));validateRoute(m,s,false,ids,Set.of(id),chain.isBackup());m.updateSignalChain(id,ids);}
                    if(p.has("color")||p.path("resetColor").asBoolean())m.setSignalChainColor(chain,color);return signalInfo(m,s,chain);
                }));
        r.register(write("chains.delete","Удалить выбранные цепочки")
                .description("Пакет chainIds одного режима; все id проверяются заранее. Удаляет целиком, включая "
                        + "межэкранные маршруты, обновляет авто-гнёзда схем. Один Ctrl+Z; возвращает оставшиеся цепочки.")
                .params(params().array("chainIds","Уникальные id цепочек",true,ScreenEngineeringOps.stringItem()).build()).handler((c,p)-> {
                    AppModel m=c.model();Scene s=m.getCurrentScene();boolean power=power(p);var ids=ScreenEngineeringOps.ids(p.path("chainIds"));
                    for(String id:ids)if(power)power(s,id);else signal(s,id);for(String id:ids)if(power)m.deletePowerChain(id);else m.deleteSignalChain(id);return inspect(m,s,power);
                }));
        r.register(write("chains.split","Разорвать цепочку между звеньями")
                .description("afterIndex — индекс звена от 0, после которого разрыв. Две новые цепочки с новыми id; "
                        + "обе наследуют фазу/порт/вид резерва, как в редакторе. Цвет и порог подтверждения сохраняются; "
                        + "сигнальные половины сохраняют резервный порт. Это фрагменты одного порта, не два новых "
                        + "физических порта. Один Ctrl+Z; ответ — две новые цепочки в порядке маршрута.")
                .params(params().string("chainId","Цепочка",true).integer("afterIndex","После звена, до последнего",true).build()).handler((c,p)-> {
                    AppModel m=c.model();Scene s=m.getCurrentScene();boolean power=power(p);String id=ApiJson.requireText(p,"chainId");int count=power?power(s,id).getCabinetInstanceIds().size():signal(s,id).getCabinetInstanceIds().size();
                    int index=MountOps.integer(p,"afterIndex",-1,0,count-2);var before=new HashSet<String>();
                    if(power) {
                        var source=power(s,id);s.getPowerChains().forEach(v->before.add(v.getId()));m.splitPowerChainLink(id,index);
                        var created=s.getPowerChains().stream().filter(v->!before.contains(v.getId())).toList();
                        for(var v:created){v.setColor(source.getColor());v.setAcknowledgedOverloadWatts(source.getAcknowledgedOverloadWatts());}return created.stream().map(v->powerInfo(m,s,v)).toList();
                    }
                    var source=signal(s,id);s.getSignalChains().forEach(v->before.add(v.getId()));m.splitSignalChainLink(id,index);
                    var created=s.getSignalChains().stream().filter(v->!before.contains(v.getId())).toList();
                    for(var v:created){v.setColor(source.getColor());v.setAcknowledgedOverloadPixels(source.getAcknowledgedOverloadPixels());v.setBackupPortNumber(source.getBackupPortNumber());}return created.stream().map(v->signalInfo(m,s,v)).toList();
                }));
        r.register(write("chains.merge","Объединить цепочки по порядку")
                .description("Склеивает маршруты chainIds в переданном порядке, без повторных звеньев. У power "
                        + "должна совпадать фаза; у signal — порт, backup и backupPort. Сохраняет id/цвет/подтверждение "
                        + "первой, остальные удаляет. Новая нагрузка пересчитывается; один Ctrl+Z; ответ — итоговая цепочка.")
                .params(params().array("chainIds","Не менее двух цепочек, порядок склейки",true,ScreenEngineeringOps.stringItem()).build()).handler((c,p)-> {
                    AppModel m=c.model();Scene s=m.getCurrentScene();boolean power=power(p);var ids=ScreenEngineeringOps.ids(p.path("chainIds"));if(ids.size()<2)throw ApiException.badRequest("Нужно не менее двух цепочек");
                    List<String> route=new ArrayList<>();String first=ids.get(0);
                    if(power) {
                        var chain=power(s,first);for(String id:ids){var v=power(s,id);if(v.getPhase()!=chain.getPhase())throw ApiException.badRequest("Фазы цепочек различаются");route.addAll(v.getCabinetInstanceIds());}
                        validateRoute(m,s,true,route,new HashSet<>(ids),false);for(int i=1;i<ids.size();i++)m.deletePowerChain(ids.get(i));m.updatePowerChain(first,route);return powerInfo(m,s,chain);
                    }
                    var chain=signal(s,first);for(String id:ids){var v=signal(s,id);if(!Objects.equals(v.getPortNumber(),chain.getPortNumber())||v.isBackup()!=chain.isBackup()||!Objects.equals(v.getBackupPortNumber(),chain.getBackupPortNumber()))throw ApiException.badRequest("Порт или резерв цепочек различается");route.addAll(v.getCabinetInstanceIds());}
                    validateRoute(m,s,false,route,new HashSet<>(ids),chain.isBackup());for(int i=1;i<ids.size();i++)m.deleteSignalChain(ids.get(i));m.updateSignalChain(first,route);return signalInfo(m,s,chain);
                }));
        r.register(write("chains.acknowledge","Подтвердить или снять подтверждение перегруза")
                .description("acknowledged=true соответствует явному решению инженера «Я знаю»: запоминает текущую "
                        + "нагрузку как порог предупреждения. false очищает порог. Не меняет физическую ёмкость линии "
                        + "и не исправляет перегруз; не применять автоматически ради пустого check.scene. Один Ctrl+Z.")
                .params(params().string("chainId","Цепочка",true).bool("acknowledged","Явное подтверждение/снятие",true).build()).handler((c,p)-> {
                    AppModel m=c.model();Scene s=m.getCurrentScene();String id=ApiJson.requireText(p,"chainId");boolean ack=p.path("acknowledged").asBoolean();
                    if(power(p)){var chain=power(s,id);if(ack)m.acknowledgePowerChainOverload(s,chain);else chain.setAcknowledgedOverloadWatts(null);return powerInfo(m,s,chain);}
                    var chain=signal(s,id);if(ack)m.acknowledgeSignalChainOverload(s,chain);else chain.setAcknowledgedOverloadPixels(null);return signalInfo(m,s,chain);
                }));
    }
    private static ApiOperation.Builder write(String name,String title){return ApiOperation.op(name,ApiScope.WRITE).title(title).sceneGuard().undoScreens((c,p)->new ArrayList<>(c.model().getCurrentScene().getScreens()));}
    private static ApiJson.SchemaBuilder params(){return ScreenEngineeringOps.sceneParams().enumString("mode","power/signal",true,"power","signal");}
    private static boolean power(JsonNode p){return p.path("mode").asText().equals("power");}
    private static PowerChain power(Scene s,String id){return s.getPowerChains().stream().filter(v->v.getId().equals(id)).findFirst().orElseThrow(()->ApiException.notFound("Нет цепочки питания "+id));}
    private static SignalChain signal(Scene s,String id){return s.getSignalChains().stream().filter(v->v.getId().equals(id)).findFirst().orElseThrow(()->ApiException.notFound("Нет цепочки сигнала "+id));}
    private static Map<String,ChainUnits.Unit> units(AppModel m,Scene s,boolean power){var out=new LinkedHashMap<String,ChainUnits.Unit>();for(var screen:s.getScreens())for(var unit:ChainUnits.of(screen,m.getWorkspace()).units(power?ChainUnits.Mode.POWER:ChainUnits.Mode.SIGNAL))out.put(unit.id(),unit);return out;}
    private static void validateRoute(AppModel m,Scene s,boolean power,List<String> ids,Set<String> excluding,boolean backup){
        if(ids.isEmpty()||ids.size()>100_000||new HashSet<>(ids).size()!=ids.size())throw ApiException.badRequest("Маршрут: 1..100000 уникальных звеньев");
        var units=units(m,s,power);for(String id:ids)if(!units.containsKey(id))throw ApiException.notFound("Нет допустимого звена режима "+id);
        Set<String> busy=new HashSet<>();if(power)for(var chain:s.getPowerChains()){if(!excluding.contains(chain.getId()))busy.addAll(chain.getCabinetInstanceIds());}
        else for(var chain:s.getSignalChains()){if(!excluding.contains(chain.getId())&&chain.isBackup()==backup)busy.addAll(chain.getCabinetInstanceIds());}
        for(String id:ids)if(busy.contains(id))throw new ApiException(409,"unit_busy","Звено уже входит в другую цепочку: "+id);
    }
    private static void validateModeFields(JsonNode p,boolean power){if(power&&(p.has("port")||p.has("backup")))throw ApiException.badRequest("port/backup только для signal");if(!power&&p.has("phase"))throw ApiException.badRequest("phase только для power");}
    private static void validatePort(AppModel m,Scene s,int port,Set<String> excluding){
        var controller=m.controllerForPort(m.getCurrentScreen(),port);
        if(controller==null)throw ApiException.notFound("Порт не принадлежит контроллеру сцены");
        if(!controller.isEffectivePortEthernet(port-m.portOffsetOf(s,controller)))throw ApiException.badRequest("Порт не Ethernet и не подходит для сигнальной цепочки");
        if(m.isPortReservedAsBackup(m.getCurrentScreen(),port))throw new ApiException(409,"port_busy","Порт зарезервирован");
        if(s.getSignalChains().stream().anyMatch(v->!excluding.contains(v.getId())&&Objects.equals(v.getPortNumber(),port)&&!v.getCabinetInstanceIds().isEmpty()))throw new ApiException(409,"port_busy","Порт уже имеет цепочку");
    }
    private static Object inspect(AppModel m,Scene s,boolean power){return power?s.getPowerChains().stream().map(v->powerInfo(m,s,v)).toList():s.getSignalChains().stream().map(v->signalInfo(m,s,v)).toList();}
    private static ObjectNode powerInfo(AppModel m,Scene s,PowerChain c){var n=common(c.getId(),"power",c.getCabinetInstanceIds(),c.getColor());n.put("phase",c.getPhase());n.set("acknowledgedOverloadWatts",ApiJson.MAPPER.valueToTree(c.getAcknowledgedOverloadWatts()));var status=m.powerChainLoadStatus(s,c);ObjectNode load=ApiJson.MAPPER.valueToTree(status);load.put("overloaded",status.overloaded()).put("blocksExport",status.blocksExport());n.set("load",load);return n;}
    private static ObjectNode signalInfo(AppModel m,Scene s,SignalChain c){var n=common(c.getId(),"signal",c.getCabinetInstanceIds(),c.getColor());n.set("port",ApiJson.MAPPER.valueToTree(c.getPortNumber()));n.put("backup",c.isBackup());n.set("backupPort",ApiJson.MAPPER.valueToTree(c.getBackupPortNumber()));n.set("acknowledgedOverloadPixels",ApiJson.MAPPER.valueToTree(c.getAcknowledgedOverloadPixels()));var status=m.signalChainLoadStatus(s,c);ObjectNode load=ApiJson.MAPPER.valueToTree(status);load.put("overloaded",status.overloaded()).put("blocksExport",status.blocksExport());n.set("load",load);return n;}
    private static ObjectNode common(String id,String mode,List<String> units,Integer color){var n=ApiJson.MAPPER.createObjectNode().put("id",id).put("mode",mode);n.set("unitIds",ApiJson.MAPPER.valueToTree(units));n.set("color",ApiJson.MAPPER.valueToTree(color));return n;}
}
