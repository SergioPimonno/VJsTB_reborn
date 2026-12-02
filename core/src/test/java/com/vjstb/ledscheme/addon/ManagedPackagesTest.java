package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.api.ApiRegistry;
import com.vjstb.ledscheme.api.ApiOperation;
import com.vjstb.ledscheme.api.ApiScope;
import com.vjstb.ledscheme.api.ops.AddonOps;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
import static com.vjstb.ledscheme.addon.ManagedPackageFixtures.*;

/** Metadata preflight must precede class initialization; package stop must revoke
 * retained API handlers and close independent JARs without terminating the JVM. */
class ManagedPackagesTest {
    @TempDir Path temp;
    Path root() throws Exception { return Files.createDirectories(temp.resolve("addons")); }

    @Test void disabledSelectionNeverRunsStaticInitializer() throws Exception {
        Path root = root(); var p = install(root, descriptor("disabled-new", List.of()));
        select(root, new ManagedPackageSet.Selection(p.id(), p.version(), p.platform(), false));
        System.clearProperty("managed.loaded.disabled-new");
        try (var manager = AddonManager.load(root, id -> host(temp.resolve(id)))) {
            assertTrue(manager.installed().isEmpty()); assertTrue(manager.problems().isEmpty());
            assertNull(System.getProperty("managed.loaded.disabled-new")); assertFalse(Files.exists(temp.resolve("disabled-new")));
        }
    }
    @Test void explicitDisabledIdIsAlsoCheckedBeforeClassLoading() throws Exception {
        Path root = root(); var p = install(root, descriptor("flag-disabled", List.of())); select(root, p);
        System.clearProperty("managed.loaded.flag-disabled");
        try (var manager = AddonManager.load(root, id -> host(temp.resolve(id)), Set.of(p.id()))) {
            assertTrue(manager.installed().isEmpty()); assertNull(System.getProperty("managed.loaded.flag-disabled"));
        }
    }
    @Test void missingDependencyIsReportedBeforeConstructor() throws Exception {
        Path root = root(); var p = install(root, descriptor("dependent", List.of(dependency("missing")))); select(root, p);
        System.clearProperty("managed.loaded.dependent");
        try (var manager = AddonManager.load(root, id -> host(temp.resolve(id)))) {
            assertTrue(manager.installed().isEmpty()); assertNull(System.getProperty("managed.loaded.dependent"));
            assertTrue(manager.problems().stream().anyMatch(x -> x.contains("missing")));
        }
    }
    @Test void dependencyCycleDoesNotLoadEitherProvider() throws Exception {
        Path root = root(); var a = install(root, descriptor("cycle-a", List.of(dependency("cycle-b"))));
        var b = install(root, descriptor("cycle-b", List.of(dependency("cycle-a")))); select(root, a, b);
        try (var manager = AddonManager.load(root, id -> host(temp.resolve(id)))) {
            assertTrue(manager.installed().isEmpty()); assertTrue(manager.problems().stream().anyMatch(x -> x.contains("cycle")));
        }
    }
    @Test void payloadTamperIsDetectedBeforeProviderLoads() throws Exception {
        Path root = root(); var p = install(root, descriptor("tampered", List.of())); select(root, p);
        Files.writeString(root.resolve(p.relativeDirectory()).resolve("payload/LICENSE.txt"), "changed");
        System.clearProperty("managed.loaded.tampered");
        try (var manager = AddonManager.load(root, id -> host(temp.resolve(id)))) {
            assertTrue(manager.installed().isEmpty()); assertNull(System.getProperty("managed.loaded.tampered"));
            assertTrue(manager.problems().stream().anyMatch(x -> x.contains("checksum")));
        }
    }
    @Test void disableRevokesOnlyOwnedApiAndRejectsRetainedHandler() throws Exception {
        Path root = root(); var p = install(root, descriptor("lifecycle", List.of())); select(root, p);
        var registry = new ApiRegistry(); var builtin = ApiOperation.op("builtin.read", ApiScope.READ)
                .title("Built-in fixture").description("Must survive addon removal").handler((c, p0) -> Map.of());
        registry.register(builtin);
        try (var manager = AddonManager.load(root, id -> host(temp.resolve(id)))) {
            assertEquals(1, manager.installed().size(), manager.problems().toString());
            var retained = manager.operations().getFirst().operation(); AddonOps.bind(registry, manager);
            assertTrue(registry.contains("fixture.lifecycle")); assertEquals(1, retained.handler().call(Map.of()).get("value"));
            assertTrue(manager.disable("lifecycle")); assertTrue(manager.disable("lifecycle"));
            assertTrue(registry.contains("builtin.read")); assertFalse(registry.contains("fixture.lifecycle"));
            assertThrows(AddonException.class, () -> retained.handler().call(Map.of()));
            assertTrue(Files.exists(temp.resolve("lifecycle/closed"))); assertTrue(manager.uiInstalled().isEmpty());
        }
        Path jar = root.resolve(p.relativeDirectory()).resolve("payload/provider.jar");
        Files.move(jar, jar.resolveSibling("closed.jar")); // Windows cannot move an open classloader's JAR.
    }
    @Test void disablingProviderStopsRequiredDependentFirst() throws Exception {
        Path root = root(); var a = install(root, descriptor("provider", List.of()));
        var b = install(root, descriptor("consumer", List.of(dependency("provider")))); select(root, b, a);
        try (var manager = AddonManager.load(root, id -> host(temp.resolve(id)))) {
            assertEquals(List.of("provider", "consumer"), manager.installed().stream().map(AddonManager.InstalledAddon::id).toList());
            assertTrue(manager.disable("provider")); assertTrue(manager.installed().isEmpty());
            assertTrue(Files.exists(temp.resolve("consumer/closed"))); assertTrue(Files.exists(temp.resolve("provider/closed")));
        }
    }
    @Test void descriptorRejectsUnsafePathsAndNumericStringCoercion() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> PackageDescriptor.validPath("../escape.jar"));
        assertThrows(IllegalArgumentException.class, () -> PackageDescriptor.validPath("C:/escape.jar"));
        assertThrows(IllegalArgumentException.class, () -> PackageDescriptor.validPath("libs/CON.jar"));
        assertThrows(IllegalArgumentException.class, () -> PackageDescriptor.validPath("libs./provider.jar"));
        assertThrows(IllegalArgumentException.class, () -> new PackageDescriptor.Range("1.10.0", "1.2.0"));
        String json = PackageDescriptor.JSON.writeValueAsString(descriptor("strict", List.of()));
        assertThrows(Exception.class, () -> PackageDescriptor.JSON.readValue(json.replace("\"schemaVersion\":1", "\"schemaVersion\":\"1\""), PackageDescriptor.class));
        assertThrows(Exception.class, () -> PackageDescriptor.JSON.readValue(json.replaceFirst("\\{", "{\"unexpected\":true,"), PackageDescriptor.class));
    }
    @Test void oldApiOneHostDoesNotNeedToImplementManagedResources() {
        assertTrue(host(temp).managedPackages().isEmpty());
    }
    @Test void managedBridgeForwardsProjectViewAndRevokesItsModelListenerOnDisable() throws Exception {
        var app = new com.vjstb.ledscheme.service.AppModel(new com.vjstb.ledscheme.store.WorkspaceStore(temp.resolve("workspace.json").toFile()));
        int before = ProjectReadViewTest.listeners(app);
        Path root = root(); var p = install(root, descriptor("context-owner", List.of())); select(root, p);
        try (var manager = AddonManager.load(root, id -> new ModelAddonHost(app, temp.resolve(id)))) {
            assertEquals(1, manager.installed().size(), manager.problems().toString());
            assertEquals(true, manager.operations().getFirst().operation().handler().call(Map.of()).get("projectView"));
            assertEquals(before + 1, ProjectReadViewTest.listeners(app));
            assertTrue(manager.disable("context-owner"));
            assertEquals(before, ProjectReadViewTest.listeners(app));
        }
    }
}
