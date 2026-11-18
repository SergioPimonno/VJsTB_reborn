package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.room.*;
import java.util.*;

/** Rack slots, stack order and movement of complete case segments use the same rules as drag/drop. */
final class RoomRackOps {
    private RoomRackOps() { }
    private record Source(RoomItemSpec spec,String movedId) { }
    static void register(ApiRegistry r) {
        r.register(RoomOps.read("room.rack.preview","Проверить место в рэк-кофре","ref ИЛИ itemId существующего блока. mode=EXACT: u0/c0 от нуля сверху/слева, c0 в двенадцатых ширины. "
                        + "DRAG: yRows — высота указателя в U, relX 0..1; штатный подбор/вставка со сдвигом соседей. Только чтение, plan.ok=false означает, что блок не влезает.")
                .params(slotParams().build()).handler((c,p)-> {var l=RoomOps.layout(c.model(),p);var cat=RoomLibraryAdapter.of(c.model());var src=source(l,cat,p);var seg=segment(l,p);return RoomOps.tree(plan(cat,seg,src,p));}));
        RoomOps.edit(r,"room.rack.place","Поместить блок в слот","Параметры room.rack.preview; план пересчитывается на актуальной ревизии. Перенос сохраняет itemId, "
                        + "не убирает исходный блок при отказе. EXACT запрещает пересечение, DRAG может сдвинуть соседей.",slotParams(),(m,l,cat,p)-> {
            var src=source(l,cat,p);var seg=segment(l,p);var plan=plan(cat,seg,src,p);if(!plan.ok())throw new ApiException(409,"rack_slot_unavailable","Нет свободного места в кофре");
            return RoomEditor.dropIntoSlot(l,ApiJson.requireText(p,"towerId"),seg.getId(),plan,src.spec().ref(),src.movedId());
        });
        RoomOps.edit(r,"room.stack.place","Поместить предмет в стопку","ref ИЛИ itemId. towerId/segmentId необязательны: новая башня либо верхняя стопка существующей; "
                        + "segmentId должен быть стопкой указанной башни. posTop=0 — сверху. Допустимы RACK/LOOSE; перенос сохраняет itemId.",
                sourceParams(RoomOps.params()).string("towerId","Башня назначения",false).string("segmentId","Стопка назначения",false).integer("posTop","Позиция от верха",false),(m,l,cat,p)-> {
                    var src=source(l,cat,p);if(src.spec().type()!=RoomItemSpec.Type.RACK&&src.spec().type()!=RoomItemSpec.Type.LOOSE)throw ApiException.badRequest("В стопку допустимы RACK/LOOSE");
                    String towerId=ApiJson.optText(p,"towerId"),segId=ApiJson.optText(p,"segmentId");if(segId!=null&&towerId==null)throw ApiException.badRequest("segmentId требует towerId");var tower=towerId==null?null:RoomOps.tower(l,towerId);var seg=segId==null?null:segment(tower,segId);
                    if(seg!=null&&!seg.isStack())throw ApiException.badRequest("Нужен слой-стопка");int position=RoomOps.integer(p,"posTop",0,0,seg==null?0:seg.getItems().size());
                    return RoomEditor.dropIntoStack(l,cat,towerId,segId,position,src.spec().ref(),src.movedId());
                });
        RoomOps.edit(r,"room.segment.add","Добавить слой башни","kind=CASE с ref рэк-кофра или STACK без ref. posTop от верха, стандарт 0. Возвращает segmentId нового слоя.",
                RoomOps.params().string("towerId","Башня",true).enumString("kind","Вид слоя",true,"CASE","STACK").object("ref","Кофр для CASE",false,RoomOps.refSchema()).integer("posTop","Позиция от верха",false),(m,l,cat,p)-> {
                    var tower=RoomOps.tower(l,ApiJson.requireText(p,"towerId"));var seg=new RoomSegment();boolean stack=p.path("kind").asText().equals("STACK");seg.setStack(stack);
                    if(stack){if(p.has("ref"))throw ApiException.badRequest("STACK без ref");}else{if(!p.has("ref"))throw ApiException.badRequest("CASE требует ref");var spec=RoomOps.spec(cat,RoomOps.ref(p.path("ref")));if(spec.type()!=RoomItemSpec.Type.CASE)throw ApiException.badRequest("Нужен рэк-кофр");seg.setCaseRef(spec.ref());}
                    int position=RoomOps.integer(p,"posTop",0,0,tower.getSegments().size());RoomRackLayout.insertSegment(tower,seg,position,null);return Map.of("towerId",tower.getId(),"segmentId",seg.getId());
                });
        RoomOps.edit(r,"room.segment.move","Перенести слой башни","Внутри башни или в другую вместе с предметами. posTop — от верха назначения. Пустая исходная башня исчезает.",
                segmentParams().string("targetTowerId","Башня назначения",true).integer("posTop","Позиция от верха",true),(m,l,cat,p)-> {
                    var seg=segment(l,p);var target=RoomOps.tower(l,ApiJson.requireText(p,"targetTowerId"));return RoomEditor.moveSegment(l,p.path("towerId").asText(),seg.getId(),target.getId(),RoomOps.integer(p,"posTop",0,0,target.getSegments().size()));
                });
        RoomOps.edit(r,"room.segment.lift","Вынести слой в новую башню","Слой с предметами сохраняет id и переносится на свободное место. Пустая исходная башня исчезает.",segmentParams(),(m,l,cat,p)-> {
            var seg=segment(l,p);return RoomEditor.liftSegmentToNewTower(l,cat,p.path("towerId").asText(),seg.getId());
        });
        RoomOps.edit(r,"room.segment.delete","Удалить слой башни","Для непустого слоя требуется discardItems=true. Пустая башня после удаления исчезает; room.undo возвращает весь состав.",segmentParams().bool("discardItems","Явно удалить вложенные предметы",false),(m,l,cat,p)-> {
            var tower=RoomOps.tower(l,p.path("towerId").asText());var seg=segment(tower,ApiJson.requireText(p,"segmentId"));if(!seg.getItems().isEmpty()&&!p.path("discardItems").asBoolean())throw new ApiException(409,"segment_not_empty","Нужен discardItems=true для удаления содержимого");tower.getSegments().remove(seg);if(tower.getSegments().isEmpty())l.getTowers().remove(tower);return null;
        });
        RoomOps.edit(r,"room.stack.reorder","Порядок предметов в стопке","itemIds — точная перестановка всех предметов выбранной стопки **снизу вверх**, как хранятся в модели (posTop в командах вставки считается сверху).",
                segmentParams().array("itemIds","Полный порядок снизу вверх",true,ScreenEngineeringOps.stringItem()),(m,l,cat,p)-> {
                    var seg=segment(l,p);if(!seg.isStack())throw ApiException.badRequest("Нужен слой-стопка");var ids=p.path("itemIds").isEmpty()?List.<String>of():ScreenEngineeringOps.ids(p.path("itemIds"));if(ids.size()!=seg.getItems().size())throw ApiException.badRequest("Нужны все itemIds стопки");var ordered=new ArrayList<RoomRackItem>();for(String id:ids)ordered.add(seg.getItems().stream().filter(it->it.getId().equals(id)).findFirst().orElseThrow(()->ApiException.notFound("Нет предмета в стопке")));seg.setItems(ordered);return null;
                });
    }
    private static ApiJson.SchemaBuilder sourceParams(ApiJson.SchemaBuilder b){return b.object("ref","Новая позиция библиотеки",false,RoomOps.refSchema()).string("itemId","Существующий блок/предмет для переноса",false);}
    private static ApiJson.SchemaBuilder segmentParams(){return RoomOps.params().string("towerId","Башня",true).string("segmentId","Слой башни",true);}
    private static ApiJson.SchemaBuilder slotParams(){return sourceParams(segmentParams()).enumString("mode","Способ размещения",false,"EXACT","DRAG").integer("u0","Начальный U от верха, 0-based",false).integer("c0","Начальная 1/12 ширины, 0-based",false).number("yRows","Указатель от верха в U",false).number("relX","Указатель от левого края 0..1",false);}
    private static Source source(ControlRoomLayout l,RoomCatalog cat,JsonNode p){if(p.has("ref")==p.has("itemId"))throw ApiException.badRequest("Нужен ref ИЛИ itemId");if(p.has("ref"))return new Source(RoomOps.spec(cat,RoomOps.ref(p.path("ref"))),null);String id=ApiJson.requireText(p,"itemId");var found=RoomEditor.locateItem(l,id);if(found==null)throw ApiException.notFound("Нет блока/предмета в башнях");return new Source(RoomOps.spec(cat,found.item().getRef()),id);}
    private static RoomSegment segment(ControlRoomLayout l,JsonNode p){return segment(RoomOps.tower(l,ApiJson.requireText(p,"towerId")),ApiJson.requireText(p,"segmentId"));}
    private static RoomSegment segment(RoomTower t,String id){var seg=RoomEditor.segment(t,id);if(seg==null)throw ApiException.notFound("Нет слоя этой башни");return seg;}
    private static RoomEditor.SlotPlan plan(RoomCatalog cat,RoomSegment seg,Source src,JsonNode p){var spec=src.spec();if(seg.isStack()||RoomOps.spec(cat,seg.getCaseRef()).type()!=RoomItemSpec.Type.CASE)throw ApiException.badRequest("Нужен рэк-кофр");if(spec.type()!=RoomItemSpec.Type.RACK||spec.rackUnits()<1||spec.widthTwelfths()<1||spec.widthTwelfths()>12)throw ApiException.badRequest("Нужен рэковый блок с допустимыми U/шириной");
        if(p.path("mode").asText("EXACT").equals("DRAG")){if(p.has("u0")||p.has("c0"))throw ApiException.badRequest("DRAG использует yRows/relX");return RoomEditor.planSlot(cat,seg,spec,src.movedId(),RoomOps.requiredNumber(p,"yRows",0,10000),RoomOps.requiredNumber(p,"relX",0,1));}
        if(p.has("yRows")||p.has("relX"))throw ApiException.badRequest("EXACT использует u0/c0");if(!p.has("u0"))throw ApiException.badRequest("EXACT требует u0");int u0=RoomOps.integer(p,"u0",0,0,10000),c0=RoomOps.integer(p,"c0",0,0,11);return new RoomEditor.SlotPlan(RoomRackLayout.fits(cat,seg,u0,spec.rackUnits(),src.movedId(),c0,spec.widthTwelfths()),u0,c0,spec.widthTwelfths(),false,null);
    }
}
