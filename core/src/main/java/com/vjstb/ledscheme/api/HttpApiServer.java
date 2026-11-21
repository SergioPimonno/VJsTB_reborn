package com.vjstb.ledscheme.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * HTTP-транспорт внешнего API: JSON поверх {@code com.sun.net.httpserver} (модуль {@code jdk.httpserver} уже есть во
 * встроенном рантайме jpackage — новых зависимостей нет).
 *
 * <h2>Пути</h2>
 * <ul>
 *   <li>{@code GET /api/v1/health} — без токена: жив ли API (для n8n/мониторинга); ничего о проекте не раскрывает;</li>
 *   <li>{@code GET /api/v1/capabilities} — версия, модули, операции со схемами (любой действующий токен);</li>
 *   <li>{@code GET /api/v1/journal} — последние вызовы (право read);</li>
 *   <li>{@code POST /api/v1/mcp} — Model Context Protocol (Streamable HTTP, только JSON-ответы) — {@link McpHandler};</li>
 *   <li>{@code POST /api/v1/ops/{name}} — вызов операции. Тело: {@code {"params":{…},"baseRevision":N}} (оба поля
 *       необязательны, пустое тело = без параметров). Ответ: {@code {"ok":true,"result":…,"revision":N}} или
 *       {@code {"ok":false,"error":{"code","message"},"revision":N}} с HTTP-статусом ошибки.</li>
 * </ul>
 *
 * <h2>Защита локального порта</h2>
 * Только {@code 127.0.0.1}; токен в {@code Authorization: Bearer …}; заголовок {@code Host} обязан указывать на
 * локальный адрес (защита от DNS-rebinding: страница в браузере под чужим доменом, указывающим на 127.0.0.1); запрос с
 * {@code Origin} отклоняется (браузерные страницы — не клиенты этого API, CORS-заголовков нет); тело ≤ 10 МБ.
 */
public final class HttpApiServer {

    public static final int API_VERSION = 1;
    private static final int MAX_BODY = 10 * 1024 * 1024;

    private final ApiRuntime runtime;
    private final ApiSettings settings;
    private final Supplier<ObjectNode> capabilities;
    private final McpHandler mcp;
    private final DesignerSessions designer = new DesignerSessions();
    private HttpServer server;
    private ExecutorService executor;

    /**
     * @param capabilities строит ответ {@code /capabilities} (версия приложения, модули, операции) — см.
     *                     {@link ApiCapabilities}
     */
    public HttpApiServer(ApiRuntime runtime, ApiSettings settings, Supplier<ObjectNode> capabilities) {
        this.runtime = runtime;
        this.settings = settings;
        this.capabilities = capabilities;
        this.mcp = new McpHandler(runtime);
    }

    /** Запустить на порту ({@code 0} — свободный, для тестов). Занятый порт — {@link IOException}. */
    public synchronized void start(int port) throws IOException {
        if (server != null) {
            throw new IllegalStateException("Сервер уже запущен");
        }
        HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 32);
        s.createContext("/api/v1/", this::handle);
        s.createContext("/designer", this::handleDesigner);
        executor = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "external-api-http");
            t.setDaemon(true);
            return t;
        });
        s.setExecutor(executor);
        s.start();
        server = s;
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
            executor.shutdownNow();
            executor = null;
        }
    }

    public synchronized boolean isRunning() {
        return server != null;
    }

    /** Фактический порт (после {@code start(0)}); не запущен — {@code -1}. */
    public synchronized int port() {
        return server == null ? -1 : server.getAddress().getPort();
    }

    /** Session of the browser designer; the application opens it and puts its secret in the page address. */
    public DesignerSessions designer() {
        return designer;
    }

    // ---- browser designer ----

    private static final java.util.Map<String, String> TYPES = java.util.Map.of(".html", "text/html; charset=utf-8",
            ".svg", "image/svg+xml", ".json", "application/json; charset=utf-8", ".js", "text/javascript; charset=utf-8",
            ".css", "text/css; charset=utf-8");

    /**
     * The designer page and its calls. The page and icons are public files with no data in them; calls need the session
     * secret in {@code X-Designer-Token}, must come from the page itself (the {@code Origin} is this server), and are
     * limited to {@link DesignerSessions#ALLOWED}. Everything else of the API keeps refusing browsers.
     */
    private void handleDesigner(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod().toUpperCase(Locale.ROOT);
            try {
                checkLocalHost(ex);
                if (method.equals("GET") && (path.equals("/designer") || path.equals("/designer/"))) {
                    sendResource(ex, "/designer/index.html", ".html");
                } else if (method.equals("GET") && path.startsWith("/designer/icons/")) {
                    String name = path.substring("/designer/icons/".length());
                    if (!name.matches("[a-z0-9][a-z0-9-]{0,60}\\.(svg|json)")) throw new ApiException(404, "not_found", "Нет такого файла");
                    sendResource(ex, "/icons/lucide/" + name, name.substring(name.lastIndexOf('.')));
                } else if (method.equals("POST") && path.startsWith("/designer/api/")) {
                    checkSamePage(ex);
                    if (!designer.accept(ex.getRequestHeaders().getFirst("X-Designer-Token"))) {
                        throw new ApiException(401, "unauthorized", "Сеанс конструктора закончился: откройте его из меню приложения заново");
                    }
                    String name = path.substring("/designer/api/".length());
                    if (!DesignerSessions.ALLOWED.contains(name)) {
                        throw new ApiException(403, "not_allowed", "Конструктору эта операция недоступна: " + name);
                    }
                    JsonNode body = readBody(ex);
                    ApiRuntime.Result r = runtime.invoke(DesignerSessions.CALLER, name, body.get("params"), null);
                    ObjectNode n = ApiJson.MAPPER.createObjectNode();
                    n.put("ok", true);
                    n.set("result", ApiJson.MAPPER.valueToTree(r.result()));
                    n.put("revision", r.revision());
                    send(ex, 200, n);
                } else {
                    throw new ApiException(404, "not_found", method + " " + path + " — нет такого пути");
                }
            } catch (ApiException e) {
                sendError(ex, e.status(), e.code(), e.getMessage(), e.details());
            } catch (RuntimeException e) {
                sendError(ex, 500, "internal_error", e.toString());
            }
        } finally {
            ex.close();
        }
    }

    private static void checkLocalHost(HttpExchange ex) {
        String host = ex.getRequestHeaders().getFirst("Host");
        if (host == null || !isLocalHost(host)) {
            throw new ApiException(403, "bad_host", "Принимаются только запросы на 127.0.0.1/localhost");
        }
    }

    /** A call must come from the designer page served by this very server, not from some other site. */
    private static void checkSamePage(HttpExchange ex) {
        String origin = ex.getRequestHeaders().getFirst("Origin");
        String host = ex.getRequestHeaders().getFirst("Host");
        if (origin == null || host == null || !origin.equalsIgnoreCase("http://" + host.trim())) {
            throw new ApiException(403, "browser_origin", "Вызовы принимаются только со страницы конструктора");
        }
    }

    private void sendResource(HttpExchange ex, String resource, String extension) throws IOException {
        byte[] bytes;
        try (InputStream in = HttpApiServer.class.getResourceAsStream(resource)) {
            if (in == null) throw new ApiException(404, "not_found", "Нет такого файла");
            bytes = in.readAllBytes();
        }
        ex.getResponseHeaders().set("Content-Type", TYPES.getOrDefault(extension, "application/octet-stream"));
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        // the page talks only to this server and runs no foreign code
        ex.getResponseHeaders().set("Content-Security-Policy", "default-src 'self'; style-src 'self' 'unsafe-inline'; "
                + "script-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; base-uri 'none'; form-action 'none'");
        ex.getResponseHeaders().set("Referrer-Policy", "no-referrer");
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }

    // ---- обработка ----

    private void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod().toUpperCase(Locale.ROOT);
            try {
                checkLocalRequest(ex);
                if (path.equals("/api/v1/health") && method.equals("GET")) {
                    ObjectNode n = ApiJson.MAPPER.createObjectNode();
                    n.put("ok", true);
                    n.put("apiVersion", API_VERSION);
                    send(ex, 200, n);
                    return;
                }
                ApiCaller caller = authenticate(ex);
                if (path.equals("/api/v1/capabilities") && method.equals("GET")) {
                    ObjectNode n = capabilities.get();
                    n.put("ok", true);
                    n.put("revision", runtime.revision());
                    ObjectNode me = n.putObject("caller");
                    me.put("name", caller.name());
                    me.set("scopes", ApiJson.MAPPER.valueToTree(caller.scopes().stream().map(ApiScope::id).toList()));
                    send(ex, 200, n);
                } else if (path.equals("/api/v1/journal") && method.equals("GET")) {
                    if (!caller.can(ApiScope.READ)) {
                        throw new ApiException(403, "missing_scope", "Журнал требует права read");
                    }
                    ObjectNode n = ApiJson.MAPPER.createObjectNode();
                    n.put("ok", true);
                    n.set("result", ApiJson.MAPPER.valueToTree(runtime.journal()));
                    n.put("revision", runtime.revision());
                    send(ex, 200, n);
                } else if (path.equals("/api/v1/mcp")) {
                    if (!method.equals("POST")) {
                        // SSE-поток от сервера не поддерживаем (уведомлений нет) — по спецификации MCP это 405
                        ex.getResponseHeaders().set("Allow", "POST");
                        throw new ApiException(405, "method_not_allowed", "MCP: только POST");
                    }
                    JsonNode reply = mcp.handle(readJson(ex), caller);
                    if (reply == null) {
                        ex.sendResponseHeaders(202, -1);
                    } else {
                        send(ex, 200, reply);
                    }
                } else if (path.startsWith("/api/v1/ops/") && method.equals("POST")) {
                    String name = path.substring("/api/v1/ops/".length());
                    JsonNode body = readBody(ex);
                    JsonNode params = body.get("params");
                    JsonNode base = body.get("baseRevision");
                    Long baseRevision = ApiJson.revision(base);
                    ApiRuntime.Result r = runtime.invoke(caller, name, params, baseRevision);
                    ObjectNode n = ApiJson.MAPPER.createObjectNode();
                    n.put("ok", true);
                    n.set("result", ApiJson.MAPPER.valueToTree(r.result()));
                    n.put("revision", r.revision());
                    send(ex, 200, n);
                } else {
                    throw new ApiException(404, "not_found", method + " " + path + " — нет такого пути");
                }
            } catch (ApiException e) {
                sendError(ex, e.status(), e.code(), e.getMessage(), e.details());
            } catch (RuntimeException e) {
                sendError(ex, 500, "internal_error", e.toString());
            }
        } finally {
            ex.close();
        }
    }

    /** Host — только локальный адрес (DNS-rebinding), без Origin (браузерные страницы не обслуживаем). */
    private static void checkLocalRequest(HttpExchange ex) {
        String host = ex.getRequestHeaders().getFirst("Host");
        if (host == null || !isLocalHost(host)) {
            throw new ApiException(403, "bad_host", "Принимаются только запросы на 127.0.0.1/localhost");
        }
        if (ex.getRequestHeaders().containsKey("Origin")) {
            throw new ApiException(403, "browser_origin", "Запросы со страниц браузера не принимаются");
        }
    }

    static boolean isLocalHost(String hostHeader) {
        String h = hostHeader.trim().toLowerCase(Locale.ROOT);
        if (h.startsWith("[")) { // [::1]:port
            int end = h.indexOf(']');
            return end > 0 && h.substring(1, end).equals("::1");
        }
        int colon = h.lastIndexOf(':');
        String name = colon >= 0 ? h.substring(0, colon) : h;
        return name.equals("127.0.0.1") || name.equals("localhost");
    }

    private ApiCaller authenticate(HttpExchange ex) {
        String auth = ex.getRequestHeaders().getFirst("Authorization");
        String token = auth != null && auth.regionMatches(true, 0, "Bearer ", 0, 7) ? auth.substring(7).trim() : null;
        Optional<ApiCaller> c = settings.authenticate(token);
        if (c.isEmpty()) {
            throw new ApiException(401, "unauthorized",
                    "Нужен токен: заголовок «Authorization: Bearer <токен>» (создаётся в Настройки → Внешний API)");
        }
        return c.get();
    }

    /** Любой JSON (объект или массив) — для MCP. Пустое тело — пустой объект. */
    private static JsonNode readJson(HttpExchange ex) throws IOException {
        byte[] bytes;
        try (InputStream in = ex.getRequestBody()) {
            bytes = in.readNBytes(MAX_BODY + 1);
        }
        if (bytes.length > MAX_BODY) {
            throw new ApiException(413, "too_large", "Тело запроса больше 10 МБ");
        }
        if (bytes.length == 0) {
            return ApiJson.MAPPER.createObjectNode();
        }
        try {
            JsonNode n = ApiJson.MAPPER.readTree(bytes);
            return n == null ? ApiJson.MAPPER.createObjectNode() : n;
        } catch (IOException e) {
            throw ApiException.badRequest("Тело — не JSON: " + e.getMessage());
        }
    }

    private static JsonNode readBody(HttpExchange ex) throws IOException {
        JsonNode n = readJson(ex);
        if (!n.isObject()) {
            throw ApiException.badRequest("Тело — JSON-объект {\"params\":{…},\"baseRevision\":N}");
        }
        return n;
    }

    private void sendError(HttpExchange ex, int status, String code, String message) throws IOException {
        sendError(ex, status, code, message, java.util.Map.of());
    }

    private void sendError(HttpExchange ex, int status, String code, String message,
                           java.util.Map<String, Object> details) throws IOException {
        ObjectNode n = ApiJson.MAPPER.createObjectNode();
        n.put("ok", false);
        ObjectNode err = n.putObject("error");
        err.put("code", code);
        err.put("message", message);
        if (!details.isEmpty()) err.set("details", ApiJson.MAPPER.valueToTree(details));
        n.put("revision", runtime.revision());
        if (status == 401) {
            ex.getResponseHeaders().add("WWW-Authenticate", "Bearer");
        }
        send(ex, status, n);
    }

    private static void send(HttpExchange ex, int status, JsonNode body) throws IOException {
        byte[] bytes = ApiJson.MAPPER.writeValueAsBytes(body);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
