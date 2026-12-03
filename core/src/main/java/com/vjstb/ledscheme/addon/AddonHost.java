package com.vjstb.ledscheme.addon;

import java.nio.file.Path;
import java.util.List;

/**
 * Narrow read-only bridge to AVE_TB. No internal AppModel object crosses the JAR
 * boundary, so an addon cannot depend on the host's project serialization format.
 * Project reads are marshalled to the UI thread by the host implementation.
 */
public interface AddonHost {
    /** Private persistent directory for this addon, not the installation directory. */
    Path dataDirectory();
    /** Verified optional payloads for this package only. Old API-1 addons/hosts remain compatible. */
    default List<PackageResource> managedPackages() { return List.of(); }
    record PackageResource(String id, String version, String kind, Path directory,
                           String entryClass, List<Path> classpath) {
        public PackageResource { classpath = List.copyOf(classpath); }
    }
    /** Optional server questionnaire; old hosts/addons keep working through this default. */
    default String equipmentChecklistJson() { return null; }
    /** Optional asynchronous project context; the addon owns and closes each view.
     * Old API-1 hosts remain usable without this capability. No polling starts here. */
    default java.util.Optional<ProjectReadView> projectReadView() { return java.util.Optional.empty(); }
    /** Owner-scoped local read services; old hosts support no cross-package bridge. */
    default java.util.Optional<AddonServices> addonServices() { return java.util.Optional.empty(); }
    ProjectContext currentProject();
    List<DemandSource> demandSources();
    DemandSnapshot readDemand(String sourceId);

    record ProjectContext(String projectId, String projectName, String sceneId, String sceneName) { }
    record DemandSource(String id, String title, String projectId, String sceneId) { }
    record DemandLine(String sourceKey, String label, int quantity, String unit, List<String> sourceIds) {
        public DemandLine { sourceIds = List.copyOf(sourceIds); }
    }
    record DemandSnapshot(String projectId, String sceneId, String scope,
                          List<DemandLine> lines, List<String> warnings) {
        public DemandSnapshot {
            lines = List.copyOf(lines);
            warnings = List.copyOf(warnings);
        }
    }
}
