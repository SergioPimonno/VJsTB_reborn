package com.vjstb.ledscheme.api;

/**
 * Ошибка операции внешнего API с HTTP-статусом и машинным кодом. Транспорт (HTTP, MCP) отдаёт её клиенту как есть:
 * {@code {"ok":false,"error":{"code":…,"message":…}}}. Сообщение — по-русски, для человека и для ИИ-агента; код —
 * стабильный, на него можно опираться в автоматизации (n8n, скрипты).
 */
public class ApiException extends RuntimeException {

    private final int status;
    private final String code;
    private final java.util.Map<String, Object> details;

    public ApiException(int status, String code, String message) {
        this(status, code, message, java.util.Map.of());
    }

    public ApiException(int status, String code, String message, java.util.Map<String, Object> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = java.util.Map.copyOf(details);
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }

    public java.util.Map<String, Object> details() { return details; }

    public static ApiException badRequest(String message) {
        return new ApiException(400, "bad_request", message);
    }

    public static ApiException notFound(String message) {
        return new ApiException(404, "not_found", message);
    }

    public static ApiException conflict(String message) {
        return new ApiException(409, "revision_conflict", message);
    }

    public static ApiException forbidden(String message) {
        return new ApiException(403, "forbidden", message);
    }
}
