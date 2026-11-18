package com.vjstb.ledscheme.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.EnumSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * MCP внутри приложения (2026-11-16: мост ChatGPT угадывал API и умел только GET). Проверяется рукопожатие, список
 * инструментов из реестра (со схемами и baseRevision у правок), вызов с ошибкой как isError (а не JSON-RPC ошибкой —
 * так модель видит причину), уведомления без ответа, HTTP-транспорт с токеном и stdio без окна.
 */
class McpHandlerTest {

    @TempDir
    Path dir;

    private ExternalApi api;
    private McpHandler mcp;
    private final ApiCaller reader = new ApiCaller("r", "r", EnumSet.of(ApiScope.READ));

    @BeforeEach
    void setUp() {
        AppModel model = new AppModel(new WorkspaceStore(new File(dir.toFile(), "workspace.json")));
        api = new ExternalApi(model, new ApiSettings(new File(dir.toFile(), "api/config.json")), true);
        mcp = new McpHandler(api.runtime());
    }

    private JsonNode rpc(String json) throws Exception {
        return mcp.handle(ApiJson.MAPPER.readTree(json), reader);
    }

    @Test
    void initializeEchoesKnownProtocolVersion() throws Exception {
        JsonNode r = rpc("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":"
                + "\"2025-03-26\",\"capabilities\":{},\"clientInfo\":{\"name\":\"t\",\"version\":\"1\"}}}");
        assertEquals("2025-03-26", r.path("result").path("protocolVersion").asText());
        assertEquals("ave-toolbox", r.path("result").path("serverInfo").path("name").asText());
        assertTrue(r.path("result").path("capabilities").has("tools"));
        assertFalse(r.path("result").path("instructions").asText().isBlank());
    }

    @Test
    void toolsComeFromRegistryWithSchemas() throws Exception {
        JsonNode tools = rpc("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}").path("result").path("tools");
        JsonNode sceneGet = null;
        JsonNode undo = null;
        for (JsonNode t : tools) {
            if (t.path("name").asText().equals("scene_get")) {
                sceneGet = t;
            }
            if (t.path("name").asText().equals("model_undo")) {
                undo = t;
            }
        }
        assertTrue(sceneGet != null && undo != null);
        assertEquals("object", sceneGet.path("inputSchema").path("type").asText());
        assertTrue(sceneGet.path("annotations").path("readOnlyHint").asBoolean());
        assertTrue(undo.path("inputSchema").path("properties").has("baseRevision"), "у правок есть baseRevision");
    }

    @Test
    void callReturnsResultAndToolErrorsAreIsError() throws Exception {
        JsonNode ok = rpc("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"model_state\"}}");
        assertFalse(ok.path("result").path("isError").asBoolean());
        assertTrue(ok.path("result").path("structuredContent").has("revision"));
        assertEquals("text", ok.path("result").path("content").get(0).path("type").asText());

        JsonNode denied = rpc("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/call\",\"params\":{\"name\":\"model_undo\"}}");
        assertTrue(denied.path("result").path("isError").asBoolean());
        assertEquals("missing_scope",
                denied.path("result").path("structuredContent").path("error").path("code").asText());
    }

    @Test
    void notificationsGetNoReplyAndUnknownMethodIsRpcError() throws Exception {
        assertNull(rpc("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}"));
        assertEquals(-32601, rpc("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"resources/list\"}")
                .path("error").path("code").asInt());
    }

    @Test
    void httpTransportNeedsTokenAndAnswersJsonRpc() throws Exception {
        ApiSettings settings = new ApiSettings(new File(dir.toFile(), "api2/config.json"));
        String token = settings.createToken("mcp", EnumSet.of(ApiScope.READ)).token();
        ExternalApi served = new ExternalApi(api.runtime().model(), settings, true);
        assertTrue(served.start(0));
        try {
            HttpClient http = HttpClient.newHttpClient();
            String body = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}";
            HttpRequest noToken = HttpRequest.newBuilder(URI.create(served.baseUrl() + "mcp"))
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            assertEquals(401, http.send(noToken, HttpResponse.BodyHandlers.ofString()).statusCode());

            HttpRequest req = HttpRequest.newBuilder(URI.create(served.baseUrl() + "mcp"))
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
            assertEquals(200, r.statusCode());
            assertTrue(ApiJson.MAPPER.readTree(r.body()).path("result").path("tools").size() > 3);

            HttpRequest note = HttpRequest.newBuilder(URI.create(served.baseUrl() + "mcp"))
                    .header("Authorization", "Bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(
                            "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}")).build();
            assertEquals(202, http.send(note, HttpResponse.BodyHandlers.ofString()).statusCode());

            HttpRequest get = HttpRequest.newBuilder(URI.create(served.baseUrl() + "mcp"))
                    .header("Authorization", "Bearer " + token).GET().build();
            assertEquals(405, http.send(get, HttpResponse.BodyHandlers.ofString()).statusCode());
        } finally {
            served.stop();
        }
    }

    @Test
    void stdioWithoutWindowAnswersLineByLine() throws Exception {
        String input = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}\n"
                + "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}\n"
                + "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"project_list\"}}\n";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        McpStdio.runLocal(api, reader, new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(out, true, StandardCharsets.UTF_8));
        String[] lines = out.toString(StandardCharsets.UTF_8).trim().split("\\R");
        assertEquals(2, lines.length, "на уведомление ответа нет, каждый ответ — одна строка");
        assertEquals(2, ApiJson.MAPPER.readTree(lines[1]).path("id").asInt());
    }

    @Test
    void stdioProxyExplainsWhenAppIsNotRunning() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        String input = "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"tools/list\"}\n";
        McpStdio.runProxy("http://127.0.0.1:1/api/v1/", "ave_x",
                new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(new ByteArrayOutputStream()));
        JsonNode r = ApiJson.MAPPER.readTree(out.toString(StandardCharsets.UTF_8).trim());
        assertEquals(7, r.path("id").asInt());
        assertTrue(r.path("error").path("message").asText().contains("AVE_ToolBox"));
    }
}
