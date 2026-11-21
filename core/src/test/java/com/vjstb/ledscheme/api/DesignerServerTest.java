package com.vjstb.ledscheme.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The browser designer lives on the same local port as the API but is not an API client: its page is served as a
 * public file, its calls need a session secret that only the application hands out (in the page address fragment),
 * must come from the page itself, and reach only the theme designer's allowlist. These tests pin each of those doors
 * so that the page cannot become a way into projects, exports or other sites into the designer.
 */
class DesignerServerTest {
    @TempDir
    Path dir;

    private ExternalApi api;
    private final HttpClient http = HttpClient.newHttpClient();
    private int port;

    @BeforeEach
    void setUp() throws Exception {
        AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        api = new ExternalApi(model, new ApiSettings(new File(dir.toFile(), "api/config.json")), true);
        assertTrue(api.start(0), String.valueOf(api.lastError()));
        port = api.port();
    }

    @AfterEach
    void tearDown() {
        api.stop();
    }

    private String secret() {
        String url = api.openDesigner();
        assertTrue(url.startsWith("http://127.0.0.1:" + port + "/designer/#t="), url);
        return url.substring(url.indexOf("#t=") + 3);
    }

    private HttpResponse<String> call(String op, String body, String token, String origin) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/designer/api/" + op))
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) b.header("X-Designer-Token", token);
        if (origin != null) b.header("Origin", origin);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String same() {
        return "http://127.0.0.1:" + port;
    }

    private static JsonNode json(HttpResponse<String> r) throws Exception {
        return ApiJson.MAPPER.readTree(r.body());
    }

    @Test
    void thePageIsAPublicFileWithAStrictPolicy() throws Exception {
        var r = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/designer/")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, r.statusCode());
        assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("text/html"));
        assertTrue(r.body().contains("Конструктор интерфейса"));
        String csp = r.headers().firstValue("Content-Security-Policy").orElse("");
        assertTrue(csp.contains("default-src 'self'") && csp.contains("connect-src 'self'"), csp);
        assertFalse(csp.contains("http"), "the page may talk to no other site");
        assertFalse(r.body().contains("src=\"http"), "and loads nothing from elsewhere");
        assertEquals("no-store", r.headers().firstValue("Cache-Control").orElse(""));
        // the page carries no secret: the session is only in the address fragment a server never sees
        assertFalse(r.body().contains(secret()));
    }

    @Test
    void aCallNeedsTheSessionSecretAndTheDesignerPageAsItsOrigin() throws Exception {
        String t = secret();
        assertEquals(401, call("theme.list", "{}", null, same()).statusCode(), "no secret");
        assertEquals(401, call("theme.list", "{}", "wrong", same()).statusCode(), "wrong secret");
        assertEquals(403, call("theme.list", "{}", t, null).statusCode(), "no Origin: not the page");
        assertEquals("browser_origin", json(call("theme.list", "{}", t, "https://evil.example")).path("error").path("code").asText());
        assertEquals(403, call("theme.list", "{}", t, "http://localhost:" + port).statusCode(),
                "another name for the same host is not this page");
        var ok = call("theme.list", "{}", t, same());
        assertEquals(200, ok.statusCode(), ok.body());
        assertTrue(json(ok).path("ok").asBoolean());
    }

    @Test
    void onlyTheThemeDesignersOwnOperationsAreReachable() throws Exception {
        String t = secret();
        for (String op : new String[] {"model.state", "project.list", "scene.get", "export.screen.png", "project.delete",
                "agent.bootstrap", "theme.import", "theme.reset", "theme.select"}) {
            var r = call(op, "{}", t, same());
            assertEquals(403, r.statusCode(), op);
            assertEquals("not_allowed", json(r).path("error").path("code").asText(), op);
        }
        assertTrue(DesignerSessions.ALLOWED.stream().allMatch(op -> op.startsWith("theme.")),
                "the allowlist names theme operations only");
    }

    @Test
    void aNewSessionEndsTheOldOne() throws Exception {
        String first = secret(), second = secret();
        assertNotEquals(first, second);
        assertEquals(401, call("theme.list", "{}", first, same()).statusCode());
        assertEquals(200, call("theme.list", "{}", second, same()).statusCode());
    }

    @Test
    void theApiItselfStillRefusesBrowsers() throws Exception {
        secret();
        var r = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/capabilities"))
                .header("Origin", same()).header("X-Designer-Token", secret()).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(403, r.statusCode(), "the designer secret opens nothing outside /designer");
    }

    @Test
    void filesOutsideTheIconFolderAreNotServed() throws Exception {
        for (String path : new String[] {"/designer/icons/..%2f..%2fApp.class", "/designer/icons/a/b.svg", "/designer/icons/Bad.svg",
                "/designer/icons/x.exe", "/designer/other.html", "/designer/../api/v1/health"}) {
            var r = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertTrue(r.statusCode() == 404 || r.statusCode() == 403 || r.statusCode() == 200 && path.contains("health"), path + " -> " + r.statusCode());
            if (r.statusCode() == 200) assertFalse(r.body().contains("designer"), path);
        }
    }

    @Test
    void sessionsExpireWhenIdleAndRenewWhenUsed() {
        long[] now = {0};
        var sessions = new DesignerSessions(() -> now[0]);
        assertFalse(sessions.active());
        String t = sessions.open();
        assertTrue(sessions.accept(t));
        now[0] += DesignerSessions.IDLE_MS - 1;
        assertTrue(sessions.accept(t), "a use renews the session");
        now[0] += DesignerSessions.IDLE_MS - 1;
        assertTrue(sessions.accept(t));
        now[0] += DesignerSessions.IDLE_MS + 1;
        assertFalse(sessions.accept(t), "idle for too long");
        assertFalse(sessions.active());
        String again = sessions.open();
        assertTrue(sessions.accept(again));
        sessions.close();
        assertFalse(sessions.accept(again));
        assertFalse(sessions.accept(null));
        assertFalse(sessions.accept("%%%"));
        assertFalse(sessions.accept("A".repeat(200)));
        assertNull(null);
    }

    @Test
    void theApplicationCannotOpenASessionWhileTheApiIsOff() {
        api.stop();
        assertNull(api.openDesigner());
    }
}
