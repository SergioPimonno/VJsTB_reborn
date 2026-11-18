package com.vjstb.ledscheme.api;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
class TzApiTest {
 @TempDir Path dir;AppModel model;ApiRuntime runtime;Scene scene;
 final ApiCaller writer=new ApiCaller("documents","test",EnumSet.allOf(ApiScope.class));
 @BeforeEach void setup(){model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));ApiSettings settings=new ApiSettings(dir.resolve("api/config.json").toFile());settings.setExportDirectory(dir.resolve("exports"));runtime=new ApiRuntime(model,ExternalApi.defaultRegistry(),settings);runtime.onModelThread(()->{model.selectProject(model.addProject("Festival"));scene=model.addScene("Main");model.selectScene(scene);CabinetType t=new CabinetType();t.setName("Tile");model.addCabinetType(t);model.addScreen("Screen Alpha",t.getId(),2,3,0,0);return null;});}
 ObjectNode p(){return ApiJson.MAPPER.createObjectNode();}ObjectNode json(String s)throws Exception{return(ObjectNode)ApiJson.MAPPER.readTree(s);}
 JsonNode call(String op,JsonNode p){return ApiJson.MAPPER.valueToTree(runtime.invoke(writer,op,p,runtime.revision()).result());}
 String hash(){return call("tz.templates.get",p()).path("hash").asText();}
 ObjectNode fields()throws Exception{return json("""
 {"name":"Production requirements","accentColor":"13579B","variables":[{"name":"codec","value":"Hap Alpha"}],"blocks":[
 {"type":"HEADING","title":"{project} / {scene}","level":1},
 {"type":"TEXT","text":"Codec: {codec}"},
 {"type":"TABLE","source":"SCREENS","title":"Screens"},
 {"type":"IMAGE","image":"MASK","source":"SCREENS","title":"Mask"}]}
 """);}
 @Test void editsRoundTripAndDetectConcurrentFileChanges()throws Exception{String absent=hash();assertEquals("absent",absent);assertFalse(Files.exists(dir.resolve("tz-templates.json")));
 JsonNode saved=call("tz.template.create",p().put("expectedHash",absent).set("fields",fields()));JsonNode t=saved.path("personal").get(1);String id=t.path("id").asText();assertEquals("Hap Alpha",t.path("variables").get(0).path("value").asText());
 assertEquals("tz_library_changed",assertThrows(ApiException.class,()->call("tz.template.update",p().put("templateId",id).put("expectedHash",absent).set("fields",p().put("name","Stale")))).code());
 JsonNode changed=call("tz.template.update",p().put("templateId",id).put("expectedHash",hash()).set("fields",p().put("name","Updated")));assertEquals("Updated",changed.path("personal").get(1).path("name").asText());
 JsonNode duplicate=call("tz.template.duplicate",p().put("templateId",id).put("expectedHash",hash()).put("name","Copy"));assertNotEquals(id,duplicate.path("personal").get(2).path("id").asText());assertNotEquals(t.path("blocks").get(0).path("id"),duplicate.path("personal").get(2).path("blocks").get(0).path("id"));
 call("tz.template.delete",p().put("templateId",id).put("expectedHash",hash()));assertEquals(2,call("tz.templates.get",p()).path("personal").size());assertEquals("Copy",call("tz.templates.get",p()).path("personal").get(1).path("name").asText());}
 @Test void previewAndRealDocxPdfContainSceneDataWithoutMutation()throws Exception{String before=ApiJson.MAPPER.writeValueAsString(model.getProjects());long revision=runtime.revision();ObjectNode request=p().put("sceneId",scene.getId()).set("template",fields());JsonNode preview=call("tz.preview",request);assertTrue(preview.path("warnings").isEmpty());assertTrue(preview.toString().contains("Festival / Main"));assertTrue(preview.toString().contains("Screen Alpha"));assertTrue(preview.toString().contains("Hap Alpha"));
 JsonNode docx=call("export.tz",request.deepCopy().put("format","DOCX"));Path word=Path.of(docx.path("files").get(0).path("path").asText());try(var in=Files.newInputStream(word);var doc=new org.apache.poi.xwpf.usermodel.XWPFDocument(in)){assertTrue(doc.getParagraphs().stream().anyMatch(p->p.getText().contains("Hap Alpha")));assertFalse(doc.getAllPictures().isEmpty());assertTrue(doc.getTables().stream().anyMatch(t->t.getText().contains("Screen Alpha")));}
 JsonNode pdf=call("export.tz",request.deepCopy().put("format","PDF"));try(var doc=org.apache.pdfbox.Loader.loadPDF(Path.of(pdf.path("files").get(0).path("path").asText()).toFile())){String text=new org.apache.pdfbox.text.PDFTextStripper().getText(doc);assertTrue(text.contains("Hap Alpha"));assertTrue(text.contains("Screen Alpha"));assertTrue(doc.getNumberOfPages()>0);}
 assertEquals(before,ApiJson.MAPPER.writeValueAsString(model.getProjects()));assertEquals(revision,runtime.revision());assertSame(scene,model.getCurrentScene());assertFalse(Files.exists(dir.resolve("tz-templates.json")));}
 @Test void missing3dIsExplicitAndCorruptTemplateFileIsNeverOverwritten()throws Exception{ObjectNode request=p().put("sceneId",scene.getId());assertFalse(call("tz.preview",request).path("warnings").isEmpty());assertEquals("tz_incomplete",assertThrows(ApiException.class,()->call("export.tz",request)).code());assertFalse(call("export.tz",request.put("allowWarnings",true)).path("warnings").isEmpty());
 Files.writeString(dir.resolve("tz-templates.json"),"broken library");assertEquals("tz_library_invalid",assertThrows(ApiException.class,()->call("tz.templates.get",p())).code());assertEquals("broken library",Files.readString(dir.resolve("tz-templates.json")));}
 @Test void sharedTemplatesAreCopiedAndUnknownFieldsRejected()throws Exception{TzTemplate shared=TzTemplate.defaultTemplate();shared.setName("Team template");runtime.onModelThread(()->{model.getWorkspace().getLibrary().getSharedTzTemplates().add(shared);return null;});
 assertEquals(403,assertThrows(ApiException.class,()->call("tz.template.update",p().put("templateId",shared.getId()).put("expectedHash",hash()).set("fields",p().put("name","Wrong")))).status());
 assertEquals(400,assertThrows(ApiException.class,()->call("tz.template.create",p().put("expectedHash",hash()).set("fields",p().put("unknown",true)))).status());
 assertEquals(400,assertThrows(ApiException.class,()->call("tz.template.create",p().put("expectedHash",hash()).set("fields",p().put("accentColor","invalid")))).status());
 JsonNode copied=call("tz.template.duplicate",p().put("templateId",shared.getId()).put("expectedHash",hash()).put("name","Personal copy"));assertEquals("Team template",shared.getName());assertEquals("Personal copy",copied.path("personal").get(1).path("name").asText());}

 @Test void panoramicCanvasPlanAllocatesOnlyBoundedImage(){
  ContentCanvas canvas=new ContentCanvas();canvas.setName("Panorama");canvas.setWidthPx(1000000);canvas.setHeightPx(1);scene.getCanvases().add(canvas);
  var settings=new com.vjstb.ledscheme.settings.SettingsManager(new com.vjstb.ledscheme.settings.SettingsStore(dir.resolve("settings.json").toFile()));
  var image=new com.vjstb.ledscheme.service.tz.SceneTzDataSource(model,scene,settings).canvasPlan(600);
  assertNotNull(image);assertTrue(image.getWidth()<=600);assertTrue(image.getHeight()<=600);assertTrue(image.getWidth()>0&&image.getHeight()>0);
 }
}
