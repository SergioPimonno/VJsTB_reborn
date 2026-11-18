package com.vjstb.ledscheme.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Командная строка без окна: {@code --api-new-token} печатает токен один раз и сохраняет только отпечаток;
 * {@code --headless} без единого токена не стартует (иначе API работал бы без доступа или — хуже — без защиты).
 * Каталог данных подменяется свойством {@code ave.data}, чтобы не трогать настройки разработчика.
 */
class ApiHeadlessTest {

    @TempDir
    Path dir;
    private String prevData;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    @BeforeEach
    void setUp() {
        prevData = System.getProperty("ave.data");
        System.setProperty("ave.data", dir.toString());
    }

    @AfterEach
    void tearDown() {
        if (prevData == null) {
            System.clearProperty("ave.data");
        } else {
            System.setProperty("ave.data", prevData);
        }
    }

    private int run(String... args) {
        return ApiHeadless.run(args, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    @Test
    void recognisesOnlyItsOwnFlags() {
        assertTrue(ApiHeadless.handles(new String[]{"--headless"}));
        assertTrue(ApiHeadless.handles(new String[]{"--api-new-token", "x"}));
        assertFalse(ApiHeadless.handles(new String[]{}));
        assertFalse(ApiHeadless.handles(new String[]{"проект.json"}));
    }

    @Test
    void newTokenIsPrintedOnceAndAuthenticates() {
        assertEquals(0, run("--api-new-token", "CI", "--scopes", "read,write"));
        String token = out.toString(StandardCharsets.UTF_8).trim();
        assertTrue(token.startsWith("ave_"));
        ApiSettings s = new ApiSettings(new File(new File(dir.toFile(), "api"), "config.json"));
        assertEquals("CI", s.authenticate(token).orElseThrow().name());
        assertTrue(s.authenticate(token).orElseThrow().can(ApiScope.WRITE));
    }

    @Test
    void headlessRefusesToStartWithoutAnyToken() {
        Path ws = dir.resolve("other").resolve("workspace.json");
        int code = run("--headless", "--workspace", ws.toString());
        if (System.getenv("AVE_API_TOKEN") == null) {
            assertEquals(2, code);
            assertTrue(err.toString(StandardCharsets.UTF_8).contains("токен"));
        }
    }

    @Test
    void badScopeIsRejected() {
        assertEquals(2, run("--api-new-token", "x", "--scopes", "root"));
    }
}
