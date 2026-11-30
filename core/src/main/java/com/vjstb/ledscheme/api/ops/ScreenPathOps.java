package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import java.util.*;

/** Screen shape belongs to setup, independently of ground supports or the venue module. */
public final class ScreenPathOps {
    private ScreenPathOps() { }
    public static void register(ApiRegistry registry) {
        registry.register(ApiOperation.op("screen.path.get",ApiScope.READ).title("Форма экрана и ограничения кабинетов").description("Траектория, утверждённые углы, реальные края и ограничения каждого столбца кабинетов.")
                .params(MaskEditOps.screenParams().build()).handler((c,p)->inspect(c.model(),screen(c.model(),p))));
        var point=ApiJson.object().number("x","X, мм, точность 0.1",true).number("z","Z к зрителю, мм, точность 0.1",true)
                .bool("pinned","Закрепление управляющей точки в редакторе",false).build();
        var segment=ApiJson.object().enumString("kind","Тип участка",true,"LINE","ARC","BEZIER")
                .object("end","Конец целевого участка",true,point)
                .array("controls","LINE: 0, ARC: 1 точка на дуге, BEZIER: 1..30 управляющих точек",false,point).build();
        var path=ApiJson.object().object("start","Начало траектории",true,point)
                .array("segments","1..128 участков; физические края возвращаются отдельно",true,segment)
                .bool("angleStepEnabled","Привязка к шагу угла, приоритет над радиусом",false)
                .number("angleStepDeg","Шаг угла >0..180°, по умолчанию 0.5",false)
                .bool("radiusStepEnabled","Привязка к шагу радиуса",false)
                .number("radiusStepMm","Шаг радиуса >0..1000000 мм, по умолчанию 150",false).build();
        var params=MaskEditOps.screenParams().object("path","Целевая траектория; утверждённые углы вычисляются сервером",true,path).build();
        registry.register(ApiOperation.op("screen.path.preview",ApiScope.READ).title("Предпросмотр формы без изменения проекта")
                .description("Возвращает fitted, фактические края, отклонение и предупреждения. Не меняет revision, выбор и отмену.")
                .params(params).handler((c,p)->preview(c.model(),screen(c.model(),p),parse(p.path("path")))));
        registry.register(write("screen.path.approve","Утвердить траекторию экрана")
                .description("Повторяет расчёт предпросмотра на текущих данных и сохраняет физические углы. Используйте expectedRevision из предпросмотра. Один Ctrl+Z, сборка и все 3D-раскладки обновляются автоматически.")
                .params(params).handler((c,p)->{
                    var m=c.model();var s=screen(m,p);var draft=parse(p.path("path"));
                    preview(m,s,draft);m.approveScreenPath(s,draft);return inspect(m,s);
                }));
        registry.register(write("screen.path.clear","Вернуть прямой экран").description("Удаляет траекторию и круговой изгиб, сохраняя кабинеты и положение. Один Ctrl+Z.")
                .params(MaskEditOps.screenParams().build()).handler((c,p)->{
                    var m=c.model();var s=screen(m,p);m.updateScreenCurveLive(s,ScreenCurveType.FLAT,s.getStructureCurveRadiusMm(),true,true);return inspect(m,s);
                }));
        registry.register(write("screen.curve.update","Круговой изгиб экрана")
                .description("Радиус всегда в мм; cabinetAngleDeg — угол между соседями. Укажите только одно значение. Учитывает ограничения типов, заменяет траекторию и обновляет 3D.")
                .params(MaskEditOps.screenParams().enumString("curveType","Форма",true,"FLAT","CONCAVE","CONVEX")
                        .number("radiusMm","Радиус >0..1000000 мм",false).number("cabinetAngleDeg","Угол >0..180°",false).build())
                .handler((c,p)->{
                    var m=c.model();var s=screen(m,p);
                    if(s.getMountType()==ScreenMountType.FLOOR)throw ApiException.badRequest("Круговой изгиб предназначен для вертикального экрана");
                    if(p.has("radiusMm")&&p.has("cabinetAngleDeg"))throw ApiException.badRequest("Укажите радиус или угол");
                    double radius=MountOps.number(p,"radiusMm",s.getStructureCurveRadiusMm(),Double.MIN_VALUE,1_000_000);
                    if(p.has("cabinetAngleDeg"))radius=StructureCurveMath.radiusFromCabinetAngle(m.typeOf(s).getWidthMm(),MountOps.number(p,"cabinetAngleDeg",1,Double.MIN_VALUE,180));
                    if(!Double.isFinite(radius)||radius>1_000_000)throw ApiException.badRequest("Радиус больше 1000000 мм");
                    m.updateScreenCurveLive(s,ScreenCurveType.valueOf(p.path("curveType").asText()),radius,true,true);return inspect(m,s);
                }));
        var attach=MaskEditOps.screenParams().string("referenceScreenId","Опорный экран",true)
                .bool("toRight","К правому краю опоры",true).number("interiorAngleDeg","Внутренний угол 0..360°, 180 — в линию",true)
                .bool("towardViewer","Загиб к зрителю",false).build();
        registry.register(ApiOperation.op("screen.assembly.attach.preview",ApiScope.READ).title("Призрак стыковки экранов").description("Возвращает anchorX/anchorZ/yawDeg без изменения проекта, выбора и истории отмены.")
                .params(attach).handler((c,p)->attachment(c.model(),p,false)));
        registry.register(write("screen.assembly.attach","Утвердить стыковку экранов")
                .description("Те же параметры, что в preview; передайте expectedRevision, чтобы не утвердить устаревший призрак. Один Ctrl+Z.")
                .params(attach).handler((c,p)->attachment(c.model(),p,true)));
    }
    private static ApiOperation.Builder write(String name,String title) {
        return ScreenEngineeringOps.screenWrite(name,title).undoScreens((c,p)->List.copyOf(c.model().getCurrentScene().getScreens()));
    }
    private static Screen screen(AppModel m,JsonNode p) {
        Screen s=MaskEditOps.screen(m,p);
        if(m.typeOf(s)==null)throw ApiException.badRequest("Нет типа кабинета");
        return s;
    }
    private static ScreenPath.Point point(JsonNode p) {
        double x=MountOps.number(p,"x",0,-1_000_000,1_000_000),z=MountOps.number(p,"z",0,-1_000_000,1_000_000);
        return new ScreenPath.Point(Math.rint(x*10)/10,Math.rint(z*10)/10,p.path("pinned").asBoolean(false));
    }
    private static ScreenPath parse(JsonNode p) {
        var nodes=p.path("segments");ScreenEngineeringOps.arraySize(nodes,128);
        var segments=new ArrayList<ScreenPath.Segment>();
        for(var n:nodes) {
            var kind=ScreenPath.Kind.valueOf(n.path("kind").asText());var controls=new ArrayList<ScreenPath.Point>();
            for(var v:n.path("controls"))controls.add(point(v));
            if(controls.size()>30 || kind==ScreenPath.Kind.LINE&&!controls.isEmpty() || kind==ScreenPath.Kind.ARC&&controls.size()!=1 || kind==ScreenPath.Kind.BEZIER&&controls.isEmpty())
                throw ApiException.badRequest("Недопустимое число управляющих точек");
            var end=point(n.path("end"));
            segments.add(switch(kind){case LINE->ScreenPath.Segment.line(end);case ARC->new ScreenPath.Segment(kind,controls.getFirst(),null,end);case BEZIER->ScreenPath.Segment.bezier(controls,end);});
        }
        return new ScreenPath(point(p.path("start")),segments,p.path("angleStepEnabled").asBoolean(false),
                MountOps.number(p,"angleStepDeg",.5,Double.MIN_VALUE,180),p.path("radiusStepEnabled").asBoolean(false),
                MountOps.number(p,"radiusStepMm",150,Double.MIN_VALUE,1_000_000),0,List.of());
    }
    private static ObjectNode preview(AppModel m,Screen s,ScreenPath path) {
        if(s.getMountType()==ScreenMountType.FLOOR)throw ApiException.badRequest("Траектория изгиба предназначена для вертикального экрана");
        var columns=ScreenGeometryLayout.columns(s,m.typeOf(s),m.getWorkspace());
        if(!columns.compatible())throw ApiException.badRequest(columns.incompatibility());
        var fit=ScreenGeometry.fit(path,columns.specs());
        if(fit.columns().isEmpty())throw ApiException.badRequest("Нет кабинетов");
        var out=ApiJson.MAPPER.createObjectNode();out.set("path",pathJson(path));out.set("fitted",ApiJson.MAPPER.valueToTree(fit));
        out.put("canApprove",fit.endpointsClosed());
        edges(out,fit.columns(),columns.specs());return out;
    }
    private static ObjectNode inspect(AppModel m,Screen s) {
        var out=ApiJson.MAPPER.createObjectNode().put("screenId",s.getId()).put("curveType",s.getStructureCurveType().name()).put("radiusMm",s.getStructureCurveRadiusMm());
        out.set("path",pathJson(s.getScreenPath()));
        if(s.getScreenPath()!=null){var approved=out.putObject("approved").put("startYawDeg",s.getScreenPath().startYawDeg());approved.set("jointAnglesDeg",ApiJson.MAPPER.valueToTree(s.getScreenPath().jointAnglesDeg()));}
        var columns=ScreenGeometryLayout.columns(s,m.typeOf(s),m.getWorkspace());var poses=ScreenGeometryLayout.poses(s,m.typeOf(s),m.getWorkspace());
        out.set("limits",ApiJson.MAPPER.valueToTree(columns));out.set("columns",ApiJson.MAPPER.valueToTree(poses));
        out.put("validation",ScreenGeometryLayout.validation(s,m.typeOf(s),m.getWorkspace()));edges(out,poses,columns.specs());return out;
    }
    /** Return the same editable contract accepted by preview/approve, not persistence-only fields. */
    private static JsonNode pathJson(ScreenPath path) {
        if(path==null)return ApiJson.MAPPER.nullNode();
        var out=ApiJson.MAPPER.createObjectNode();out.set("start",ApiJson.MAPPER.valueToTree(path.start()));
        out.put("angleStepEnabled",path.angleStepEnabled()).put("angleStepDeg",path.angleStepDeg())
                .put("radiusStepEnabled",path.radiusStepEnabled()).put("radiusStepMm",path.radiusStepMm());
        var segments=out.putArray("segments");
        for(var segment:path.segments()){
            var node=segments.addObject().put("kind",segment.kind().name());
            node.set("end",ApiJson.MAPPER.valueToTree(segment.end()));node.set("controls",ApiJson.MAPPER.valueToTree(segment.controls()));
        }
        return out;
    }
    private static void edges(ObjectNode out,List<ScreenGeometry.Pose> poses,List<ScreenGeometry.Column> specs) {
        if(poses.isEmpty())return;
        out.set("leftEdge",ApiJson.MAPPER.valueToTree(poses.getFirst().at(-specs.getFirst().widthMm()/2)));
        out.set("rightEdge",ApiJson.MAPPER.valueToTree(poses.getLast().at(specs.getLast().widthMm()/2)));
    }
    private static Object attachment(AppModel m,JsonNode p,boolean commit) {
        Screen mover=screen(m,p),ref=ScreenEngineeringOps.screen(m.getCurrentScene(),ApiJson.requireText(p,"referenceScreenId"));
        double angle=MountOps.number(p,"interiorAngleDeg",180,0,360);boolean right=p.path("toRight").asBoolean(),toward=p.path("towardViewer").asBoolean(true);
        try {
            var pose=m.previewScreenAttachment(mover,ref,right,angle,toward);
            if(commit){m.attachStructureScreen(mover,ref,right,angle,toward);return inspect(m,mover);}
            return pose;
        }catch(IllegalArgumentException e){throw ApiException.badRequest(e.getMessage());}
    }
}
