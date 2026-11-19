package com.vjstb.ledscheme.equipment.core;

/** Stable errors shared by the addon window and API; no corporate writes occur here. */
public final class EquipmentException extends RuntimeException {
    private final String code;

    public EquipmentException(String code, String message) {
        super(message);
        this.code = code;
    }

    public EquipmentException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public String code() { return code; }
}
