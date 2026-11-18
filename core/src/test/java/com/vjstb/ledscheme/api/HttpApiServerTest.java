package com.vjstb.ledscheme.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.EnumSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * HTTP-транспорт внешнего API на настоящем локальном порту: без токена — только health, с токеном — capabilities и
 * операции; браузерные запросы (с Origin) и чужой Host отклоняются — локальный порт не должен стать дверью для любой
 * открытой в браузере страницы (CSRF/DNS-rebinding).
 */
class HttpApiServerTest {

    @TempDir
    Path dir;

    private ExternalApi api;
    private String token;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void setUp() throws Exception {
        AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        ApiSettings settings = new ApiSettings(new File(dir.toFile(), "api/config.json"));
        token = settings.createToken("тест", EnumSet.of(ApiScope.READ)).token();
        api = new ExternalApi(model, settings, true);
        assertTrue(api.start(0), String.valueOf(api.lastError()));
    }

    @AfterEach
    void tearDown() {
        api.stop();
    }

    private HttpResponse<String> get(String path, String bearer) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(api.baseUrl() + path)).GET();
        if (bearer != null) {
            b.header("Authorization", "Bearer " + bearer);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String body, String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(api.baseUrl() + path))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .header("Authorization", "Bearer " + token);
        if (headers.length > 0) {
            b.headers(headers);
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode json(HttpResponse<String> r) throws Exception {
        return ApiJson.MAPPER.readTree(r.body());
    }

    @Test
    void healthNeedsNoToken() throws Exception {
        HttpResponse<String> r = get("health", null);
        assertEquals(200, r.statusCode());
        assertTrue(json(r).path("ok").asBoolean());
    }

    @Test
    void capabilitiesRequireValidToken() throws Exception {
        assertEquals(401, get("capabilities", null).statusCode());
        assertEquals(401, get("capabilities", "ave_wrong").statusCode());
        HttpResponse<String> r = get("capabilities", token);
        assertEquals(200, r.statusCode());
        JsonNode n = json(r);
        assertEquals("AVE_ToolBox", n.path("app").path("name").asText());
        boolean hasState = false;
        for (JsonNode op : n.path("operations")) {
            hasState |= op.path("name").asText().equals("model.state");
        }
        assertTrue(hasState, "операции перечислены со схемами");
        assertEquals("тест", n.path("caller").path("name").asText());
    }

    @Test
    void operationCallReturnsResultAndRevision() throws Exception {
        HttpResponse<String> r = post("ops/model.state", "");
        assertEquals(200, r.statusCode(), r.body());
        JsonNode n = json(r);
        assertTrue(n.path("ok").asBoolean());
        assertTrue(n.path("revision").asLong() > 0);
        assertTrue(n.path("result").has("undoDepth"));
    }

    @Test
    void readOnlyTokenCannotWrite() throws Exception {
        HttpResponse<String> r = post("ops/model.undo", "{}");
        assertEquals(403, r.statusCode());
        assertEquals("missing_scope", json(r).path("error").path("code").asText());
    }

    @Test
    void malformedBodyIsBadRequest() throws Exception {
        HttpResponse<String> r = post("ops/model.state", "{нет");
        assertEquals(400, r.statusCode());
        assertFalse(json(r).path("ok").asBoolean());
    }

    @Test
    void browserOriginIsRejected() throws Exception {
        HttpResponse<String> r = post("ops/model.state", "", "Origin", "https://evil.example");
        assertEquals(403, r.statusCode());
        assertEquals("browser_origin", json(r).path("error").path("code").asText());
    }

    @Test
    void onlyLoopbackHostHeadersAreAccepted() {
        assertTrue(HttpApiServer.isLocalHost("127.0.0.1:18765"));
        assertTrue(HttpApiServer.isLocalHost("localhost:18765"));
        assertTrue(HttpApiServer.isLocalHost("[::1]:18765"));
        assertFalse(HttpApiServer.isLocalHost("evil.example:18765"));
        assertFalse(HttpApiServer.isLocalHost("127.0.0.1.evil.example"));
    }

    @Test
    void unknownPathIs404() throws Exception {
        assertEquals(404, get("nothing", token).statusCode());
    }
}
