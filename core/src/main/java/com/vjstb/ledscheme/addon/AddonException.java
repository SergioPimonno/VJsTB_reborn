package com.vjstb.ledscheme.addon;

import java.util.Map;
import java.util.Objects;

/** A stable machine-readable failure that can be shown by either UI or API. */
public final class AddonException extends RuntimeException {
    private final String code;
    private final Map<String, Object> details;

    public AddonException(String code, String message) { this(code, message, Map.of()); }
    public AddonException(String code, String message, Map<String, Object> details) {
        super(message);
        this.code = Objects.requireNonNull(code);
        this.details = Map.copyOf(details);
    }
    public String code() { return code; }
    public Map<String, Object> details() { return details; }
}
