package com.vjstb.ledscheme.api;

import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import javax.imageio.ImageIO;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End-to-end operation results: decode actual PNGs, open XLSX, parse XML/SCR and inspect AE asset references.
 * Everything uses synthetic data in a temporary folder; no windows or external programs are started. */
class ApiRenderExportTest {
    @TempDir Path dir;
    AppModel model;
    ApiRuntime runtime;
    Screen screen;
    Scene scene;
    ContentCanvas canvas;
    String sheetId;
    final ApiCaller reader = new ApiCaller("reader", "r", EnumSet.of(ApiScope.READ));
    final ApiCaller exporter = new ApiCaller("exporter", "e", EnumSet.allOf(ApiScope.class));

    @BeforeEach void setUp() throws Exception {
        model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        model.selectProject(model.addProject("P"));
        model.selectScene(model.addScene("S"));
        scene = model.getCurrentScene();
        CabinetType type = new CabinetType();
        type.setName("Synthetic 500");
        type.setWidthMm(500); type.setHeightMm(500);
        type.setResolutionWidth(128); type.setResolutionHeight(128);
        type.setPowerConsumptionW(150);
        model.addCabinetType(type);
        screen = model.addScreen("Main", type.getId(), 2, 3, 0, 0);
        model.selectScreen(screen);
        canvas = model.addCanvas("Canvas", 800, 600);
        model.addSchemaNode(SchemaMode.POWER, SchemaNodeType.SOURCE, "Feed", 70, 70, null);
        sheetId = model.currentSchemaSheet(SchemaMode.POWER).getId();
        ApiSettings settings = new ApiSettings(dir.resolve("api/config.json").toFile());
        settings.setExportDirectory(dir.resolve("exports"));
        runtime = new ApiRuntime(model, ExternalApi.defaultRegistry(), settings);
        call("canvas.place", params("sceneId", scene.getId(), "canvasId", canvas.getId(), "screenId", screen.getId(), "x", 10, "y", 20));
    }

    private ObjectNode params(Object... kv) {
        ObjectNode p = ApiJson.MAPPER.createObjectNode();
        for (int i = 0; i < kv.length; i += 2) p.set((String) kv[i], ApiJson.MAPPER.valueToTree(kv[i + 1]));
        return p;
    }
    private Object call(String op, JsonNode p) { return runtime.invoke(exporter, op, p, null).result(); }
    private ObjectNode canvasParams() { return params("sceneId", scene.getId(), "canvasId", canvas.getId()); }
    private ApiExports.Manifest export(String op, JsonNode p) { return (ApiExports.Manifest) call(op, p); }

    @Test void previewsAreBoundedPngsAndLeaveSelectionHistoryRevisionAndFilesUntouched() throws Exception {
        long revision = runtime.revision();
        List<String> undo = model.undoLabels();
        byte[] workspace = Files.readAllBytes(dir.resolve("workspace.json"));
        for (String mode : List.of("mask", "power", "signal")) {
            ApiImage image = (ApiImage) runtime.invoke(reader, "screen.render",
                    params("screenId", screen.getId(), "mode", mode, "maxWidth", 320, "maxHeight", 240), null).result();
            var decoded = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(image.data())));
            assertNotNull(decoded);
            assertEquals(image.width(), decoded.getWidth());
            assertTrue(image.width() <= 320 && image.height() <= 240);
        }
        ApiImage canvasImage = (ApiImage) call("canvas.render", canvasParams());
        assertEquals(800, canvasImage.sourceWidth());
        assertEquals(600, canvasImage.sourceHeight());
        ApiImage schema = (ApiImage) call("schema.render", params("sceneId", scene.getId(), "sheetId", sheetId));
        assertFalse(schema.data().isEmpty());
        assertEquals(revision, runtime.revision());
        assertEquals(undo, model.undoLabels());
        assertSame(screen, model.getCurrentScreen());
        assertArrayEquals(workspace, Files.readAllBytes(dir.resolve("workspace.json")));
        assertFalse(Files.exists(dir.resolve("exports")));
    }

    @Test void projectionSurfacePreviewAndMaskUseItsResolutionAndRejectLedOnlyOutputs() throws Exception {
        var surface=ApiJson.MAPPER.valueToTree(call("surface.create",params("sceneId",scene.getId(),"name","Projection","resolutionWidth",320,"resolutionHeight",180,"heightMultiplier",1,"colorA",0x123456,"colorB",0xaabbcc)));
        String id=surface.path("id").asText();long revision=runtime.revision();var before=Files.readAllBytes(dir.resolve("workspace.json"));int undo=model.undoDepth();
        ApiImage preview=(ApiImage)runtime.invoke(reader,"screen.render",params("screenId",id,"maxWidth",160,"maxHeight",120),null).result();assertEquals(320,preview.sourceWidth());assertEquals(180,preview.sourceHeight());assertTrue(preview.width()<=160);assertNotNull(ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(preview.data()))));
        var manifest=export("export.mask.png",params("screenId",id));var png=ImageIO.read(Path.of(manifest.files().getFirst().path()).toFile());assertEquals(320,png.getWidth());assertEquals(180,png.getHeight());
        assertThrows(ApiException.class,()->call("screen.render",params("screenId",id,"mode","signal")));assertThrows(ApiException.class,()->call("export.novaLct",params("screenId",id,"allowUnwired",true,"allowExperimental",true)));
        assertEquals(revision,runtime.revision());assertEquals(undo,model.undoDepth());assertSame(screen,model.getCurrentScreen());assertArrayEquals(before,Files.readAllBytes(dir.resolve("workspace.json")));
    }

    @Test void mcpEmitsNativeImageWithoutDuplicatingBase64InText() throws Exception {
        JsonNode request = params("jsonrpc", "2.0", "id", 1, "method", "tools/call", "params",
                params("name", "screen_render", "arguments", params("screenId", screen.getId())));
        JsonNode result = new McpHandler(runtime).handle(request, reader).path("result");
        assertFalse(result.path("isError").asBoolean());
        assertEquals("image", result.path("content").get(0).path("type").asText());
        String data = result.path("content").get(0).path("data").asText();
        assertNotNull(ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(data))));
        assertFalse(result.path("content").get(1).path("text").asText().contains(data));
        assertFalse(result.path("structuredContent").path("result").has("data"));
    }

    @Test void exportsRealMaskWorkbookAndSchemaIntoNewAllowedFolders() throws Exception {
        var mask = export("export.mask.png", params("screenId", screen.getId()));
        var image = ImageIO.read(Path.of(mask.files().getFirst().path()).toFile());
        assertEquals(384, image.getWidth()); assertEquals(256, image.getHeight());
        var spec = export("export.spec.xlsx", params("sceneId", scene.getId()));
        try (var book = WorkbookFactory.create(Path.of(spec.files().getFirst().path()).toFile())) {
            assertNotNull(book.getSheet("Общий список"));
            assertEquals(6, book.getSheet("Кабинеты").getRow(1).getCell(1).getNumericCellValue());
        }
        var schema = export("export.schema.png", params("sceneId", scene.getId(), "sheetId", sheetId));
        assertNotNull(ImageIO.read(Path.of(schema.files().getFirst().path()).toFile()));
        var again = export("export.mask.png", params("screenId", screen.getId()));
        assertNotEquals(mask.directory(), again.directory());
        for (var manifest : List.of(mask, spec, schema, again)) for (var file : manifest.files()) {
            // Windows can return the long name for a root supplied through its 8.3 alias.
            // Resolve BOTH existing paths, retaining the real export-root containment check.
            Path actual = Path.of(file.path()).toRealPath();
            assertTrue(actual.startsWith(dir.resolve("exports").toRealPath()));
            assertTrue(Files.isSameFile(actual, Path.of(manifest.directory()).resolve(file.name())));
            assertEquals(Files.size(Path.of(file.path())), file.bytes());
            assertEquals(64, file.sha256().length());
        }
    }

    @Test void exportsCompleteAeResolumeAndNovaLctPackages() throws Exception {
        var ae = export("export.afterEffects", canvasParams());
        assertEquals(4, ae.files().size(), "screen mask + gap mask + overlay + JSX");
        String jsx = Files.readString(Path.of(ae.directory()).resolve("composition.jsx"));
        for (var file : ae.files()) if (file.name().endsWith(".png")) {
            assertTrue(jsx.contains(file.name()));
            assertNotNull(ImageIO.read(Path.of(file.path()).toFile()));
        }
        var resolume = export("export.resolume", canvasParams());
        var xml = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(Path.of(resolume.directory()).resolve("resolume.xml").toFile());
        assertNotNull(xml.getDocumentElement());
        var scr = export("export.novaLct", params("screenId", screen.getId(), "allowUnwired", true));
        assertFalse(scr.warnings().isEmpty());
        assertFalse(NovaLctScrParser.parse(Files.readAllBytes(Path.of(scr.files().getFirst().path()))).screens().isEmpty());
    }

    @Test void exportScopePathsAndCropAreEnforcedBeforeWritingFiles() throws Exception {
        assertEquals(403, assertThrows(ApiException.class, () -> runtime.invoke(reader, "export.mask.png",
                params("screenId", screen.getId()), null)).status());
        assertEquals(400, assertThrows(ApiException.class, () -> call("export.mask.png",
                params("screenId", screen.getId(), "path", "../../outside.png"))).status());
        for (String name : List.of("../outside.png", "C:\\outside.png", "mask.png:ads", "CON", "a/b.png")) {
            assertThrows(ApiException.class, () -> ApiExports.file(dir, name));
        }
        call("canvas.place", canvasParams().put("screenId", screen.getId()).put("x", -10).put("y", -20));
        assertEquals("canvas_overflow", assertThrows(ApiException.class, () -> call("export.mask.png", canvasParams())).code());
        assertFalse(Files.exists(dir.resolve("exports")));
        var allowed = export("export.mask.png", canvasParams().put("allowCrop", true));
        assertFalse(allowed.warnings().isEmpty());
    }

    @Test void failedExportRemovesItsPartialFilesAndSnapshotCannotWriteWorkspace() throws Exception {
        assertThrows(Exception.class, () -> ApiExports.write(dir.resolve("exports"), List.of(), job -> {
            Files.writeString(ApiExports.file(job, "partial.txt"), "incomplete");
            throw new java.io.IOException("test failure");
        }));
        try (var entries = Files.list(dir.resolve("exports"))) { assertEquals(0, entries.count()); }
        AppModel snapshot = model.snapshotForScene(scene);
        assertThrows(IllegalStateException.class, () -> snapshot.addCanvas("Must not save", 100, 100));
        assertEquals(1, scene.getCanvases().size());
    }
}
