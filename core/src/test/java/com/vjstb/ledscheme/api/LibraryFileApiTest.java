package com.vjstb.ledscheme.api;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.LibraryXlsx;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
class LibraryFileApiTest {
 @TempDir Path dir;AppModel model;ApiRuntime runtime;Scene scene;
 ApiCaller writer=new ApiCaller("library-import","test",EnumSet.allOf(ApiScope.class));
 @BeforeEach void setup(){model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));ApiSettings settings=new ApiSettings(dir.resolve("api/config.json").toFile());settings.setExportDirectory(dir.resolve("exports"));runtime=new ApiRuntime(model,ExternalApi.defaultRegistry(),settings);runtime.onModelThread(()->{model.selectProject(model.addProject("P"));scene=model.addScene("S");model.selectScene(scene);return null;});}
 ObjectNode p(){return ApiJson.MAPPER.createObjectNode();}JsonNode call(String op,JsonNode p){return ApiJson.MAPPER.valueToTree(runtime.invoke(writer,op,p,runtime.revision()).result());}
 ObjectNode source(String content)throws Exception{Path f=dir.resolve("incoming.json");Files.writeString(f,content);return p().put("path",f.toString());}
 JsonNode apply(ObjectNode p){String hash=call("library.import.preview",p).path("sha256").asText();return call("library.import",p.deepCopy().put("sha256",hash));}
 @Test void nativeJsonRoundTripAndAtomicFailurePreserveWorkspace()throws Exception{
 ObjectNode input=source("""
 {"kind":"CABINET","items":[{"id":"external-id","name":"Imported A","widthMm":600,"heightMm":500,"resolutionWidth":192,"resolutionHeight":160}]}
 """);String before=ApiJson.MAPPER.writeValueAsString(model.getProjects());long rev=runtime.revision();JsonNode preview=call("library.import.preview",input);assertEquals(1,preview.path("changes").size());assertTrue(model.getCabinetTypes().isEmpty());assertEquals(rev,runtime.revision());
 apply(input);assertEquals(600,model.getCabinetTypes().get(0).getWidthMm());assertNotEquals("external-id",model.getCabinetTypes().get(0).getId());assertSame(scene,model.getCurrentScene());assertEquals(before,ApiJson.MAPPER.writeValueAsString(model.getProjects()));
 JsonNode manifest=call("export.library.json",p().put("category","cabinets"));JsonNode file=ApiJson.MAPPER.readTree(Path.of(manifest.path("files").get(0).path("path").asText()).toFile());assertEquals("CABINET",file.path("kind").asText());assertEquals("Imported A",file.path("items").get(0).path("name").asText());
 String libBefore=ApiJson.MAPPER.writeValueAsString(model.getWorkspace().getLibrary());byte[] disk=Files.readAllBytes(dir.resolve("library.json"));ObjectNode invalid=source("""
 {"kind":"CABINET","items":[{"name":"Valid first"},{"name":"Invalid last","widthMm":-10}]}
 """);assertEquals(400,assertThrows(ApiException.class,()->call("library.import.preview",invalid)).status());assertEquals(libBefore,ApiJson.MAPPER.writeValueAsString(model.getWorkspace().getLibrary()));assertArrayEquals(disk,Files.readAllBytes(dir.resolve("library.json")));
 }
 @Test void spreadsheetUsesNativeBlankCellMergeAndExplicitUpdate()throws Exception{
 Path template=dir.resolve("template.xlsx");LibraryXlsx.writeTemplate(template.toFile());Path filled=dir.resolve("filled.xlsx");try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook(template.toFile())){var sheet=book.getSheet(LibraryXlsx.SHEET_CABINETS);var row=sheet.createRow(sheet.getLastRowNum()+1);Object[] values={"Excel cabinet","Rental",500,500,90,192,192,175,9.5,"TRUEcon",1,2};for(int i=0;i<values.length;i++){var cell=row.createCell(i);if(values[i] instanceof Number n)cell.setCellValue(n.doubleValue());else cell.setCellValue(values[i].toString());}try(var out=Files.newOutputStream(filled)){book.write(out);}}
 JsonNode result=apply(p().put("path",filled.toString()));assertEquals(1,result.path("changes").size());assertEquals("Excel cabinet",model.getCabinetTypes().get(0).getName());assertEquals(192,model.getCabinetTypes().get(0).getResolutionWidth());
 JsonNode exported=call("export.library.xlsxTemplate",p());assertTrue(Files.size(Path.of(exported.path("files").get(0).path("path").asText()))>1000);
 ObjectNode edit=source("""
 {"kind":"CABINET","items":[{"name":"Excel cabinet","widthMm":800}]}
 """);assertFalse(call("library.import.preview",edit).path("warnings").isEmpty());assertEquals(500,model.getCabinetTypes().get(0).getWidthMm());apply(edit.put("updateExisting",true));assertEquals(800,model.getCabinetTypes().get(0).getWidthMm());assertEquals(192,model.getCabinetTypes().get(0).getResolutionWidth());
 }
 @Test void sharedAndDestructiveFlagChangesAreExplicitAndHashesPreventRace()throws Exception{
 CabinetType shared=new CabinetType();shared.setName("Shared");runtime.onModelThread(()->{model.getWorkspace().getSharedCabinetTypes().add(shared);return null;});ObjectNode input=source("""
 {"kind":"CABINET","items":[{"name":"Shared","widthMm":900}]}
 """).put("updateExisting",true);JsonNode preview=call("library.import.preview",input);assertFalse(preview.path("warnings").isEmpty());assertEquals("library_import_warnings",assertThrows(ApiException.class,()->call("library.import",input.deepCopy().put("sha256",preview.path("sha256").asText()))).code());assertEquals(500,shared.getWidthMm());
 Files.writeString(Path.of(input.path("path").asText()),Files.readString(Path.of(input.path("path").asText()))+" ");assertEquals("import_file_changed",assertThrows(ApiException.class,()->call("library.import",input.deepCopy().put("sha256",preview.path("sha256").asText()).put("allowWarnings",true))).code());
 CabinetType personal=new CabinetType();personal.setName("Module");personal.setReceiverCardSeparate(true);runtime.onModelThread(()->model.addCabinetType(personal));ObjectNode destructive=source("""
 {"kind":"CABINET","items":[{"name":"Module","receiverCardSeparate":false}]}
 """).put("updateExisting",true);assertEquals("individual_update_required",assertThrows(ApiException.class,()->call("library.import.preview",destructive)).code());assertTrue(personal.isReceiverCardSeparate());
 }

 @Test void legacyControllerBundleConvertsWithPhysicalDataAndIndependentCards()throws Exception{
 ObjectNode input=source("""
 {"controllerTypes":[{"id":"legacy-id","name":"Old controller","vendor":"Vendor","portCount":8,
 "portBandwidthMbps":2500,"inputPortCount":2,"loopPort":true,"company":"Rental",
 "physical":{"widthMm":482,"heightMm":88,"depthMm":400},
 "cards":[{"id":"legacy-card","name":"Ethernet","kind":"OUTPUT","ports":[{"id":"legacy-port","connectorType":"Ethernet","direction":"OUT","count":4}]}]}]}
 """);String projects=ApiJson.MAPPER.writeValueAsString(model.getProjects());long revision=runtime.revision();
 JsonNode preview=call("library.import.preview",input);assertEquals(1,preview.path("changes").size());assertTrue(preview.path("warnings").isEmpty());assertTrue(model.getEquipmentPresets().isEmpty());assertEquals(revision,runtime.revision());
 apply(input);EquipmentPreset preset=model.getEquipmentPresets().get(0);assertEquals(SchemaMode.SIGNAL,preset.getMode());assertEquals(SchemaNodeType.CONTROLLER,preset.getCategory());assertEquals("Vendor",preset.getVendor());assertEquals(2500,preset.getPortBandwidthMbps());assertEquals(2,preset.getInputPortCount());assertTrue(preset.isLoopPort());assertEquals("Rental",preset.getCompany());assertEquals(482,preset.getPhysical().getWidthMm());
 assertNotEquals("legacy-id",preset.getId());assertNotEquals("legacy-card",preset.getCards().get(0).getId());assertNotEquals("legacy-port",preset.getCards().get(0).getPorts().get(0).getId());assertEquals(4,preset.getCards().get(0).getPorts().get(0).getCount());
 assertEquals(projects,ApiJson.MAPPER.writeValueAsString(model.getProjects()));assertSame(scene,model.getCurrentScene());assertTrue(model.getWorkspace().getControllerTypes().isEmpty());
 ObjectNode legacyKind=source("{\"kind\":\"CONTROLLER\",\"items\":[{\"name\":\"Legacy flat\",\"portCount\":16}]}");apply(legacyKind);assertEquals(16,model.getEquipmentPresets().stream().filter(x->x.getName().equals("Legacy flat")).findFirst().orElseThrow().getPortCount());
 ObjectNode empty=source("null");assertEquals(400,assertThrows(ApiException.class,()->call("library.import.preview",empty)).status());
 }
}
