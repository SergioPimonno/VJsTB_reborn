package com.vjstb.ledscheme.service.onec;

import static com.vjstb.ledscheme.equipment.EquipmentText.tr;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import static com.vjstb.ledscheme.service.onec.OneCProtocol.*;

/**
 * Только чтение каталога и сверка. Транспорт подменяется в тестах, поэтому
 * тесты проверяют реальные JSON и адреса запросов, не обращаясь в сеть.
 * Перенаправления отключены: данные проекта не пересылаются другому серверу.
 */
public final class OneCClient {
    private static final int MAX_BODY_CHARS = 4 * 1024 * 1024;
    private final URI baseUri;
    private final Transport transport;

    public record HttpResult(int statusCode, String body) { }

    @FunctionalInterface
    public interface Transport {
        HttpResult send(String method, URI uri, String body) throws IOException, InterruptedException;
    }

    public OneCClient(String baseUrl) {
        this(baseUrl, defaultTransport());
    }

    public OneCClient(String baseUrl, Transport transport) {
        if (baseUrl == null || baseUrl.isBlank()) throw new IllegalArgumentException(tr("client.missingAddress"));
        URI parsed;
        try {
            parsed = URI.create(baseUrl.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(tr("client.invalidAddress"));
        }
        require(("http".equalsIgnoreCase(parsed.getScheme()) || "https".equalsIgnoreCase(parsed.getScheme()))
                && parsed.getHost() != null, tr("client.scheme"));
        require(parsed.getUserInfo() == null && parsed.getQuery() == null && parsed.getFragment() == null,
                tr("client.addressComponents"));
        String base = parsed.toString().replaceAll("/+$", "");
        this.baseUri = URI.create(base + "/");
        this.transport = Objects.requireNonNull(transport);
    }

    public Catalog catalog() throws IOException, InterruptedException {
        return parseCatalog(success(transport.send("GET", baseUri.resolve("v1/catalog"), null)));
    }

    public AvailabilityResponse availability(AvailabilityRequest request) throws IOException, InterruptedException {
        validateRequest(request);
        String body = OneCJson.MAPPER.writeValueAsString(request);
        return parseAvailability(success(transport.send("POST", baseUri.resolve("v1/availability"), body)), request);
    }

    public static Catalog parseCatalog(String json) throws IOException {
        try {
            checkBody(json);
            Catalog catalog = OneCJson.MAPPER.readValue(json, Catalog.class);
            validateCatalog(catalog);
            return catalog;
        } catch (IllegalArgumentException ex) {
            throw new IOException(tr("client.invalidCatalogue", ex.getMessage()), ex);
        }
    }

    public static AvailabilityResponse parseAvailability(String json, AvailabilityRequest request) throws IOException {
        try {
            checkBody(json);
            AvailabilityResponse result = OneCJson.MAPPER.readValue(json, AvailabilityResponse.class);
            validateResponse(result, request);
            return result;
        } catch (IllegalArgumentException ex) {
            throw new IOException(tr("client.invalidResponse", ex.getMessage()), ex);
        }
    }

    public static AvailabilityRequest parseRequest(String json) throws IOException {
        try {
            checkBody(json);
            AvailabilityRequest request = OneCJson.MAPPER.readValue(json, AvailabilityRequest.class);
            validateRequest(request);
            return request;
        } catch (IllegalArgumentException ex) {
            throw new IOException(tr("client.invalidRequest", ex.getMessage()), ex);
        }
    }

    private static String success(HttpResult result) throws IOException {
        if (result == null) throw new IOException(tr("client.noResponse"));
        if (result.statusCode() != 200) {
            String detail = "";
            if (result.body() != null && result.body().length() <= MAX_BODY_CHARS) {
                try {
                    JsonNode error = OneCJson.MAPPER.readTree(result.body()).path("error");
                    String code = error.path("code").asText("");
                    String message = error.path("message").asText("");
                    detail = (code.isBlank() ? "" : " " + code) + (message.isBlank() ? "" : ": " + message);
                    detail = detail.replaceAll("[\\r\\n\\t]", " ");
                    if (detail.length() > 300) detail = detail.substring(0, 300);
                } catch (IOException | RuntimeException ignored) {
                    // HTML прокси или пустой ответ не выдаются за остатки склада.
                }
            }
            throw new IOException(tr("client.httpStatus", result.statusCode(), detail));
        }
        checkBody(result.body());
        return result.body();
    }

    private static void checkBody(String body) throws IOException {
        if (body == null || body.isBlank()) throw new IOException(tr("client.emptyResponse"));
        if (body.length() > MAX_BODY_CHARS) throw new IOException(tr("client.responseSize"));
    }

    private static Transport defaultTransport() {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        return (method, uri, body) -> {
            // Учебный адаптер запускает отдельный сеанс 1С; его предел — 90 с.
            // Дожидаемся явной ошибки адаптера вместо преждевременного тайм-аута клиента.
            HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(120))
                    .header("Accept", "application/json");
            if ("GET".equals(method)) builder.GET();
            else builder.header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new HttpResult(response.statusCode(), response.body());
        };
    }
}
