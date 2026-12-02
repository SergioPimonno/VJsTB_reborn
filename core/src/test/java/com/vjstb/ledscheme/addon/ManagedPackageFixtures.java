package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.AppInfo;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.ToolProvider;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Real separately compiled providers expose premature class initialization and locked JARs. */
final class ManagedPackageFixtures {
    static final PackageDescriptor.Platform PORTABLE = new PackageDescriptor.Platform("any", "any");
    static PackageDescriptor descriptor(String id, List<PackageDescriptor.Dependency> dependencies) {
        return new PackageDescriptor(1, id, "0.0.0", "addon",
                new PackageDescriptor.Host(new PackageDescriptor.ApiRange(1, 2), 21, List.of("packages.v1"),
                        List.of(AppInfo.VERSION), List.of("ave", "avm", "custom")), List.of(PORTABLE),
                new PackageDescriptor.Entry("ave-addon-v1", "fixture.Provider", "provider.jar", List.of(), true),
                dependencies, List.of(), List.of("filesystem.private"));
    }
    static PackageDescriptor.Dependency dependency(String id) {
        return new PackageDescriptor.Dependency(id, new PackageDescriptor.Range("0.0.0", "0.0.1"), false);
    }
    static ManagedPackageSet.Selection install(Path root, PackageDescriptor descriptor) throws Exception {
        var selection = new ManagedPackageSet.Selection(descriptor.id(), descriptor.version(), PORTABLE, true);
        Path version = root.resolve(selection.relativeDirectory()); Path payload = version.resolve("payload");
        Files.createDirectories(payload);
        Path source = Files.createTempDirectory(root.getParent(), "provider-src-");
        Path javaFile = source.resolve("Provider.java");
        Files.writeString(javaFile, """
                package fixture;
                import com.vjstb.ledscheme.addon.*;
                import java.util.*;
                import java.nio.file.*;
                public class Provider implements AveAddon {
                  static { System.setProperty("managed.loaded.%s", "yes"); }
                  private AddonHost host;
                  private ProjectReadView view;
                  public String id() { return "%s"; }
                  public String title() { return "Managed fixture"; }
                  public int apiVersion() { return 1; }
                  public void initialize(AddonHost host) {
                    this.host=host; view=host.projectReadView().orElse(null);
                    if(view!=null) view.readSnapshot(null);
                  }
                  public void open(java.awt.Window owner) { }
                  public List<AddonOperation> operations() { return List.of(new AddonOperation(
                    "fixture.%s", "Fixture", "Fixture read", "read", Map.of("type", "object"),
                    p -> Map.of("value", 1, "resources", host.managedPackages().size(), "projectView", view!=null))); }
                  public void close() throws Exception {
                    Files.createDirectories(host.dataDirectory());
                    Files.writeString(host.dataDirectory().resolve("closed"), "yes");
                  }
                }
                """.formatted(descriptor.id(), descriptor.id(), descriptor.id().replace("-", "")));
        String cp = Path.of(AveAddon.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "--release", "21", "-classpath", cp, "-d", source.toString(), javaFile.toString()));
        try (var jar = new JarOutputStream(Files.newOutputStream(payload.resolve("provider.jar")))) {
            jar.putNextEntry(new JarEntry("fixture/Provider.class")); Files.copy(source.resolve("fixture/Provider.class"), jar); jar.closeEntry();
            jar.putNextEntry(new JarEntry("META-INF/services/" + AveAddon.class.getName()));
            jar.write("fixture.Provider\n".getBytes(java.nio.charset.StandardCharsets.UTF_8)); jar.closeEntry();
        }
        Files.writeString(payload.resolve("LICENSE.txt"), "Test fixture, generated locally.");
        PackageDescriptor.JSON.writeValue(payload.resolve("package.json").toFile(), descriptor);
        List<PackageAsset.FileEntry> inventory = new ArrayList<>();
        for (String file : List.of("provider.jar", "package.json", "LICENSE.txt")) {
            Path p = payload.resolve(file); inventory.add(new PackageAsset.FileEntry(file, Files.size(p), PackageAsset.sha256(p)));
        }
        var asset = new PackageAsset(1, descriptor.id(), descriptor.version(), PORTABLE,
                new PackageAsset.Archive("test.zip", "0".repeat(64), 1,
                        inventory.stream().mapToLong(PackageAsset.FileEntry::bytes).sum(), List.of()), inventory,
                List.of(new PackageAsset.License("Local fixture", "LICENSE.txt", "verified")));
        PackageDescriptor.JSON.writeValue(version.resolve("asset.json").toFile(), asset);
        return selection;
    }
    static void select(Path root, ManagedPackageSet.Selection... selections) throws Exception {
        Files.createDirectories(root.resolve("package-state"));
        PackageDescriptor.JSON.writeValue(root.resolve("package-state/active-set.json").toFile(),
                new ManagedPackageSet.Generation(1, "test", List.of(selections)));
    }
    static AddonHost host(Path data) {
        return new AddonHost() {
            public Path dataDirectory() { return data; }
            public ProjectContext currentProject() { return new ProjectContext(null, null, null, null); }
            public List<DemandSource> demandSources() { return List.of(); }
            public DemandSnapshot readDemand(String id) { throw new UnsupportedOperationException(); }
        };
    }
}
