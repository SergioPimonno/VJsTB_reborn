package com.vjstb.ledscheme.addon;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Metadata consumed by the existing HTTP/MCP registry; the handler owns addon state. */
public record AddonOperation(String name, String title, String description, String scope,
                             Map<String, Object> inputSchema, Handler handler) {
    public AddonOperation {
        if (name == null || !name.matches("[a-z][a-zA-Z0-9]*(\\.[a-z][a-zA-Z0-9]*)+"))
            throw new IllegalArgumentException("Invalid addon operation name: " + name);
        if (title == null || title.isBlank() || description == null || description.isBlank())
            throw new IllegalArgumentException("Addon operation needs a title and description");
        if (!Set.of("read", "write", "export").contains(scope))
            throw new IllegalArgumentException("Unknown addon operation scope: " + scope);
        inputSchema = Map.copyOf(Objects.requireNonNull(inputSchema));
        Objects.requireNonNull(handler);
    }

    @FunctionalInterface
    public interface Handler {
        Map<String, Object> call(Map<String, Object> params) throws Exception;
    }
}
