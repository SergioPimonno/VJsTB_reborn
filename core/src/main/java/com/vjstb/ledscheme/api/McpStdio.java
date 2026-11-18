package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * MCP по stdio для клиентов, которые запускают сервер процессом (Claude Desktop, Codex, Cursor…):
 * {@code AVE_ToolBox --mcp}. Сообщения JSON-RPC — по одному на строку (спецификация MCP stdio); в stdout — только
 * протокол, диагностика — в stderr.
 *
 * <p>Два режима:
 * <ul>
 *   <li><b>мост к запущенному приложению</b> (по умолчанию): каждое сообщение пересылается в {@code POST …/api/v1/mcp}
 *       окна; адрес — {@code --url}, переменная {@code AVE_API_URL} или {@code <данные>/api/endpoint.json}; токен —
 *       {@code AVE_API_TOKEN} (или {@code --token}). Так агент видит и правит ровно то, что открыто у пользователя.</li>
 *   <li><b>без окна</b> ({@code --workspace путь}): своя копия модели над указанным проектом, права — {@code --scopes}
 *       (по умолчанию read): процесс запустил сам пользователь через конфиг своего клиента.</li>
 * </ul>
 */
public final class McpStdio {

    private McpStdio() {
    }

    /** Мост к окну: читает stdin до конца. */
    static int runProxy(String urlOverride, String token, InputStream in, PrintStream out, PrintStream err)
            throws IOException {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) {
            if (line.isBlank()) {
                continue;
            }
            JsonNode msg;
            try {
                msg = ApiJson.MAPPER.readTree(line);
            } catch (IOException e) {
                out.println(McpHandler.error(null, -32700, "Не JSON: " + e.getMessage()));
                continue;
            }
            JsonNode id = msg.isObject() ? msg.get("id") : null;
            String url = urlOverride != null ? urlOverride : discoverUrl();
            if (url == null) {
                reply(out, id, "AVE_ToolBox не найден: запустите приложение и включите «Настройки → Внешний API» "
                        + "(или задайте --url / AVE_API_URL)");
                continue;
            }
            if (token == null || token.isBlank()) {
                reply(out, id, "Нет токена: задайте переменную AVE_API_TOKEN в конфигурации MCP-клиента");
                continue;
            }
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(url + "mcp"))
                        .timeout(Duration.ofSeconds(130))
                        .header("Authorization", "Bearer " + token.trim())
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json, text/event-stream")
                        .POST(HttpRequest.BodyPublishers.ofString(line, StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (resp.statusCode() == 202) {
                    continue;
                }
                if (resp.statusCode() == 200) {
                    out.println(ApiJson.MAPPER.readTree(resp.body()).toString()); // одна строка
                } else {
                    String text = resp.body();
                    try {
                        text = ApiJson.MAPPER.readTree(resp.body()).path("error").path("message").asText(text);
                    } catch (IOException ignored) {
                        // не JSON — отдаём как есть
                    }
                    reply(out, id, "AVE_ToolBox ответил " + resp.statusCode() + ": " + text);
                }
            } catch (IOException e) {
                reply(out, id, "Нет связи с AVE_ToolBox (" + url + "): " + e.getMessage()
                        + ". Приложение запущено и «Внешний API» включён?");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return 1;
            }
            out.flush();
        }
        return 0;
    }

    /** Без окна: своя модель над проектом, обработчик в этом же процессе. */
    static int runLocal(ExternalApi api, ApiCaller caller, InputStream in, PrintStream out) throws IOException {
        McpHandler handler = new McpHandler(api.runtime());
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) {
            if (line.isBlank()) {
                continue;
            }
            JsonNode reply;
            try {
                reply = handler.handle(ApiJson.MAPPER.readTree(line), caller);
            } catch (IOException e) {
                reply = McpHandler.error(null, -32700, "Не JSON: " + e.getMessage());
            }
            if (reply != null) {
                out.println(reply.toString());
                out.flush();
            }
        }
        return 0;
    }

    /** Ошибка связи — ответом на запрос (уведомления молча пропускаем). */
    private static void reply(PrintStream out, JsonNode id, String message) {
        if (id != null && !id.isNull()) {
            out.println(McpHandler.error(id, -32000, message).toString());
            out.flush();
        }
    }

    /** {@code AVE_API_URL} или {@code endpoint.json} запущенного окна; {@code null} — не найдено. */
    static String discoverUrl() {
        String env = System.getenv("AVE_API_URL");
        if (env != null && !env.isBlank()) {
            return env.endsWith("/") ? env : env + "/";
        }
        File f = ExternalApi.endpointFile();
        if (!f.isFile() || ExternalApi.runningGuiPid() < 0) {
            return null;
        }
        try {
            String url = ApiJson.MAPPER.readTree(f).path("url").asText(null);
            return url == null ? null : (url.endsWith("/") ? url : url + "/");
        } catch (IOException e) {
            return null;
        }
    }
}
