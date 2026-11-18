package com.vjstb.ledscheme.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Токены внешнего API: в файле хранится только отпечаток (утечка {@code config.json} не даёт доступа), права
 * переживают перезапуск, отзыв действует сразу, API по умолчанию выключен.
 */
class ApiSettingsTest {

    @TempDir
    Path dir;

    @Test
    void disabledByDefault() {
        ApiSettings s = new ApiSettings(new File(dir.toFile(), "config.json"));
        assertFalse(s.isEnabled());
        assertEquals(ApiSettings.DEFAULT_PORT, s.port());
    }

    @Test
    void fileKeepsOnlyHashAndScopesSurviveReload() throws Exception {
        File f = new File(dir.toFile(), "config.json");
        ApiSettings s = new ApiSettings(f);
        ApiSettings.NewToken t = s.createToken("Claude", EnumSet.of(ApiScope.READ, ApiScope.WRITE));
        assertTrue(t.token().startsWith("ave_"));
        assertFalse(Files.readString(f.toPath()).contains(t.token()), "в файле нет самого токена");

        ApiSettings reloaded = new ApiSettings(f);
        ApiCaller c = reloaded.authenticate(t.token()).orElseThrow();
        assertEquals("Claude", c.name());
        assertEquals(EnumSet.of(ApiScope.READ, ApiScope.WRITE), c.scopes());
        assertTrue(reloaded.authenticate("ave_other").isEmpty());
    }

    @Test
    void revokedTokenStopsWorking() throws Exception {
        ApiSettings s = new ApiSettings(new File(dir.toFile(), "config.json"));
        ApiSettings.NewToken t = s.createToken("n8n", EnumSet.of(ApiScope.READ));
        s.revoke(t.record().id);
        assertTrue(s.authenticate(t.token()).isEmpty());
    }

    @Test
    void ephemeralTokenIsNotSaved() throws Exception {
        File f = new File(dir.toFile(), "config.json");
        ApiSettings s = new ApiSettings(f);
        s.addEphemeral("headless", "ave_ci", EnumSet.of(ApiScope.READ));
        assertTrue(s.authenticate("ave_ci").isPresent());
        s.save();
        assertTrue(new ApiSettings(f).authenticate("ave_ci").isEmpty());
    }

    @Test
    void scopeListParsing() {
        assertEquals(EnumSet.of(ApiScope.READ), ApiScope.parseList(null));
        assertEquals(EnumSet.of(ApiScope.READ, ApiScope.EXPORT), ApiScope.parseList("read, export"));
    }
}
