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

    @Test void disableRevokesProjectViewsForgottenByProvider() throws Exception {
        var opened = new java.util.concurrent.atomic.AtomicInteger(); var closed = new java.util.concurrent.atomic.AtomicInteger();
        Path directory = temporary.resolve("view-provider");
        makePackage(directory.resolve("fixture.jar"), "view-owner", 1, "view.read");
        try (var manager = AddonManager.load(directory, id -> viewHost(id, opened, closed))) {
            assertTrue(manager.problems().isEmpty(), manager.problems().toString());
            assertEquals(1, opened.get()); assertEquals(0, closed.get());
            assertTrue(manager.disable("view-owner")); assertEquals(1, closed.get());
        }
        assertEquals(1, closed.get());
    }

    @Test void rejectedProviderReleasesOnlyItsOwnProjectViews() throws Exception {
        var opened = new java.util.concurrent.atomic.AtomicInteger(); var closed = new java.util.concurrent.atomic.AtomicInteger();
        Path directory = temporary.resolve("rejected-view-provider");
        makePackage(directory.resolve("a.jar"), "first", 1, "view.read");
        makePackage(directory.resolve("b.jar"), "second", 1, "view.read");
        try (var manager = AddonManager.load(directory, id -> viewHost(id, opened, closed))) {
            assertEquals(1, manager.installed().size()); assertEquals(1, manager.problems().size());
            assertEquals(2, opened.get()); assertEquals(1, closed.get());
        }
        assertEquals(2, closed.get());
    }

    private AddonHost viewHost(String id, java.util.concurrent.atomic.AtomicInteger opened,
                               java.util.concurrent.atomic.AtomicInteger closed) {
        var base = host(id);
        return new AddonHost() {
            public Path dataDirectory() { return base.dataDirectory(); }
            public ProjectContext currentProject() { return base.currentProject(); }
            public List<DemandSource> demandSources() { return base.demandSources(); }
            public DemandSnapshot readDemand(String source) { return base.readDemand(source); }
            public java.util.Optional<ProjectReadView> projectReadView() {
                opened.incrementAndGet();
                return java.util.Optional.of(new ProjectReadView() {
                    public java.util.concurrent.CompletionStage<Snapshot> readSnapshot(Context expected) {
                        return java.util.concurrent.CompletableFuture.completedFuture(new Snapshot(new Context("fixture", 1), 1,
                                currentProject(), List.of()));
                    }
                    public AutoCloseable subscribeInvalidations(java.util.function.Consumer<Invalidation> callback) { return () -> { }; }
                    public void close() { closed.incrementAndGet(); }
                });
            }
        };
    }

    @Test void realSeparatePackagesShareHostServiceAndDisableRevokesOnlyConsumer() throws Exception {
        Path directory = temporary.resolve("services");
        makeServicePackage(directory.resolve("a.jar"), "publisher", false);
        makeServicePackage(directory.resolve("b.jar"), "consumer", false);
        makeServicePackage(directory.resolve("c.jar"), "other", false);
        try (var manager = AddonManager.load(directory, this::host)) {
            assertTrue(manager.problems().isEmpty(), manager.problems().toString());
            var consumer = manager.installed().stream().filter(a -> a.id().equals("consumer")).findFirst().orElseThrow().instance();
            var retained = consumer.operations().getFirst().handler();
            assertEquals(2, retained.call(Map.of()).get("listeners"));
            assertTrue(manager.disable("consumer"));
            var error = assertThrows(java.util.concurrent.ExecutionException.class, () -> retained.call(Map.of()));
            assertEquals("service_unavailable", ((AddonException) error.getCause()).code());
            var other = manager.operations().stream().filter(o -> o.addonId().equals("other")).findFirst().orElseThrow();
            assertEquals(1, other.operation().handler().call(Map.of()).get("listeners"));
            assertTrue(manager.disable("publisher"));
            assertThrows(java.util.concurrent.ExecutionException.class, () -> other.operation().handler().call(Map.of()));
        }
        Files.delete(directory.resolve("a.jar")); Files.delete(directory.resolve("b.jar")); Files.delete(directory.resolve("c.jar"));
    }

    @Test void failedInitializationReleasesServiceSubscriptionWithoutStoppingPublisher() throws Exception {
        Path directory = temporary.resolve("failed-services");
        makeServicePackage(directory.resolve("a.jar"), "publisher", false);
        makeServicePackage(directory.resolve("b.jar"), "broken", true);
        makeServicePackage(directory.resolve("c.jar"), "consumer", false);
        try (var manager = AddonManager.load(directory, this::host)) {
            assertEquals(1, manager.problems().size()); assertEquals(2, manager.installed().size());
            var consumer = manager.operations().stream().filter(o -> o.addonId().equals("consumer")).findFirst().orElseThrow();
            assertEquals(1, consumer.operation().handler().call(Map.of()).get("listeners"));
        }
        Files.delete(directory.resolve("b.jar"));
    }

    private void makeServicePackage(Path jar, String id, boolean failInitialize) throws IOException {
        Path build = Files.createTempDirectory(temporary, "service-fixture-"); Path source = build.resolve("ServiceFixture.java");
        Files.writeString(source, """
                package externalfixture;
                import com.vjstb.ledscheme.addon.*;
                import java.util.*;
                public final class ServiceFixture implements AveAddon {
                    private AddonServices.Handle handle;
                    private final java.util.concurrent.atomic.AtomicInteger listeners = new java.util.concurrent.atomic.AtomicInteger();
                    public String id() { return "%s"; }
                    public String title() { return id(); }
                    public int apiVersion() { return API_VERSION; }
                    public void open(java.awt.Window owner) { }
                    public void initialize(AddonHost host) {
                        if (!id().equals("publisher")) {
                            handle = host.addonServices().orElseThrow().open("publisher", "cache", 1);
                            handle.subscribe(() -> { });
                        }
                        if (%s) throw new IllegalStateException("Initialize failed after subscribing");
                    }
                    public List<AddonService> services() {
                        return id().equals("publisher") ? List.of(new AddonService("cache", 1, Set.of("snapshot"),
                            (op, input) -> Map.of("listeners", listeners.get()), callback -> {
                                listeners.incrementAndGet(); return () -> listeners.decrementAndGet();
                            })) : List.of();
                    }
                    public List<AddonOperation> operations() {
                        return List.of(new AddonOperation(id()+".read", "Read", "Read cache", "read", Map.of(),
                            p -> handle == null ? Map.of("listeners", listeners.get()) :
                                handle.read("snapshot", Map.of()).toCompletableFuture().get(3, java.util.concurrent.TimeUnit.SECONDS)));
                    }
                }
                """.formatted(id, failInitialize), StandardCharsets.UTF_8);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-encoding", "UTF-8", "-cp",
                System.getProperty("java.class.path"), "-d", build.toString(), source.toString()));
        Files.createDirectories(jar.getParent());
        try (var output = new JarOutputStream(Files.newOutputStream(jar))) {
            output.putNextEntry(new JarEntry("externalfixture/ServiceFixture.class"));
            Files.copy(build.resolve("externalfixture/ServiceFixture.class"), output); output.closeEntry();
            output.putNextEntry(new JarEntry("META-INF/services/" + AveAddon.class.getName()));
            output.write("externalfixture.ServiceFixture\n".getBytes(StandardCharsets.UTF_8)); output.closeEntry();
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
                        host.projectReadView().ifPresent(view -> view.readSnapshot(null));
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
