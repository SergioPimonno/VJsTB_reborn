package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.stageviz.*;
import java.util.*;
import java.util.function.BiFunction;

/** Scene geometry and saved viewpoints. Does not instantiate an OpenGL panel or switch the UI's active layout. */
public final class StageVizOps {
    private StageVizOps() { }
    public static void register(ApiRegistry r) {
        r.register(read("stage3d.list","Раскладки 3D-сцены","Сохранённые раскладки, камеры и размещения; без создания/синхронизации и переключения окна.")
                .params(ScreenEngineeringOps.sceneParams().build()).handler((c,p)->ApiJson.MAPPER.valueToTree(MaskEditOps.scene(c.model(),p).getStageVizLayouts().stream().map(StageVizOps::layoutTree).toList())));
        r.register(read("stage3d.get","Раскладка 3D и замечания","Полное состояние layout, геометрия целей/углы в мировых мм, bounds, штатные checks и id целей без размещения. "
                        + "X вправо, Y вверх, Z к зрителю; позиция экрана — центр нижнего края, yaw вокруг Y. Чтение не синхронизирует список.")
                .params(params().build()).handler((c,p)->info(c.model(),MaskEditOps.scene(c.model(),p),layout(c.model(),p))));
        write(r,"stage3d.create","Создать раскладку 3D","Создаёт раскладку и размещает все LED-экраны/плоскости по штатному правилу в ряд с зазором 1000 мм. "
                + "Сохраняет выбор окна; один Ctrl+Z, ответ stage3d.get.",ScreenEngineeringOps.sceneParams().string("name","Имя раскладки",true),(c,p)-> {
            var m=c.model();var l=m.addStageVizLayout(ProjectLifecycleOps.name(ApiJson.requireText(p,"name")));sync(m,m.getCurrentScene(),l);return info(m,m.getCurrentScene(),l);
        });
        write(r,"stage3d.update","Настроить раскладку 3D","Частичная правка имени, пола (мм), маски/контента и подписей. contentMode имеет приоритет над maskOverlay; "
                + "контент требует включённый модуль content_preview. Камеры/размещения сохраняются. Один Ctrl+Z.",
                params().string("name","Имя",false).number("floorWidthMm","Ширина пола 1..1000000 мм",false).number("floorDepthMm","Глубина пола 1..1000000 мм",false)
                        .bool("maskOverlay","Маски на кабинетах",false).bool("contentMode","Контент слоёв вместо маски",false).bool("showLabels","Подписи",false),(c,p)-> {
                    var m=c.model();var l=layout(m,p);double w=number(p,"floorWidthMm",l.getFloorWidthMm(),1,1e6),d=number(p,"floorDepthMm",l.getFloorDepthMm(),1,1e6);
                    if(p.path("contentMode").asBoolean()&&!Modules.isEnabled(Modules.CONTENT_PREVIEW))throw new ApiException(409,"module_disabled","Модуль content_preview выключен");
                    if(p.has("name"))m.renameStageVizLayout(l,ProjectLifecycleOps.name(ApiJson.requireText(p,"name")));l.setFloorWidthMm(w);l.setFloorDepthMm(d);
                    if(p.has("maskOverlay"))l.setMaskOverlay(p.path("maskOverlay").asBoolean());if(p.has("contentMode"))l.setContentMode(p.path("contentMode").asBoolean());if(p.has("showLabels"))l.setShowLabels(p.path("showLabels").asBoolean());return info(m,m.getCurrentScene(),l);
                });
        write(r,"stage3d.duplicate","Дублировать раскладку 3D","Независимая копия размещений, камер и параметров с новым id раскладки; камеры имеют локальные для раскладки id. "
                + "name необязателен; один Ctrl+Z.",params().string("name","Имя копии",false),(c,p)-> {
            var m=c.model();var l=m.duplicateStageVizLayout(layout(m,p));if(p.has("name"))m.renameStageVizLayout(l,ProjectLifecycleOps.name(ApiJson.requireText(p,"name")));return info(m,m.getCurrentScene(),l);
        });
        write(r,"stage3d.delete","Удалить раскладку 3D","Удаляет раскладку вместе с размещениями/камерами; сами экраны/плоскости остаются. Один Ctrl+Z, ответ — список раскладок.",params(),(c,p)-> {
            var m=c.model();m.deleteStageVizLayout(layout(m,p));return ApiJson.MAPPER.valueToTree(m.getCurrentScene().getStageVizLayouts().stream().map(StageVizOps::layoutTree).toList());
        });
        write(r,"stage3d.sync","Синхронизировать цели 3D","Добавляет отсутствующие LED-экраны/плоскости справа от существующих, удаляет размещения отсутствующих целей. "
                + "Положение/видимость уже размещённых сохраняется; один Ctrl+Z.",params(),(c,p)-> {
            var m=c.model();var l=layout(m,p);sync(m,m.getCurrentScene(),l);return info(m,m.getCurrentScene(),l);
        });
        write(r,"stage3d.placements.update","Разместить и повернуть цели в 3D","Пакет edits для уникальных screenId (LED или плоскость): xMm/yMm/zMm/yawDeg/visible. "
                + "Неуказанные поля сохраняются; если размещения не было, создаётся в 0,0,0 с yaw=0. yaw нормализуется. "
                + "Скрытие только в этой раскладке. До 10000 целей, один Ctrl+Z; ответ stage3d.get.",params().array("edits","Пакет размещений",true,
                        ApiJson.object().string("screenId","Экран или плоскость",true).number("xMm","X мм",false).number("yMm","Высота нижнего края мм",false)
                                .number("zMm","Z мм",false).number("yawDeg","Поворот вокруг Y, градусы",false).bool("visible","Видимость",false).build()),(c,p)-> {
                    var m=c.model();var s=m.getCurrentScene();var l=layout(m,p);ScreenEngineeringOps.arraySize(p.path("edits"),10000);var seen=new HashSet<String>();var edits=new ArrayList<StageVizPlacement>();
                    for(var row:p.path("edits")) {
                        String id=ApiJson.requireText(row,"screenId");if(!seen.add(id))throw ApiException.badRequest("Повтор screenId");target(m,s,id);var old=l.placementFor(id);var next=old==null?new StageVizPlacement(id,0,0,0,0):old.copy();
                        next.setXMm(number(row,"xMm",next.getXMm(),-1e9,1e9));next.setYMm(number(row,"yMm",next.getYMm(),-1e9,1e9));next.setZMm(number(row,"zMm",next.getZMm(),-1e9,1e9));next.setYawDeg(StageVizMath.normalizeDeg(number(row,"yawDeg",next.getYawDeg(),-1e9,1e9)));if(row.has("visible"))next.setVisible(row.path("visible").asBoolean());edits.add(next);
                    }
                    for(var next:edits){var old=l.placementFor(next.getScreenId());if(old==null)l.getPlacements().add(next);else {old.setXMm(next.getXMm());old.setYMm(next.getYMm());old.setZMm(next.getZMm());old.setYawDeg(next.getYawDeg());old.setVisible(next.isVisible());}}
                    return info(m,s,l);
                });
        write(r,"stage3d.arrangeRow","Расставить цели 3D в ряд","screenIds в нужном порядке, без списка — все размещения. Симметричный ряд по X с gapMm (по умолчанию 1000); "
                + "Y/Z/yaw сбрасываются в 0, видимость сохраняется. Ширина по видимым кабинетам, один Ctrl+Z.",params().array("screenIds","Порядок целей",false,ScreenEngineeringOps.stringItem()).number("gapMm","Зазор 0..1000000 мм",false),(c,p)-> {
            var m=c.model();var s=m.getCurrentScene();var l=layout(m,p);var ids=p.has("screenIds")?ScreenEngineeringOps.ids(p.path("screenIds")):l.getPlacements().stream().map(StageVizPlacement::getScreenId).toList();var placements=new ArrayList<StageVizPlacement>();var widths=new ArrayList<Double>();
            for(String id:ids){var screen=target(m,s,id);var placement=l.placementFor(id);if(placement==null)throw ApiException.notFound("Цель ещё не размещена: stage3d.sync");placements.add(placement);widths.add(geometry(m,screen).widthMm());}
            StageVizMath.arrangeRow(placements,widths,number(p,"gapMm",1000,0,1e6));return info(m,s,l);
        });
        write(r,"stage3d.camera.create","Сохранить камеру 3D","Новый ракурс с независимым id; координаты мм, yaw вокруг Y, pitch положительный вверх. "
                + "По умолчанию позиция 0/1700/15000, углы 0, FOV 60. Не активирует камеру окна; один Ctrl+Z.",cameraFields(params().string("name","Имя ракурса",true)),(c,p)-> {
            var m=c.model();var l=layout(m,p);var camera=new StageVizCamera();editCamera(camera,p);l.getCameras().add(camera);return cameraTree(camera);
        });
        write(r,"stage3d.camera.update","Изменить сохранённую камеру","Частичная правка камеры с сохранением id. pitch -89..89°, FOV 20..110°. "
                + "lastCamera не меняется: для выбора сохранённого ракурса используйте camera.activate. Один Ctrl+Z.",cameraFields(cameraParams().string("name","Имя ракурса",false)),(c,p)-> {
            var camera=camera(layout(c.model(),p),ApiJson.requireText(p,"cameraId"));editCamera(camera,p);return cameraTree(camera);
        });
        write(r,"stage3d.camera.delete","Удалить сохранённую камеру","Удаляет только сохранённый ракурс. lastCamera остаётся самостоятельным значением. Один Ctrl+Z.",cameraParams(),(c,p)-> {
            var l=layout(c.model(),p);l.getCameras().remove(camera(l,ApiJson.requireText(p,"cameraId")));return ApiJson.MAPPER.valueToTree(l.getCameras().stream().map(StageVizOps::cameraTree).toList());
        });
        write(r,"stage3d.camera.activate","Запомнить ракурс раскладки","Копирует сохранённую камеру в lastCamera раскладки. Не переключает этап/раскладку и не управляет "
                + "текущим полётом камеры окна; lastCamera используется при следующей загрузке вида. Один Ctrl+Z.",cameraParams(),(c,p)-> {
            var l=layout(c.model(),p);l.setLastCamera(StageVizState.copyCamera(camera(l,ApiJson.requireText(p,"cameraId"))));return cameraTree(l.getLastCamera());
        });
        write(r,"stage3d.camera.last.update","Настроить последний вид раскладки","Частичная правка lastCamera без изменения сохранённых камер. reset=true очищает её для автоматического "
                + "кадрирования при загрузке вида; reset несовместим с полями камеры. Один Ctrl+Z.",cameraFields(params()).bool("reset","Сбросить последний вид",false),(c,p)-> {
            var l=layout(c.model(),p);if(p.path("reset").asBoolean()){for(String key:List.of("xMm","yMm","zMm","yawDeg","pitchDeg","fovDeg"))if(p.has(key))throw ApiException.badRequest("reset несовместим с "+key);l.setLastCamera(null);return null;}
            var camera=l.getLastCamera()==null?new StageVizCamera():StageVizState.copyCamera(l.getLastCamera());editCamera(camera,p);l.setLastCamera(camera);return cameraTree(camera);
        });
        r.register(read("stage3d.camera.frame","Рассчитать общий ракурс","Только расчёт камеры, вписывающей видимые размещения screenIds или всю раскладку. "
                        + "aspect=ширина/высота кадра, по умолчанию 16/9; FOV 20..110. Ответ — поля для camera.create/last.update, без id и изменений.")
                .params(params().array("screenIds","Цели кадрирования",false,ScreenEngineeringOps.stringItem()).number("aspect","Отношение сторон 0.01..100",false).number("fovDeg","Угол обзора 20..110",false).build())
                .handler((c,p)-> {
                    var m=c.model();var s=MaskEditOps.scene(m,p);var l=layout(m,p);Set<String> ids=p.has("screenIds")?new HashSet<>(ScreenEngineeringOps.ids(p.path("screenIds"))):null;
                    if(ids!=null)for(String id:ids){target(m,s,id);if(l.placementFor(id)==null)throw ApiException.notFound("Цель не размещена "+id);}
                    var corners=new ArrayList<double[][]>();for(var placement:l.getPlacements())if(placement.isVisible()&&(ids==null||ids.contains(placement.getScreenId()))){var screen=target(m,s,placement.getScreenId());var g=geometry(m,screen);if(!g.boxes().isEmpty())corners.add(StageVizMath.screenCorners(placement,g.widthMm(),g.heightMm()));}
                    if(corners.isEmpty())throw new ApiException(409,"empty_geometry","Нет видимых целей для кадрирования");var camera=StageVizMath.frameBounds(StageVizMath.bounds(corners),number(p,"aspect",16.0/9,0.01,100),number(p,"fovDeg",60,20,110));var out=cameraTree(camera);out.remove("id");out.remove("name");return out;
                }));
    }
    private static ApiOperation.Builder read(String name,String title,String description){return ApiOperation.op(name,ApiScope.READ).module(Modules.SCENE_3D).title(title).description(description);}
    private static void write(ApiRegistry r,String name,String title,String description,ApiJson.SchemaBuilder params,BiFunction<ApiContext,JsonNode,Object> body) {
        r.register(ApiOperation.op(name,ApiScope.WRITE).module(Modules.SCENE_3D).title(title).description(description).sceneGuard().ownUndo().params(params.build())
                .handler((c,p)->c.model().runAtomicStageVizBatch("API: "+title,()->body.apply(c,p))));
    }
    private static ApiJson.SchemaBuilder params(){return ScreenEngineeringOps.sceneParams().string("layoutId","Раскладка 3D сцены",true);}
    private static ApiJson.SchemaBuilder cameraParams(){return params().string("cameraId","Сохранённая камера этой раскладки",true);}
    private static ApiJson.SchemaBuilder cameraFields(ApiJson.SchemaBuilder b){return b.number("xMm","X мм",false).number("yMm","Y мм",false).number("zMm","Z мм",false).number("yawDeg","Yaw, градусы",false).number("pitchDeg","Pitch -89..89",false).number("fovDeg","FOV 20..110",false);}
    private static double number(JsonNode p,String key,double def,double min,double max){double v=p.has(key)?p.path(key).asDouble():def;if(!Double.isFinite(v)||v<min||v>max)throw ApiException.badRequest(key+": "+min+".."+max);return v;}
    private static StageVizLayout layout(AppModel m,JsonNode p){return MaskEditOps.scene(m,p).getStageVizLayouts().stream().filter(l->l.getId().equals(ApiJson.requireText(p,"layoutId"))).findFirst().orElseThrow(()->ApiException.notFound("Нет раскладки 3D"));}
    private static StageVizCamera camera(StageVizLayout l,String id){return l.getCameras().stream().filter(v->v.getId().equals(id)).findFirst().orElseThrow(()->ApiException.notFound("Нет камеры в раскладке"));}
    private static Screen target(AppModel m,Scene s,String id){var screen=m.screenOrSurfaceById(s,id);if(screen==null)throw ApiException.notFound("Нет экрана/плоскости "+id);return screen;}
    private static StageVizCabinetLayout.Layout geometry(AppModel m,Screen s){var type=m.typeOf(s);if(type==null)throw ApiException.notFound("Нет типа кабинета для "+s.getId());return StageVizCabinetLayout.of(s,type,m.getWorkspace());}
    private static void sync(AppModel m,Scene s,StageVizLayout l){StageVizLayouts.syncWithScreens(l,m.screensWithSurfaces(s),screen->geometry(m,screen).widthMm());}
    private static void editCamera(StageVizCamera camera,JsonNode p) {
        double x=number(p,"xMm",camera.getXMm(),-1e9,1e9),y=number(p,"yMm",camera.getYMm(),-1e9,1e9),z=number(p,"zMm",camera.getZMm(),-1e9,1e9),yaw=StageVizMath.normalizeDeg(number(p,"yawDeg",camera.getYawDeg(),-1e9,1e9)),pitch=number(p,"pitchDeg",camera.getPitchDeg(),-89,89),fov=number(p,"fovDeg",camera.getFovDeg(),20,110);
        if(p.has("name"))camera.setName(ProjectLifecycleOps.name(ApiJson.requireText(p,"name")));camera.setXMm(x);camera.setYMm(y);camera.setZMm(z);camera.setYawDeg(yaw);camera.setPitchDeg(pitch);camera.setFovDeg(fov);
    }
    private static ObjectNode cameraTree(StageVizCamera camera){return ApiJson.MAPPER.createObjectNode().put("id",camera.getId()).put("name",camera.getName()).put("xMm",camera.getXMm()).put("yMm",camera.getYMm()).put("zMm",camera.getZMm()).put("yawDeg",camera.getYawDeg()).put("pitchDeg",camera.getPitchDeg()).put("fovDeg",camera.getFovDeg());}
    private static ObjectNode layoutTree(StageVizLayout layout) {
        ObjectNode n=ApiJson.MAPPER.valueToTree(layout);var placements=n.putArray("placements");
        for(var p:layout.getPlacements())placements.addObject().put("screenId",p.getScreenId()).put("xMm",p.getXMm()).put("yMm",p.getYMm()).put("zMm",p.getZMm()).put("yawDeg",p.getYawDeg()).put("visible",p.isVisible());
        n.set("cameras",ApiJson.MAPPER.valueToTree(layout.getCameras().stream().map(StageVizOps::cameraTree).toList()));
        n.set("lastCamera",layout.getLastCamera()==null?ApiJson.MAPPER.nullNode():cameraTree(layout.getLastCamera()));return n;
    }
    private static ObjectNode info(AppModel m,Scene s,StageVizLayout l) {
        var out=ApiJson.MAPPER.createObjectNode().put("formatVersion",1);out.set("layout",layoutTree(l));var entities=out.putArray("geometry");var checks=new ArrayList<StageVizChecks.Item>();var corners=new ArrayList<double[][]>();var unknown=out.putArray("missingTargetIds");
        for(var placement:l.getPlacements()) {
            var screen=m.screenOrSurfaceById(s,placement.getScreenId());if(screen==null){unknown.add(placement.getScreenId());continue;}var g=geometry(m,screen);
            var n=entities.addObject().put("screenId",screen.getId()).put("name",screen.getName()).put("widthMm",g.widthMm()).put("heightMm",g.heightMm()).put("depthMm",g.maxDepthMm()).put("cabinetCount",g.boxes().size()).put("missingMaskCells",g.maskOnMissingRectsMm().size());
            var points=StageVizMath.screenCorners(placement,g.widthMm(),g.heightMm());n.set("cornersMm",ApiJson.MAPPER.valueToTree(points));if(placement.isVisible()&&!g.boxes().isEmpty())corners.add(points);
            checks.add(new StageVizChecks.Item(screen.getId(),screen.getName(),placement,g.widthMm(),g.heightMm(),g.maxDepthMm(),g.boxes().size(),g.maskOnMissingRectsMm().size()));
        }
        out.set("boundsMm",ApiJson.MAPPER.valueToTree(corners.isEmpty()?null:StageVizMath.bounds(corners)));out.set("checks",ApiJson.MAPPER.valueToTree(StageVizChecks.check(l,checks)));
        out.set("unplacedTargetIds",ApiJson.MAPPER.valueToTree(m.screensWithSurfaces(s).stream().filter(v->l.placementFor(v.getId())==null).map(Screen::getId).toList()));return out;
    }
}
