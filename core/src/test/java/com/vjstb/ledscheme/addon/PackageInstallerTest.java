package com.vjstb.ledscheme.addon;

import static com.vjstb.ledscheme.addon.ManagedPackageFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Local real ZIP transactions, without provider initialization or external services. */
class PackageInstallerTest {
    @TempDir Path temp;
    private PackageInstaller.Input archive(String id, List<PackageDescriptor.Dependency> deps) throws Exception {
        Path source = Files.createTempDirectory(temp, "source-");
        var selection = install(source, descriptor(id, deps));
        Path version = source.resolve(selection.relativeDirectory()), payload = version.resolve("payload");
        var asset = PackageAsset.read(version.resolve("asset.json")); Path zip = source.resolve(id + ".zip");
        try (var out = new ZipOutputStream(Files.newOutputStream(zip))) {
            for (var entry : asset.inventory()) { out.putNextEntry(new ZipEntry(entry.path()));
                Files.copy(payload.resolve(entry.path()), out); out.closeEntry(); }
        }
        asset = new PackageAsset(1, id, "0.0.0", PORTABLE,
                new PackageAsset.Archive(id + ".zip", PackageAsset.sha256(zip), Files.size(zip), asset.archive().unpackedBytes(), List.of()),
                asset.inventory(), asset.licenses());
        Path metadata = source.resolve("asset.json"); PackageDescriptor.JSON.writeValue(metadata.toFile(), asset);
        return new PackageInstaller.Input(zip, metadata);
    }
    private ManagedPackageSet.Generation current(Path root) throws Exception {
        return PackageDescriptor.readJson(root.resolve("package-state/active-set.json"), ManagedPackageSet.Generation.class);
    }
    @Test void installsCompleteDependencySetAtomicallyWithoutLoadingProviders() throws Exception {
        Path root = temp.resolve("installed");
        var engine = archive("provider", List.of()); var client = archive("consumer", List.of(dependency("provider")));
        System.clearProperty("managed.loaded.provider"); System.clearProperty("managed.loaded.consumer");
        var result = PackageInstaller.install(root, List.of(client, engine));
        assertEquals(result, current(root)); assertEquals(2, ManagedPackageSet.load(root, Set.of()).ordered().size());
        assertNull(System.getProperty("managed.loaded.provider")); assertNull(System.getProperty("managed.loaded.consumer"));
        assertTrue(PackageInstaller.rollback(root).packages().isEmpty());
        assertEquals(result, PackageInstaller.rollback(root));
    }
    @Test void missingDependencyLeavesActiveGenerationUnchanged() throws Exception {
        Path root = temp.resolve("installed"); var good = PackageInstaller.install(root, List.of(archive("existing", List.of())));
        var client = archive("consumer", List.of(dependency("absent")));
        assertThrows(IllegalArgumentException.class, () -> PackageInstaller.install(root, List.of(client)));
        assertEquals(good, current(root)); assertEquals(1, ManagedPackageSet.load(root, Set.of()).ordered().size());
    }
    @Test void checksumFailureDoesNotCreateActiveSet() throws Exception {
        var input = archive("corrupt", List.of()); Files.write(input.archive(), new byte[]{1, 2, 3});
        Path root = temp.resolve("installed");
        assertThrows(IllegalArgumentException.class, () -> PackageInstaller.install(root, List.of(input)));
        assertFalse(Files.exists(root.resolve("package-state/active-set.json")));
    }
    @Test void rejectsTraversalEvenWithCorrectArchiveHash() throws Exception {
        var input = archive("traversal", List.of()); var old = PackageAsset.read(input.asset());
        try (var out = new ZipOutputStream(Files.newOutputStream(input.archive()))) {
            out.putNextEntry(new ZipEntry("../escaped.txt")); out.write(42); out.closeEntry();
        }
        var malicious = new PackageAsset(1, old.packageId(), old.version(), old.platform(),
                new PackageAsset.Archive("traversal.zip", PackageAsset.sha256(input.archive()), Files.size(input.archive()), old.archive().unpackedBytes(), List.of()),
                old.inventory(), old.licenses());
        PackageDescriptor.JSON.writeValue(input.asset().toFile(), malicious);
        assertThrows(IllegalArgumentException.class, () -> PackageInstaller.install(temp.resolve("installed"), List.of(input)));
        try (var files = Files.walk(temp)) { assertFalse(files.anyMatch(p -> p.getFileName().toString().equals("escaped.txt"))); }
    }
    @Test void disableRequiresCascadeAndRollbackRestoresBoth() throws Exception {
        Path root = temp.resolve("installed");
        var original = PackageInstaller.install(root, List.of(archive("provider", List.of()), archive("consumer", List.of(dependency("provider")))));
        assertThrows(IllegalArgumentException.class, () -> PackageInstaller.select(root, "provider", false, false));
        assertEquals(original, current(root));
        var disabled = PackageInstaller.select(root, "provider", false, true);
        assertTrue(disabled.packages().stream().noneMatch(ManagedPackageSet.Selection::enabled));
        assertEquals(original, PackageInstaller.rollback(root));
    }
    @Test void sameVersionCannotBeReplacedWithDifferentBytes() throws Exception {
        Path root = temp.resolve("installed"); var one = archive("immutable", List.of());
        var old = PackageInstaller.install(root, List.of(one));
        var asset = PackageAsset.read(one.asset());
        // A semantically identical payload but different ZIP container must receive a new version too.
        Files.write(one.archive(), new byte[]{0}, StandardOpenOption.APPEND);
        PackageDescriptor.JSON.writeValue(one.asset().toFile(), new PackageAsset(1, asset.packageId(), asset.version(), PORTABLE,
                new PackageAsset.Archive("immutable.zip", PackageAsset.sha256(one.archive()), Files.size(one.archive()), asset.archive().unpackedBytes(), List.of()), asset.inventory(), asset.licenses()));
        assertThrows(IllegalArgumentException.class, () -> PackageInstaller.install(root, List.of(one)));
        assertEquals(old, current(root));
    }
    @Test void interruptedBeforeActivationRestoresPreviousPointer() throws Exception {
        Path root = temp.resolve("installed"); var first = PackageInstaller.install(root, List.of(archive("provider", List.of())));
        var disabled = PackageInstaller.select(root, "provider", false, false);
        Path state = root.resolve("package-state");
        // Simulate process interruption after previous-set changed, before active-set changed.
        PackageDescriptor.JSON.writeValue(state.resolve("previous-set.json").toFile(), disabled);
        PackageDescriptor.JSON.writeValue(state.resolve("pending.json").toFile(), new PackageInstaller.Pending(disabled.generation(), "never-activated", first));
        assertEquals(first, PackageInstaller.rollback(root)); assertFalse(Files.exists(state.resolve("pending.json")));
    }
    @Test void removalRequiresCascadeForDisabledConsumersAndRestoresExactGeneration() throws Exception {
        Path root=temp.resolve("installed");
        PackageInstaller.install(root,List.of(archive("provider",List.of()),archive("consumer",List.of(dependency("provider"))),archive("independent",List.of())));
        var original=PackageInstaller.select(root,"consumer",false,false);
        assertThrows(IllegalArgumentException.class,()->PackageInstaller.remove(root,"provider",false));assertEquals(original,current(root));
        var removed=PackageInstaller.remove(root,"provider",true);
        assertEquals(List.of("independent"),removed.packages().stream().map(ManagedPackageSet.Selection::id).toList());
        assertEquals(original,PackageInstaller.rollback(root));
        for(var item:original.packages())assertTrue(Files.isRegularFile(root.resolve(item.relativeDirectory()).resolve("payload/package.json")));
    }
    @Test void removingLastPackageLeavesNoRuntimeButPreservesPrivateDataAndAllowsReinstall() throws Exception {
        Path root=temp.resolve("installed");var input=archive("standalone",List.of());PackageInstaller.install(root,List.of(input));
        Path data=root.resolve("private-data/sentinel");Files.createDirectories(data.getParent());Files.writeString(data,"preserve");
        assertTrue(PackageInstaller.remove(root,"standalone",false).packages().isEmpty());
        assertTrue(ManagedPackageSet.load(root,Set.of()).ordered().isEmpty());assertEquals("preserve",Files.readString(data));
        assertEquals(1,PackageInstaller.install(root,List.of(input)).packages().size());
    }
    @Test void invalidRemovalDoesNotChangeSelection() throws Exception {
        Path root=temp.resolve("installed");var original=PackageInstaller.install(root,List.of(archive("standalone",List.of())));
        assertThrows(IllegalArgumentException.class,()->PackageInstaller.remove(root,"missing",true));
        assertThrows(IllegalArgumentException.class,()->PackageInstaller.main(new String[]{root.toString(),"remove","standalone","typo"}));
        assertEquals(original,current(root));
    }
}
