package com.vjstb.ledscheme.addon;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The addon must really come from a separately installed JAR. Tests compile a
 * tiny provider into a temporary package, instead of relying on the test classpath
 * as that would conceal accidental loading of built-in company functionality.
 */
class AddonManagerTest {
    @TempDir Path temporary;

    @Test void stagedReplacementSuppliesTheProviderOnNextLaunch() throws Exception {
        Path dir = temporary.resolve("installed");
        Path current = dir.resolve("fixture.jar");
        makePackage(current, "old", 1, "old.ping");
        makePackage(dir.resolve("fixture.jar.pending"), "updated", 1, "updated.ping");
        try (AddonManager manager = AddonManager.load(dir, this::host)) {
            assertTrue(manager.problems().isEmpty());
            assertEquals(List.of("updated"), manager.installed().stream().map(AddonManager.InstalledAddon::id).toList());
        }
    }

    @Test void absentInstallationHasNoFeaturesAndDoesNotCreateUserDirectories() {
        Path absent = temporary.resolve("not-installed");
        try (AddonManager manager = AddonManager.load(absent, this::host)) {
            assertTrue(manager.installed().isEmpty());
            assertTrue(manager.operations().isEmpty());
            assertTrue(manager.problems().isEmpty());
            assertFalse(Files.exists(absent));
        }
    }

    @Test void installedJarContributesOneSharedStatefulInstanceAndClosesCleanly() throws Exception {
        Path directory = temporary.resolve("installed");
        makePackage(directory.resolve("fixture.jar"), "sample", 1, "fixture.ping");
        AddonManager manager = AddonManager.load(directory, this::host);
        assertTrue(manager.problems().isEmpty(), manager.problems().toString());
        assertEquals("sample", manager.installed().getFirst().id());
        assertEquals(1, manager.operations().size());
        var operation = manager.operations().getFirst();
        assertEquals("sample", operation.addonId());
        assertEquals(1, operation.operation().handler().call(Map.of()).get("count"));
        assertEquals(2, manager.installed().getFirst().instance().operations().getFirst().handler()
                .call(Map.of()).get("count"));
        assertTrue(Files.exists(temporary.resolve("data/sample/initialized")));
        manager.close();
        assertTrue(manager.operations().isEmpty());
        assertTrue(manager.installed().isEmpty());
        assertTrue(Files.exists(temporary.resolve("data/sample/closed")));
        // Windows cannot replace an open package; close releases the JAR handle.
        Files.delete(directory.resolve("fixture.jar"));
    }

    @Test void incompatiblePackageNeverInitializesButDoesNotPreventValidPackage() throws Exception {
        Path directory = temporary.resolve("installed");
        makePackage(directory.resolve("a-incompatible.jar"), "too-new", 99, "fixture.newer");
        makePackage(directory.resolve("b-working.jar"), "working", 1, "fixture.ping");
        try (AddonManager manager = AddonManager.load(directory, this::host)) {
            assertEquals(List.of("working"), manager.installed().stream().map(AddonManager.InstalledAddon::id).toList());
            assertEquals(1, manager.problems().size());
            assertTrue(manager.problems().getFirst().contains("99"));
            assertFalse(Files.exists(temporary.resolve("data/too-new/initialized")));
        }
    }

    @Test void disabledInstalledPackageHasNoMenuOrApiContributionAndDoesNotInitialize() throws Exception {
        Path directory = temporary.resolve("installed");
        makePackage(directory.resolve("disabled.jar"), "company-equipment", 1, "equipment.context");
        try (AddonManager manager = AddonManager.load(directory, this::host, Set.of("company-equipment"))) {
            assertTrue(manager.installed().isEmpty());
            assertTrue(manager.operations().isEmpty());
            assertTrue(manager.problems().isEmpty());
            assertFalse(Files.exists(temporary.resolve("data/company-equipment")));
        }
    }

    @Test void corruptPackageAndDuplicateOperationsAreIsolatedWithoutReplacingFirstProvider() throws Exception {
        Path directory = temporary.resolve("installed");
        makePackage(directory.resolve("a-working.jar"), "first", 1, "fixture.ping");
        makePackage(directory.resolve("b-duplicate-operation.jar"), "second", 1, "fixture.ping");
        Files.writeString(directory.resolve("c-invalid.jar"), "not a JAR");
        try (AddonManager manager = AddonManager.load(directory, this::host)) {
            assertEquals(List.of("first"), manager.installed().stream().map(AddonManager.InstalledAddon::id).toList());
            assertEquals(1, manager.operations().size());
            assertEquals(2, manager.problems().size());
            assertTrue(manager.problems().stream().anyMatch(p -> p.contains("Повтор операции")));
            assertTrue(Files.exists(temporary.resolve("data/second/closed")));
        }
    }

    private AddonHost host(String id) {
        return new AddonHost() {
            @Override public Path dataDirectory() { return temporary.resolve("data").resolve(id); }
            @Override public ProjectContext currentProject() { return new ProjectContext(null, null, null, null); }
            @Override public List<DemandSource> demandSources() { return List.of(); }
            @Override public DemandSnapshot readDemand(String sourceId) { throw new UnsupportedOperationException(); }
        };
    }

    private void makePackage(Path jar, String id, int version, String operation) throws IOException {
        Path build = Files.createTempDirectory(temporary, "fixture-");
        Path source = build.resolve("FixtureAddon.java");
        String java = """
                package externalfixture;
                import com.vjstb.ledscheme.addon.*;
                import java.util.*;
                import java.nio.file.*;
                import java.awt.Window;
                public final class FixtureAddon implements AveAddon {
                    private AddonHost host;
                    private int calls;
                    public String id() { return "%s"; }
                    public String title() { return "Fixture addon"; }
                    public int apiVersion() { return %d; }
                    public void initialize(AddonHost host) throws Exception {
                        this.host = host;
                        Files.createDirectories(host.dataDirectory());
                        Files.writeString(host.dataDirectory().resolve("initialized"), "yes");
                    }
                    public void open(Window owner) { }
                    public List<AddonOperation> operations() {
                        return List.of(new AddonOperation("%s", "Ping", "Fixture operation", "read",
                                Map.of("type", "object"), p -> Map.of("count", ++calls)));
                    }
                    public void close() throws Exception {
                        if (host != null) Files.writeString(host.dataDirectory().resolve("closed"), "yes");
                    }
                }
                """.formatted(id, version, operation);
        Files.writeString(source, java, StandardCharsets.UTF_8);
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "Addon package tests need JDK 21");
        assertEquals(0, compiler.run(null, null, null, "-encoding", "UTF-8", "-cp",
                System.getProperty("java.class.path"), "-d", build.toString(), source.toString()));
        Files.createDirectories(jar.getParent());
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(jar))) {
            output.putNextEntry(new JarEntry("externalfixture/FixtureAddon.class"));
            Files.copy(build.resolve("externalfixture/FixtureAddon.class"), output);
            output.closeEntry();
            output.putNextEntry(new JarEntry("META-INF/services/" + AveAddon.class.getName()));
            output.write("externalfixture.FixtureAddon\n".getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
    }
}
