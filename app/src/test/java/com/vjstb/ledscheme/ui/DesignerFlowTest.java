package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.api.ApiJson;
import com.vjstb.ledscheme.api.ApiSettings;
import com.vjstb.ledscheme.api.DesignerSessions;
import com.vjstb.ledscheme.api.ExternalApi;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

/**
 * The browser designer end to end on a real local port: the application opens a session, the page's calls start a
 * network, edit it, draw it and save it, and the icon files it needs are served. This is what the page does, without a
 * browser: every call carries the secret and the page's own origin.
 */
@ResourceLock(Resources.SYSTEM_PROPERTIES)
class DesignerFlowTest {
    @TempDir Path dir;
    private String previousData;
    private ExternalApi api;
    private String token;
    private int port;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach void setUp() throws Exception {
        previousData = System.setProperty("ave.data", dir.toString());
        ThemeStudioApi.attach(null, null);
        api = new ExternalApi(new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json"))),
                new ApiSettings(new File(dir.toFile(), "api/config.json")), true);
        assertTrue(api.start(0), String.valueOf(api.lastError()));
        port = api.port();
        String url = api.openDesigner();
        token = url.substring(url.indexOf("#t=") + 3);
    }

    @AfterEach void tearDown() {
        api.stop();
        ThemeStudioApi.attach(null, null);
        if (previousData == null) System.clearProperty("ave.data"); else System.setProperty("ave.data", previousData);
    }

    private JsonNode call(String op, String params) throws Exception {
        var r = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/designer/api/" + op))
                .header("X-Designer-Token", token).header("Origin", "http://127.0.0.1:" + port)
                .POST(HttpRequest.BodyPublishers.ofString("{\"params\":" + params + "}")).build(), HttpResponse.BodyHandlers.ofString());
        JsonNode body = ApiJson.MAPPER.readTree(r.body());
        assertTrue(body.path("ok").asBoolean(), op + ": " + r.body());
        return body.path("result");
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test void thePageCanBuildDrawAndSaveANetwork() throws Exception {
        JsonNode started = call("theme.net.start", "{\"template\":\"classic\"}");
        assertEquals("column", started.at("/root/type").asText());
        JsonNode catalog = call("theme.catalog", "{\"sections\":[\"net\"]}").path("net");
        assertTrue(catalog.path("types").has("button") && catalog.path("slots").size() > 5);

        JsonNode afterAdd = call("theme.net.edit", "{\"action\":\"add\",\"type\":\"text\"}");
        assertEquals(1, afterAdd.path("selection").size());
        JsonNode shot = call("theme.net.preview", "{\"width\":900,\"height\":560,\"stage\":\"power\"}");
        assertEquals(900, shot.path("width").asInt());
        assertTrue(shot.path("boxes").size() > 10);
        assertTrue(shot.path("data").asText().length() > 1000, "a picture came back");

        // saved to the library from the draft, with the network in it
        JsonNode saved = call("theme.draft.save", "{}");
        assertFalse(saved.path("id").asText().isBlank());
        assertTrue(com.vjstb.ledscheme.theme.ThemeLibrary.load(saved.path("id").asText()).net() != null);
    }

    @Test void theIconFilesAreServedAndListed() throws Exception {
        var index = get("/designer/icons/index.json");
        assertEquals(200, index.statusCode());
        JsonNode names = ApiJson.MAPPER.readTree(index.body());
        assertTrue(names.isArray() && names.size() > 1500, "the whole Lucide set is bundled: " + names.size());
        // every name in the index has its file (checked on a sample here; the whole set is checked on disk below)
        int[] sampled = {0};
        for (JsonNode n : names) {
            if (sampled[0]++ % 50 != 0) continue;
            var svg = get("/designer/icons/" + n.asText() + ".svg");
            assertEquals(200, svg.statusCode(), n.asText());
            assertTrue(svg.headers().firstValue("Content-Type").orElse("").startsWith("image/svg+xml"));
            assertTrue(svg.body().contains("<svg"));
        }
        // the catalog says a button icon is any name of the set; the page offers exactly the indexed names
        assertEquals("icon", call("theme.catalog", "{\"sections\":[\"net\"]}").at("/net/types/button/params/icon/kind").asText());
    }

    @Test void theIconIndexMatchesTheFilesOnDisk() throws Exception {
        Path folder = Path.of(DesignerFlowTest.class.getResource("/icons/lucide/index.json").toURI()).getParent();
        var files = new java.util.TreeSet<String>();
        try (var s = java.nio.file.Files.list(folder)) {
            s.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".svg")).forEach(n -> files.add(n.substring(0, n.length() - 4)));
        }
        var indexed = new java.util.TreeSet<String>();
        ApiJson.MAPPER.readTree(java.nio.file.Files.readString(folder.resolve("index.json"))).forEach(n -> indexed.add(n.asText()));
        assertEquals(files, indexed, "run the icon indexer after adding a file");
    }

    @Test void thePageCanCheckThatTheInterfaceStillDoesEverything() throws Exception {
        call("theme.net.start", "{\"template\":\"classic\"}");
        JsonNode quick = call("theme.net.verify", "{}");
        assertEquals(0, quick.at("/coverage/counts/missing").asInt());
        assertEquals(0, quick.path("issues").size(), quick.path("issues").toString());

        JsonNode full = call("theme.net.verify", "{\"part\":\"run\"}");
        for (JsonNode sc : full.path("scenarios")) {
            assertTrue(sc.path("status").asText().equals("ok") || sc.path("status").asText().equals("skip"), sc.toString());
        }
        assertEquals(4, full.path("perf").size());
        for (JsonNode row : full.path("perf")) assertTrue(row.path("ok").asBoolean(), row.toString());

        // take a stage panel out: the check says which function a person lost
        JsonNode net = call("theme.net.get", "{}");
        int content = -1;
        for (int i = 0; i < net.at("/root/children").size(); i++) if ("content".equals(net.at("/root/children/" + i + "/id").asText())) content = i;
        int power = -1;
        for (int i = 0; i < net.at("/root/children/" + content + "/children").size(); i++) {
            if ("power".equals(net.at("/root/children/" + content + "/children/" + i + "/id").asText())) power = i;
        }
        call("theme.net.edit", "{\"action\":\"remove\",\"path\":[" + content + "," + power + "]}");
        JsonNode lost = call("theme.net.verify", "{}");
        assertEquals(1, lost.at("/coverage/counts/missing").asInt());
        boolean named = false;
        for (JsonNode f : lost.at("/coverage/items")) if ("stage.power".equals(f.path("id").asText())) named = "missing".equals(f.path("state").asText());
        assertTrue(named, "the lost stage is named");
    }

    @Test void everyBundledIconIsAPlainDrawingWithItsLicense() throws Exception {
        Path folder = Path.of(DesignerFlowTest.class.getResource("/icons/lucide/index.json").toURI()).getParent();
        assertTrue(java.nio.file.Files.readString(folder.resolve("LICENSE.txt")).startsWith("ISC License"), "the licence ships with the icons");
        JsonNode tags = ApiJson.MAPPER.readTree(java.nio.file.Files.readString(folder.resolve("tags.json")));
        var bad = new java.util.ArrayList<String>();
        try (var s = java.nio.file.Files.list(folder)) {
            for (Path p : (Iterable<Path>) s.filter(q -> q.toString().endsWith(".svg"))::iterator) {
                String text = java.nio.file.Files.readString(p);
                String name = p.getFileName().toString();
                // a picture only: no scripts, event handlers, embedded documents, external references or styles
                if (!text.contains("<svg") || text.length() > 6000
                        || java.util.regex.Pattern.compile("<script|javascript:|[\\s]on[a-z]+[\\s]*=|<foreignObject|<iframe|<image|<use|<!ENTITY|<style|href[\\s]*=",
                                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(text).find()) bad.add(name);
            }
        }
        assertTrue(bad.isEmpty(), "not plain drawings: " + bad);
        assertTrue(tags.has("arrow-left") && tags.size() > 1500, "search tags are bundled");
    }

    @Test void aButtonIconIsAnyKebabCaseName() throws Exception {
        call("theme.net.start", "{\"template\":\"blank\"}");
        call("theme.net.edit", "{\"action\":\"add\",\"type\":\"button\"}");
        var ok = call("theme.net.edit", "{\"action\":\"set\",\"kind\":\"param\",\"name\":\"icon\",\"value\":\"arrow-left\"}");
        assertTrue(ok.path("problem").isNull());
        var bad = call("theme.net.edit", "{\"action\":\"set\",\"kind\":\"param\",\"name\":\"icon\",\"value\":\"../x\"}");
        assertFalse(bad.path("problem").isNull(), "a path is not an icon name");
    }

    @Test void theSessionOnlyReachesWhatTheDesignerNeeds() throws Exception {
        assertTrue(DesignerSessions.ALLOWED.contains("theme.net.edit"));
        assertFalse(DesignerSessions.ALLOWED.contains("model.undo"));
    }
}
