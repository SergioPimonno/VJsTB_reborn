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
class ProjectFileApiTest {
 @TempDir Path dir; AppModel model; ApiRuntime runtime; Project original; Scene selected;
 ApiCaller writer=new ApiCaller("project-files","test",EnumSet.allOf(ApiScope.class));
 @BeforeEach void setup(){model=new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));ApiSettings settings=new ApiSettings(dir.resolve("api/config.json").toFile());settings.setExportDirectory(dir.resolve("exports"));runtime=new ApiRuntime(model,ExternalApi.defaultRegistry(),settings);
 runtime.onModelThread(()->{original=model.addProject("Portable");model.selectProject(original);selected=model.addScene("Main");model.selectScene(selected);CabinetType t=new CabinetType();t.setName("Cabinet");model.addCabinetType(t);model.addScreen("Screen",t.getId(),2,3,100,200);return null;});}
 ObjectNode p(){return ApiJson.MAPPER.createObjectNode();} JsonNode call(String op,JsonNode p){return ApiJson.MAPPER.valueToTree(runtime.invoke(writer,op,p,runtime.revision()).result());}
 String export(){return call("export.project.json",p().put("projectId",original.getId())).path("files").get(0).path("path").asText();}
 @Test void fileRoundTripIsIndependentAndRetainsSelection() throws Exception {String file=export();byte[] bytes=Files.readAllBytes(Path.of(file));JsonNode check=call("project.import.preview",p().put("path",file));assertEquals(1,check.path("screenCount").asInt());int depth=model.undoDepth();
 JsonNode imported=call("project.import",p().put("path",file).put("sha256",check.path("sha256").asText()).put("name","Independent"));Project copy=model.getProjects().stream().filter(x->x.getId().equals(imported.path("id").asText())).findFirst().orElseThrow();
 assertNotEquals(original.getId(),copy.getId());assertNotEquals(selected.getId(),copy.getScenes().get(0).getId());assertNotEquals(selected.getScreens().get(0).getId(),copy.getScenes().get(0).getScreens().get(0).getId());assertEquals(selected.getScreens().get(0).getCabinetTypeId(),copy.getScenes().get(0).getScreens().get(0).getCabinetTypeId());assertSame(selected,model.getCurrentScene());assertEquals(depth,model.undoDepth());assertArrayEquals(bytes,Files.readAllBytes(Path.of(file)));}
 @Test void changedOrUnrelatedFilesAndReaderCannotImport() throws Exception {String file=export();String hash=call("project.import.preview",p().put("path",file)).path("sha256").asText();Files.writeString(Path.of(file),Files.readString(Path.of(file))+" ");long revision=runtime.revision();
 assertEquals("import_file_changed",assertThrows(ApiException.class,()->call("project.import",p().put("path",file).put("sha256",hash))).code());assertEquals(1,model.getProjects().size());assertEquals(revision,runtime.revision());
 Path unrelated=dir.resolve("unrelated.json");Files.writeString(unrelated,"{\"name\":\"not a project\"}");assertEquals(400,assertThrows(ApiException.class,()->call("project.import.preview",p().put("path",unrelated.toString()))).status());
 ApiCaller reader=new ApiCaller("reader","reader",EnumSet.of(ApiScope.READ));assertEquals(403,assertThrows(ApiException.class,()->runtime.invoke(reader,"project.import",p().put("path",file).put("sha256",hash),revision)).status());}
 @Test void archiveIsWrittenBeforeRemovalAndRestorationDetectsCollision() throws Exception {assertEquals("selection_change",assertThrows(ApiException.class,()->call("project.archive",p().put("projectId",original.getId()))).code());assertEquals(1,model.getProjects().size());
 JsonNode archived=call("project.archive",p().put("projectId",original.getId()).put("allowDeselect",true));String file=archived.path("archive").path("files").get(0).path("path").asText();assertTrue(Files.isRegularFile(Path.of(file)));assertTrue(model.getProjects().isEmpty());assertNull(model.getCurrentScene());
 JsonNode check=call("project.import.preview",p().put("path",file));ObjectNode restore=p().put("path",file).put("sha256",check.path("sha256").asText());assertEquals(original.getId(),call("project.archive.restore",restore).path("id").asText());assertEquals(selected.getId(),model.getProjects().get(0).getScenes().get(0).getId());assertNull(model.getCurrentScene());assertTrue(Files.exists(Path.of(file)));
 assertEquals("archive_id_conflict",assertThrows(ApiException.class,()->call("project.archive.restore",restore)).code());assertEquals(1,model.getProjects().size());}
 @Test void failedArchiveWriteKeepsProject() throws Exception {Path blocked=dir.resolve("blocked");Files.writeString(blocked,"file");runtime.settings().setExportDirectory(blocked);assertThrows(ApiException.class,()->call("project.archive",p().put("projectId",original.getId()).put("allowDeselect",true)));assertSame(original,model.getCurrentProject());assertSame(selected,model.getCurrentScene());assertEquals(1,model.getProjects().size());}
}
