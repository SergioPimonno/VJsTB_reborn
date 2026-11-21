package com.vjstb.ledscheme.api;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * The one temporary session of the browser designer. The application opens it from a menu item and puts the secret in
 * the address fragment (never sent to a server, so it does not reach logs or other sites); the page keeps it in memory
 * and sends it with every call. It lives in memory only, is replaced by the next session, ends after
 * {@link #IDLE_MS} without use, and is accepted only for the designer's own allowlist of operations: it is not an
 * API token, cannot be listed in the settings and gives no access to projects or exports.
 */
public final class DesignerSessions {
    public static final long IDLE_MS = 8L * 60 * 60 * 1000;
    /** What the designer page may call: the theme designer's own operations and nothing about projects. */
    public static final Set<String> ALLOWED = Set.of("theme.catalog", "theme.get", "theme.list", "theme.validate",
            "theme.draft.start", "theme.draft.get", "theme.draft.patch", "theme.draft.undo", "theme.draft.reset",
            "theme.draft.save", "theme.net.start", "theme.net.get", "theme.net.edit", "theme.net.preview", "theme.net.verify");
    /** The page acts as a caller with these rights, narrowed by {@link #ALLOWED}. */
    public static final ApiCaller CALLER = new ApiCaller("Browser designer", null,
            Set.of(ApiScope.READ, ApiScope.WRITE));

    private static final SecureRandom RANDOM = new SecureRandom();
    private final LongSupplier clock;
    private byte[] token;
    private long lastUse;

    public DesignerSessions() {
        this(System::currentTimeMillis);
    }

    DesignerSessions(LongSupplier clock) {
        this.clock = clock;
    }

    /** Starts a new session, ending the previous one; returns the secret. */
    public synchronized String open() {
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        token = raw;
        lastUse = clock.getAsLong();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
    }

    public synchronized void close() {
        token = null;
    }

    public synchronized boolean active() {
        return token != null && clock.getAsLong() - lastUse <= IDLE_MS;
    }

    /** Is {@code presented} the secret of the live session? A use renews the idle time. */
    public synchronized boolean accept(String presented) {
        if (!active() || presented == null || presented.length() > 100) return false;
        byte[] given;
        try {
            given = Base64.getUrlDecoder().decode(presented);
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (!MessageDigest.isEqual(given, token)) return false;
        lastUse = clock.getAsLong();
        return true;
    }
}
