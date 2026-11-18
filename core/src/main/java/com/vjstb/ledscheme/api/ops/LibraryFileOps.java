package com.vjstb.ledscheme.api.ops;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Preflight on a detached library, then one atomic library-file replacement. No partial row imports. */
public final class LibraryFileOps {
 private LibraryFileOps() { }
 private record Parsed(Map<String,List<JsonNode>> records,List<String> warnings,String hash) { }
 private record Plan(Library library,ArrayNode changes,List<String> warnings,String hash) { }
 private static final Map<String,String> KIND=Map.ofEntries(Map.entry("CABINET","cabinets"),Map.entry("EQUIPMENT","equipment"),Map.entry("CABLE","cables"),Map.entry("CABLE_LENGTH","cableLengths"),Map.entry("HOIST","hoists"),Map.entry("TRUSS","trusses"),Map.entry("STRUCTURE_FRAME","structureFrames"),Map.entry("CASE","cases"),Map.entry("VEHICLE","vehicles"),Map.entry("ROOM_EQUIPMENT","roomEquipment"),Map.entry("ROOM_FURNITURE","roomFurniture"),Map.entry("RECEIVER_CARD","receiverCards"),Map.entry("POWER_SUPPLY","powerSupplies"),Map.entry("NETWORK_DEVICE","networkDevices"),Map.entry("POWER_CONNECTOR","powerConnectors"));
 public static void register(ApiRegistry r){
  for(boolean apply:List.of(false,true)){
   var params=ApiJson.object().string("path","JSON или XLSX, абсолютный путь",true).string("category","Для старого JSON-массива без kind",false).bool("updateExisting","Обновлять личные совпадения по имени/режиму/категории, иначе пропускать",false);
   if(apply)params.string("sha256","Хэш из preview",true).bool("allowWarnings","Принять пропуски/предупреждения preview",false);
   var op=ApiOperation.op(apply?"library.import":"library.import.preview",apply?ApiScope.WRITE:ApiScope.READ).title(apply?"Импортировать библиотеку":"Проверить импорт библиотеки")
    .description("JSON одной категории (kind/items или массив + category), полный пакет AVE_LIBRARY, старый bundle (controllerTypes конвертируются в equipment) либо штатный XLSX. Все строки сначала проверяются на копии; общие совпадения пропускаются. updateExisting=false по умолчанию. "
     +"Смену receiverCardSeparate/cardOutput существующих записей выполняйте отдельно через update с подтверждением последствий. Новые карты/гнёзда получают независимые id. "
     +(apply?"Нужны baseRevision и sha256; при предупреждениях allowWarnings=true. Одна атомарная запись library.json, без Ctrl+Z и смены сцены.":"Возвращает changes, warnings, sha256 и previewRevision; файлы и модель не меняет."));
   if(apply)op.ownUndo().requiresRevision();r.register(op.params(params.build()).handler((c,p)->{
    Parsed parsed=read(c.model(),p);if(apply&&!parsed.hash().equalsIgnoreCase(ApiJson.requireText(p,"sha256")))throw new ApiException(409,"import_file_changed","Файл изменился; повторите preview");
    Plan plan=prepare(c.model(),parsed,p.path("updateExisting").asBoolean());
    if(apply&&!plan.warnings().isEmpty()&&!p.path("allowWarnings").asBoolean())throw new ApiException(409,"library_import_warnings","Прочитайте warnings из preview; требуется allowWarnings=true");
    if(apply&&!plan.changes().isEmpty())c.model().commitLibraryImport(plan.library());ObjectNode out=ApiJson.MAPPER.createObjectNode().put("sha256",plan.hash()).put("applied",apply).put("idsProvisional",!apply).put("previewRevision",c.runtime().revision());out.set("changes",plan.changes());out.set("warnings",ApiJson.MAPPER.valueToTree(plan.warnings()));return out;}));
  }
  r.register(ApiOperation.op("export.library.json",ApiScope.EXPORT).title("Экспорт библиотек JSON")
   .description("category необязательна: одна категория в штатном kind/items, иначе полный пакет AVE_LIBRARY из 15 редактируемых категорий. По умолчанию только личные записи; includeShared добавляет доступные общие. Новый каталог разрешённой папки; без синхронизации сервера.")
   .params(ApiJson.object().string("category","Категория",false).bool("includeShared","Включить общие",false).build()).handler((c,p)->{ObjectNode data=ApiJson.MAPPER.createObjectNode();String category=ApiJson.optText(p,"category");boolean shared=p.path("includeShared").asBoolean();
    if(category!=null){var k=kind(category);data.put("kind",KIND.entrySet().stream().filter(e->e.getValue().equals(category)).map(Map.Entry::getKey).findFirst().orElseThrow());data.set("items",records(c.model(),k,shared));}
    else{data.put("kind","AVE_LIBRARY").put("formatVersion",1);ObjectNode cats=data.putObject("categories");for(var k:LibraryWriteOps.kinds())cats.set(k.name(),records(c.model(),k,shared));}
    byte[] bytes=ApiJson.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(data);var root=c.runtime().settings().exportDirectory();return (ApiWork)()->ApiExports.write(root,List.of(),dir->Files.write(ApiExports.file(dir,"library.json"),bytes));}));
  r.register(ApiOperation.op("export.library.xlsxTemplate",ApiScope.EXPORT).title("Шаблон Excel для импорта библиотеки")
   .description("Штатный XLSX-шаблон с инструкциями и выпадающими списками текущей библиотеки. Кабинеты, оборудование, кабели, приёмные карты и БП. Создаёт новый файл в разрешённой папке.")
   .handler((c,p)->{var vocabulary=c.model().libraryXlsxVocabulary();var root=c.runtime().settings().exportDirectory();return (ApiWork)()->ApiExports.write(root,List.of(),dir->LibraryXlsx.writeTemplate(ApiExports.file(dir,"library-template.xlsx").toFile(),vocabulary));}));
 }
 private static LibraryWriteOps.Kind<?> kind(String name){return LibraryWriteOps.kinds().stream().filter(k->k.name().equals(name)).findFirst().orElseThrow(()->ApiException.badRequest("Неизвестная редактируемая категория: "+name));}
 private static <T> ArrayNode records(AppModel m,LibraryWriteOps.Kind<T> k,boolean shared){ArrayNode a=ApiJson.MAPPER.createArrayNode();for(T t:k.entries().apply(m))if(shared||!k.shared().test(m,LibraryWriteOps.tree(t).path("id").asText()))a.add(LibraryWriteOps.tree(t));return a;}
 private static Parsed read(AppModel m,JsonNode p)throws Exception{Path path=Path.of(ApiJson.requireText(p,"path"));String ext=path.getFileName()==null?"":path.getFileName().toString().toLowerCase(Locale.ROOT);if(!path.isAbsolute()||!Files.isRegularFile(path)||(!ext.endsWith(".json")&&!ext.endsWith(".xlsx")))throw ApiException.badRequest("Нужен абсолютный путь JSON или XLSX");byte[] bytes=bounded(path);String hash=hash(bytes);Map<String,List<JsonNode>> rows=new LinkedHashMap<>();List<String> warnings=new ArrayList<>();
  if(ext.endsWith(".xlsx")){
   var parsed=LibraryXlsx.parse(path.toFile(),m.libraryXlsxVocabulary());if(!hash.equals(hash(bounded(path))))throw new ApiException(409,"import_file_changed","XLSX изменился во время чтения");
   // Apply the native spreadsheet semantics on a separate library first, including blank-cell preservation.
   Library copy=ApiJson.MAPPER.convertValue(m.getWorkspace().getLibrary(),Library.class);
   var report=LibraryXlsx.merge(parsed,new LibraryXlsx.Libraries(copy.getSharedCabinetTypes(),copy.getCabinetTypes(),copy.getSharedEquipmentPresets(),copy.getEquipmentPresets(),copy.getSharedCableTypes(),copy.getCableTypes(),copy.getSharedReceiverCardTypes(),copy.getReceiverCardTypes(),copy.getSharedPowerSupplyTypes(),copy.getPowerSupplyTypes()));warnings.addAll(report.warnings());
   Map<String,JsonNode> before=new HashMap<>();for(var k:LibraryWriteOps.kinds())for(var t:k.entries().apply(m)){JsonNode n=LibraryWriteOps.tree(t);before.put(k.name()+":"+n.path("id").asText(),n);}
   Map<String,List<?>> changed=Map.of("cabinets",copy.getCabinetTypes(),"equipment",copy.getEquipmentPresets(),"cables",copy.getCableTypes(),"receiverCards",copy.getReceiverCardTypes(),"powerSupplies",copy.getPowerSupplyTypes());
   changed.forEach((cat,entries)->{for(var t:entries){JsonNode n=LibraryWriteOps.tree(t);if(!n.equals(before.get(cat+":"+n.path("id").asText())))rows.computeIfAbsent(cat,x->new ArrayList<>()).add(n);}});
  }else{JsonNode root;try{root=ApiJson.MAPPER.readTree(bytes);}catch(Exception e){throw ApiException.badRequest("Некорректный JSON библиотеки");}
   if(root==null||root.isNull())throw ApiException.badRequest("Пустой JSON библиотеки");
   if(root.path("kind").asText().equals("AVE_LIBRARY")){if(root.path("formatVersion").asInt()!=1||!root.path("categories").isObject())throw ApiException.badRequest("Неподдержанная версия пакета");var it=root.path("categories").fields();while(it.hasNext()){var e=it.next();addRows(rows,e.getKey(),e.getValue());}}
   else if(root.has("cabinetTypes")||root.has("equipmentPresets")||root.has("cableTypes")||root.has("controllerTypes")){for(var e:Map.of("cabinetTypes","cabinets","equipmentPresets","equipment","cableTypes","cables").entrySet())if(root.has(e.getKey()))addRows(rows,e.getValue(),root.get(e.getKey()));if(root.has("controllerTypes"))addLegacyControllers(rows,root.get("controllerTypes"));}
   else if(root.path("kind").asText().equals("CONTROLLER"))addLegacyControllers(rows,root.path("items"));
   else{String category=KIND.get(root.path("kind").asText());if(category==null)category=ApiJson.optText(p,"category");if(category==null)throw ApiException.badRequest("Для массива без kind нужна category");addRows(rows,category,root.isArray()?root:root.path("items"));}}
  if(rows.values().stream().mapToInt(List::size).sum()>10000)throw ApiException.badRequest("Не более 10000 записей за импорт");return new Parsed(rows,warnings,hash);
 }
 private static void addLegacyControllers(Map<String,List<JsonNode>> rows,JsonNode array){
  if(!array.isArray())throw ApiException.badRequest("controllerTypes должен быть массивом");
  if(array.size()>10000)throw ApiException.badRequest("Не более 10000 записей за импорт");
  List<JsonNode> equipment=rows.computeIfAbsent("equipment",k->new ArrayList<>());
  for(JsonNode row:array){
   if(!row.isObject())throw ApiException.badRequest("Запись старого контроллера должна быть объектом");
   try{var legacy=ApiJson.MAPPER.treeToValue(row,ControllerType.class);equipment.add(LibraryWriteOps.tree(AppModel.equipmentPresetFromLegacyControllerType(legacy)));}
   catch(Exception e){throw ApiException.badRequest("Некорректная запись старого контроллера");}
  }
 }
 private static void addRows(Map<String,List<JsonNode>> rows,String category,JsonNode array){kind(category);if(!array.isArray())throw ApiException.badRequest("Список записей должен быть массивом");List<JsonNode> out=rows.computeIfAbsent(category,k->new ArrayList<>());for(JsonNode n:array){if(!n.isObject())throw ApiException.badRequest("Запись должна быть объектом");out.add(n);}}
 private static Plan prepare(AppModel model,Parsed parsed,boolean update){return model.previewLibraryEdit(shadow->{ArrayNode changes=ApiJson.MAPPER.createArrayNode();List<String>warnings=new ArrayList<>(parsed.warnings());for(var e:parsed.records().entrySet())applyRows(shadow,kind(e.getKey()),e.getValue(),update,changes,warnings);return new Plan(shadow.getWorkspace().getLibrary(),changes,warnings,parsed.hash());});}
 private static <T>void applyRows(AppModel m,LibraryWriteOps.Kind<T> k,List<JsonNode> rows,boolean update,ArrayNode changes,List<String>warnings){
  for(JsonNode row:rows){ObjectNode fields=LibraryWriteOps.editable(row,LibrarySchemas.fields(k.name()));String key=k.name().equals("cables")?"label":"name";String name=ApiJson.requireText(fields,key).trim();T match=null;
   for(T t:k.entries().apply(m)){JsonNode n=LibraryWriteOps.tree(t);boolean same=name.equalsIgnoreCase(n.path(key).asText().trim());if(k.name().equals("equipment")||k.name().equals("cables"))same&=row.path("mode").asText("POWER").equals(n.path("mode").asText());if(k.name().equals("equipment"))same&=row.path("category").asText("CUSTOM").equals(n.path("category").asText());if(same){match=t;break;}}
   if(match!=null&&(k.shared().test(m,LibraryWriteOps.tree(match).path("id").asText())||!update)){warnings.add(k.name()+" / "+name+": совпадение пропущено (общая запись или updateExisting=false)");continue;}
   if(match!=null&&LibraryWriteOps.impact(m,match,fields).path("requiresAcknowledgement").asBoolean())throw new ApiException(409,"individual_update_required",k.name()+" / "+name+": смену модульного флага/типа выхода БП выполните отдельным update после preview");
   LibraryWriteOps.remapSocketIds(fields);JsonNode result=LibraryWriteOps.save(m,k,match,fields,false,true).path("record");changes.addObject().put("category",k.name()).put("name",name).put("action",match==null?"create":"update").put("id",result.path("id").asText());
  }
 }
 private static byte[] bounded(Path path)throws Exception{if(Files.size(path)>64L*1024*1024)throw ApiException.badRequest("Файл больше 64 МиБ");try(var in=Files.newInputStream(path)){byte[] bytes=in.readNBytes(64*1024*1024+1);if(bytes.length>64*1024*1024)throw ApiException.badRequest("Файл больше 64 МиБ");return bytes;}}
 private static String hash(byte[] bytes)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
}
