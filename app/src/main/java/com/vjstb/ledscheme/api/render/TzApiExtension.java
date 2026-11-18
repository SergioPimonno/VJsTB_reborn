package com.vjstb.ledscheme.api.render;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.vjstb.ledscheme.api.*;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.content.ContentLibrary;
import com.vjstb.ledscheme.service.tz.*;
import com.vjstb.ledscheme.settings.*;
import com.vjstb.ledscheme.ui.TzEditorDialog;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import javax.imageio.ImageIO;

/** Local template editing and native DOCX/PDF export, always from a detached project snapshot. */
public final class TzApiExtension implements ApiExtension {
 @Override public void register(ApiRegistry r){
  r.register(op("tz.templates.get",ApiScope.READ,"Шаблоны технического задания","Полные личные и общие шаблоны; hash личного файла для записи. variables — список name/value. Встроенный шаблон доступен без записи файла. Серверная публикация сюда не входит.")
   .handler((c,p)->catalog(c.model())));
  for(String action:List.of("create","update","duplicate","delete")){
   var params=ApiJson.object().string("expectedHash","hash из tz.templates.get",true);
   if(!action.equals("create"))params.string("templateId","id шаблона",true);
   if(action.equals("create")||action.equals("update"))params.object("fields","Поля; blocks/variables заменяются целиком",true,fields());
   if(action.equals("duplicate"))params.string("name","Имя личной копии",true);
   r.register(op("tz.template."+action,ApiScope.WRITE,"Шаблон ТЗ: "+action,"Личная библиотека ТЗ, без Ctrl+Z. Общий шаблон можно duplicate. Для записи нужны baseRevision и expectedHash. Открытый ручной редактор — 409 editor_busy, чтобы сохранить его несохранённые правки. Возвращает актуальный каталог с hash.")
    .ownUndo().requiresRevision().params(params.build()).handler((c,p)->edit(c.model(),p,action)));
  }
  for(boolean export:List.of(false,true)){
   var params=ApiJson.object().string("sceneId","Сцена",true).string("templateId","Сохранённый шаблон; иначе встроенный",false)
    .object("template","Разовый шаблон вместо templateId",false,fields()).string("layoutId","3D-раскладка для иллюстраций, иначе первая",false);
   if(export)params.enumString("format","Формат, стандарт DOCX",false,"DOCX","PDF").bool("allowWarnings","Разрешить документ с отсутствующими иллюстрациями",false);
   r.register(op(export?"export.tz":"tz.preview",export?ApiScope.EXPORT:ApiScope.READ,export?"Экспорт технического задания":"Проверить техническое задание",
    "Штатные таблицы, маски, текст/переменные, картинки и 3D на снимке сцены. templateId ИЛИ разовый template. Не меняет проект/выбор/таймлайн. "
    +(export?"DOCX/PDF в новом каталоге разрешённой папки; при пропущенных иллюстрациях отказ, если allowWarnings не задан.":"Возвращает структурированный документ, размеры иллюстраций и предупреждения; файлов не создаёт."))
    .params(params.build()).handler((c,p)->{
     if(p.has("templateId")&&p.has("template"))throw ApiException.badRequest("templateId ИЛИ template");
     TzTemplate template=p.has("template")?apply(new TzTemplate(),p.get("template")):p.has("templateId")?lookup(c.model(),load(c.model()),ApiJson.requireText(p,"templateId")):TzTemplate.defaultTemplate();
     template=ApiJson.MAPPER.treeToValue(ApiJson.MAPPER.valueToTree(template),TzTemplate.class);validate(template);final TzTemplate capturedTemplate=template;AppModel copy=Stage3dApiExtension.snapshot(c.model(),ApiJson.requireText(p,"sceneId"));ContentLibrary library=c.model().contentLibrary();var root=c.runtime().settings().exportDirectory();String layoutId=ApiJson.optText(p,"layoutId");
     SettingsManager settings=new SettingsManager(new SettingsStore(c.model().getStore().getWorkspaceFile().toPath().getParent().resolve(SettingsStore.defaultSettingsFile().getName()).toFile()));
     return (ApiWork)()->{Data data=new Data(copy,settings,library,layoutId);TzDocument doc=TzDocumentBuilder.build(capturedTemplate,data);List<String> warnings=data.warnings();
      if(!export)return document(doc,warnings);
      if(!warnings.isEmpty()&&!p.path("allowWarnings").asBoolean())throw new ApiException(409,"tz_incomplete","ТЗ имеет пропущенные иллюстрации: "+String.join("; ",warnings)+"; проверьте tz.preview");
      String format=p.path("format").asText("DOCX");return ApiExports.write(root,warnings,dir->{if(format.equals("PDF"))TzPdfWriter.write(doc,ApiExports.file(dir,"technical-requirements.pdf").toFile());else TzDocxWriter.write(doc,ApiExports.file(dir,"technical-requirements.docx").toFile());});};}));
  }
 }
 private static ApiOperation.Builder op(String name,ApiScope scope,String title,String desc){return ApiOperation.op(name,scope).module(Modules.CONTENT_TZ).title(title).description(desc);}
 private static Path file(AppModel m){return m.getStore().getWorkspaceFile().toPath().toAbsolutePath().getParent().resolve("tz-templates.json");}
 private static String hash(AppModel m)throws Exception{Path p=file(m);if(!Files.exists(p))return "absent";if(Files.size(p)>16*1024*1024)throw ApiException.badRequest("Файл шаблонов больше 16 МиБ");return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p)));}
 private static List<TzTemplate> load(AppModel m)throws Exception{Path p=file(m);if(!Files.exists(p)){var t=TzTemplate.defaultTemplate();t.setId("builtin-content-tz");return new ArrayList<>(List.of(t));}hash(m);try{return new ArrayList<>(ApiJson.MAPPER.readValue(p.toFile(),ApiJson.MAPPER.getTypeFactory().constructCollectionType(List.class,TzTemplate.class)));}catch(Exception e){throw new ApiException(409,"tz_library_invalid","Файл шаблонов повреждён; автоматическая перезапись запрещена");}}
 private static JsonNode catalog(AppModel m)throws Exception{ObjectNode out=ApiJson.MAPPER.createObjectNode().put("hash",hash(m));ArrayNode own=out.putArray("personal"),shared=out.putArray("shared");for(var t:load(m))own.add(dto(t));for(var t:m.getWorkspace().getLibrary().getSharedTzTemplates())shared.add(dto(t));return out;}
 private static TzTemplate lookup(AppModel m,List<TzTemplate> own,String id){for(var t:own)if(t.getId().equals(id))return t;for(var t:m.getWorkspace().getLibrary().getSharedTzTemplates())if(t.getId().equals(id))return t;throw ApiException.notFound("Нет шаблона ТЗ");}
 private static JsonNode edit(AppModel m,JsonNode p,String action)throws Exception{
  if(TzEditorDialog.isEditing(m))throw new ApiException(409,"editor_busy","Открыт ручной редактор ТЗ с рабочей копией");
  if(!hash(m).equals(ApiJson.requireText(p,"expectedHash")))throw new ApiException(409,"tz_library_changed","Шаблоны изменились; перечитайте tz.templates.get");
  var own=load(m);TzTemplate target=action.equals("create")?null:lookup(m,own,ApiJson.requireText(p,"templateId"));
  if((action.equals("update")||action.equals("delete"))&&!own.contains(target))throw ApiException.forbidden("Общий шаблон можно только копировать");
  switch(action){case "create"->{var t=apply(new TzTemplate(),p.path("fields"));validate(t);own.add(t);}case "update"->{TzTemplate updated=apply(ApiJson.MAPPER.treeToValue(ApiJson.MAPPER.valueToTree(target),TzTemplate.class),p.path("fields"));validate(updated);own.set(own.indexOf(target),updated);}case "duplicate"->{var t=target.copy();t.setName(ApiJson.requireText(p,"name"));validate(t);own.add(t);}case "delete"->own.remove(target);default->throw new IllegalArgumentException(action);}
  new TzTemplateStore(file(m).toFile()).save(own);return catalog(m);
 }
 private static TzTemplate apply(TzTemplate base,JsonNode fields)throws Exception{
  if(fields.has("name")&&(fields.path("name").asText().isBlank()||fields.path("name").asText().length()>200))throw ApiException.badRequest("name: 1..200 символов");
  if(fields.has("accentColor")&&!fields.path("accentColor").asText().matches("(?i)[0-9a-f]{6}"))throw ApiException.badRequest("accentColor: RRGGBB");
  ObjectNode data=ApiJson.MAPPER.valueToTree(base);fields.fields().forEachRemaining(e->{if(!e.getKey().equals("variables"))data.set(e.getKey(),e.getValue());});
  if(fields.has("variables")){ObjectNode vars=data.putObject("variables");for(JsonNode v:fields.path("variables")){String name=ApiJson.requireText(v,"name");if(!name.matches("[A-Za-z][A-Za-z0-9_]{0,79}")||vars.has(name))throw ApiException.badRequest("Имена переменных должны быть уникальными: латиница, цифры, _");vars.put(name,v.path("value").asText());}}
  return ApiJson.MAPPER.treeToValue(data,TzTemplate.class);
 }
 private static ObjectNode dto(TzTemplate t){ObjectNode n=ApiJson.MAPPER.valueToTree(t);ArrayNode a=n.putArray("variables");t.getVariables().forEach((k,v)->a.addObject().put("name",k).put("value",v));return n;}
 private static void validate(TzTemplate t)throws Exception{
  if(t.getName().isBlank()||t.getName().length()>200||t.getFontName().length()>120)throw ApiException.badRequest("Название до 200 символов, шрифт до 120");
  if(t.getBlocks().size()>500||t.getVariables().size()>200)throw ApiException.badRequest("Не более 500 блоков и 200 переменных");
  imagePath(t.getLogoPath());Set<String> ids=new HashSet<>();for(var b:t.getBlocks()){if(!ids.add(b.getId()))throw ApiException.badRequest("Повторяется id блока");if(b.getText().length()>64000||b.getTitle().length()>4000||b.getNotes().size()>1000)throw ApiException.badRequest("Слишком большой блок ТЗ");if(b.isEnabled()&&b.getType()==TzBlock.Type.IMAGE&&b.getImage()==TzBlock.Image.FILE){if(b.getImagePath()==null||b.getImagePath().isBlank())throw ApiException.badRequest("У блока FILE не указан imagePath");imagePath(b.getImagePath());}}
 }
 private static void imagePath(String value)throws Exception{if(value==null||value.isBlank())return;Path p=Path.of(value);if(!p.isAbsolute()||!Files.isRegularFile(p)||Files.size(p)>32L*1024*1024)throw ApiException.badRequest("Картинка: существующий абсолютный путь, до 32 МиБ");
  try(var in=ImageIO.createImageInputStream(p.toFile())){var readers=ImageIO.getImageReaders(in);if(!readers.hasNext())throw ApiException.badRequest("Неподдержанная картинка");var reader=readers.next();try{reader.setInput(in);if((long)reader.getWidth(0)*reader.getHeight(0)>25000000)throw ApiException.badRequest("Картинка больше 25 Мпикс");}finally{reader.dispose();}}}
 private static ObjectNode fields(){ObjectNode str=ApiJson.MAPPER.createObjectNode().put("type","string").put("maxLength",64000);
  ObjectNode block=ApiJson.object().string("id","id существующего блока; новым не нужен",false).enumString("type","Тип блока",false,enums(TzBlock.Type.values())).string("title","Заголовок",false).integer("level","Уровень 1..3",false).string("text","Текст",false).bool("bullets","Список",false).enumString("source","Источник",false,enums(TzBlock.Source.values()))
   .array("columns","Колонки",false,enumSchema(TzBlock.Column.values())).enumString("image","Вид изображения",false,enums(TzBlock.Image.values())).string("imagePath","Путь картинки; пустой очищает",false).integer("imageWidthPercent","Ширина 10..100%",false).bool("imageAutoLayout","Автораскладка",false).string("previewCamera","Имя камеры",false).bool("previewContent","Контент в 3D",false).number("previewTimeSec","Время 0..60",false).integer("previewWidthPx","Ширина 320..3840",false).array("notes","Пояснения",false,str).bool("enabled","Включить",false).build();
  bounds(block,"level",1,3);bounds(block,"imageWidthPercent",10,100);bounds(block,"previewTimeSec",0,60);bounds(block,"previewWidthPx",320,3840);
  ObjectNode fields=ApiJson.object().string("name","Название",false).string("fontName","Шрифт",false).string("accentColor","RRGGBB",false).string("logoPath","Путь логотипа; пустой очищает",false)
   .array("blocks","Блоки по порядку, замена целиком",false,block).array("variables","Переменные",false,ApiJson.object().string("name","Имя",true).string("value","Значение",true).build()).build();
  ((ObjectNode)fields.path("properties").get("blocks")).put("maxItems",500);((ObjectNode)fields.path("properties").get("variables")).put("maxItems",200);return fields;
 }
 private static void bounds(ObjectNode s,String name,double min,double max){((ObjectNode)s.path("properties").get(name)).put("minimum",min).put("maximum",max);}
 private static String[] enums(Enum<?>[] v){return Arrays.stream(v).map(Enum::name).toArray(String[]::new);}
 private static ObjectNode enumSchema(Enum<?>[] values){ObjectNode s=ApiJson.MAPPER.createObjectNode().put("type","string");var a=s.putArray("enum");for(var v:values)a.add(v.name());return s;}
 private static JsonNode document(TzDocument d,List<String> warnings){ObjectNode out=ApiJson.MAPPER.createObjectNode().put("fontName",d.fontName()).put("accentColor",d.accentColor());out.set("warnings",ApiJson.MAPPER.valueToTree(warnings));ArrayNode a=out.putArray("elements");for(var e:d.elements())a.add(element(e));return out;}
 private static JsonNode element(TzDocument.Element e){ObjectNode n=ApiJson.MAPPER.createObjectNode().put("type",e.getClass().getSimpleName());if(e instanceof TzDocument.Picture pic){n.put("caption",pic.caption()).put("width",pic.image().getWidth()).put("height",pic.image().getHeight()).put("widthPercent",pic.widthPercent());}
  else if(e instanceof TzDocument.PictureRow row){var a=n.putArray("pictures");row.pictures().forEach(p->a.add(element(p)));}else n.set("content",ApiJson.MAPPER.valueToTree(e));return n;}
 private static final class Data implements TzDataSource{
  final AppModel copy;final SceneTzDataSource base;final ContentLibrary library;final String layoutId;final List<String> warnings=new ArrayList<>();
  Data(AppModel m,SettingsManager s,ContentLibrary library,String layoutId){copy=m;base=new SceneTzDataSource(m,m.getCurrentScene(),s);this.library=library;this.layoutId=layoutId;}
  public List<Item> items(TzBlock.Source s){return base.items(s);}public BufferedImage mask(TzBlock.Source s,Item i,int max){return base.mask(s,i,max);}public BufferedImage canvasPlan(int max){return base.canvasPlan(max);}public Map<String,String> builtinVariables(){return base.builtinVariables();}public List<String>warnings(){return List.copyOf(warnings);}
  public BufferedImage preview3d(String cameraName,boolean content,double time,int width){try{var layouts=copy.getCurrentScene().getStageVizLayouts();if(layouts.isEmpty())throw new IllegalStateException("Нет 3D-раскладки");var layout=layoutId==null?layouts.get(0):Stage3dApiExtension.layout(copy,layoutId);String camera=null;if(cameraName!=null&&!cameraName.isBlank())camera=layout.getCameras().stream().filter(c->c.getName().equals(cameraName)).findFirst().orElseThrow(()->new IllegalArgumentException("Нет камеры "+cameraName)).getId();return Stage3dApiExtension.render(copy,layout,camera,content,time,width,Math.max(1,width*9/16),library);}catch(Exception|LinkageError e){warnings.add("3D: "+e.getMessage());return null;}}
 }
}
