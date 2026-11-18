package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.ui.Palette;
import java.io.ByteArrayInputStream;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class RiggingRenderApiTest {
    @TempDir Path dir;
    AppModel model;
    ApiRuntime runtime;
    Screen screen;
    final ApiCaller reader = new ApiCaller("reader", "reader", EnumSet.of(ApiScope.READ));
    final ApiCaller exporter = new ApiCaller("exporter", "exporter", EnumSet.of(ApiScope.READ, ApiScope.EXPORT));

    @BeforeEach void setup() {
        model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        ApiSettings settings = new ApiSettings(dir.resolve("api.json").toFile());
        settings.setExportDirectory(dir.resolve("exports"));
        runtime = new ApiRuntime(model, ExternalApi.defaultRegistry(), settings);
        runtime.onModelThread(() -> {
            model.selectProject(model.addProject("Synthetic rigging"));
            model.selectScene(model.addScene("Rigging"));
            CabinetType type = new CabinetType(); type.setName("Tile"); type.setWeightKg(10.0);
            model.addCabinetType(type);
            screen = model.addScreen("Wall", type.getId(), 3, 8, 0, 0);
            screen.setRiggingPointsCount(2); screen.setRiggingHoistCapacityKg(1.0);
            model.selectScene(model.addScene("Engineer selection"));
            return null;
        });
    }
    ObjectNode params() { return ApiJson.MAPPER.createObjectNode().put("screenId", screen.getId()); }

    @Test void nativeBoundedImageAndMcpPreserveSelectionHistoryAndTheme() throws Exception {
        String before = ApiJson.MAPPER.writeValueAsString(model.getWorkspace());
        Object selection = model.getCurrentScene(); int undo = model.undoDepth(); long revision = runtime.revision();
        var bg = Palette.BG; var text = Palette.TEXT; int windows = java.awt.Window.getWindows().length;
        ApiImage image = (ApiImage) runtime.invoke(reader, "screen.rigging.render",
                params().put("maxWidth", 160).put("maxHeight", 120), null).result();
        assertTrue(image.width() <= 160 && image.height() <= 120);
        assertTrue(image.sourceWidth() > image.width());
        var pixels = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(image.data())));
        Set<Integer> colors = new HashSet<>();
        for (int y = 0; y < pixels.getHeight(); y += 2) for (int x = 0; x < pixels.getWidth(); x += 2) colors.add(pixels.getRGB(x,y));
        assertTrue(colors.size() > 4);
        ObjectNode request = ApiJson.MAPPER.createObjectNode().put("jsonrpc", "2.0").put("id", 1).put("method", "tools/call");
        request.putObject("params").put("name", "screen_rigging_render").set("arguments", params());
        JsonNode response = new McpHandler(runtime).handle(request, reader);
        assertEquals("image", response.path("result").path("content").get(0).path("type").asText());
        assertEquals(before, ApiJson.MAPPER.writeValueAsString(model.getWorkspace()));
        assertSame(selection, model.getCurrentScene()); assertEquals(undo, model.undoDepth()); assertEquals(revision, runtime.revision());
        assertEquals(bg, Palette.BG); assertEquals(text, Palette.TEXT); assertEquals(windows, java.awt.Window.getWindows().length);
    }

    @Test void warningsRequireAcknowledgmentBeforeFilesAndAllFourFormatsAreReal() throws Exception {
        ApiException denied = assertThrows(ApiException.class, () -> runtime.invoke(reader, "export.rigging", params(), null));
        assertEquals(403, denied.status());
        ApiException warning = assertThrows(ApiException.class, () -> runtime.invoke(exporter, "export.rigging", params(), null));
        assertEquals("rigging_warnings", warning.code()); assertTrue(warning.getMessage().contains("грузоподъёмность"));
        if (Files.exists(dir.resolve("exports"))) try (var paths = Files.list(dir.resolve("exports"))) { assertEquals(0, paths.count()); }
        for (String format : List.of("PNG", "JPG", "WEBP", "PDF")) {
            JsonNode result = ApiJson.MAPPER.valueToTree(runtime.invoke(exporter, "export.rigging",
                    params().put("format", format).put("allowWarnings", true).put("maxWidth", 640).put("maxHeight", 480), null).result());
            assertFalse(result.path("warnings").isEmpty());
            JsonNode entry = result.path("files").get(0); Path path = Path.of(entry.path("path").asText());
            assertEquals(entry.path("sha256").asText(), HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
            if (format.equals("PDF")) try (var pdf = org.apache.pdfbox.Loader.loadPDF(path.toFile())) {
                assertEquals(1, pdf.getNumberOfPages()); assertTrue(pdf.getPage(0).getResources().getXObjectNames().iterator().hasNext());
            } else { var image = ImageIO.read(path.toFile()); assertNotNull(image); assertTrue(image.getWidth() <= 640 && image.getHeight() <= 480); }
        }
    }

    @Test void hugeSparseGeometryUsesOnlyFinalBufferAndBadInputsDoNotWrite() {
        runtime.onModelThread(() -> { screen.setCols(100_000); screen.setRows(100_000); return null; });
        ApiImage image = (ApiImage) runtime.invoke(reader, "screen.rigging.render", params().put("maxWidth", 320).put("maxHeight", 240), null).result();
        assertTrue(image.sourceWidth() >= 2_200_000 && image.sourceHeight() >= 2_200_000);
        assertTrue(image.width() <= 320 && image.height() <= 240);
        assertEquals(400, assertThrows(ApiException.class, () -> runtime.invoke(reader, "screen.rigging.render", params().put("maxWidth", 9000), null)).status());
        assertEquals(404, assertThrows(ApiException.class, () -> runtime.invoke(reader, "screen.rigging.render", params().put("screenId", "missing"), null)).status());
        runtime.onModelThread(() -> { screen.setCabinetTypeId("missing"); return null; });
        assertEquals("cabinet_type_missing", assertThrows(ApiException.class, () -> runtime.invoke(reader, "screen.rigging.render", params(), null)).code());
    }
}
