package com.vjstb.ledscheme.devicedisguise;

/** Pinned schema identity, NOT a qualified Designer application/firmware version.
 * This slice has no transport. Continuous monitoring belongs to Live Update,
 * not a timer that repeatedly queries the REST health endpoint. */
public final class DisguiseContract {
    public static final String SCHEMA = "https://developer.disguise.one/specs/session.swagger.json";
    public static final String SCHEMA_VERSION = "2.0.0";
    public static final String SCHEMA_SHA256 = "c9810c3bcca0a26fe3151f855898bd950b34d40c8927df2e7b769d3c6a6fba1f";
    public static final String HEALTH = "/api/session/status/health";
    private DisguiseContract() { }
    public static String requireHealthRead(String method, String rawTarget, int bodyBytes) {
        if (!"GET".equals(method) || !HEALTH.equals(rawTarget) || bodyBytes != 0)
            throw new IllegalArgumentException("disguise_health_read_not_allowed");
        return HEALTH;
    }
}
