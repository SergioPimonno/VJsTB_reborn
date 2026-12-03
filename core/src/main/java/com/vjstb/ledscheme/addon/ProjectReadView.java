package com.vjstb.ledscheme.addon;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/** Read-only, asynchronous project context. No AppModel, Engine or vendor classes
 * cross the package boundary. Callbacks are short invalidations, not telemetry;
 * consumers schedule their own work and must never block the UI thread. */
public interface ProjectReadView extends AutoCloseable {
    record Context(String hostSessionId, long generation) {
        public Context {
            Objects.requireNonNull(hostSessionId);
            if (hostSessionId.isBlank() || generation < 1) throw new IllegalArgumentException("Invalid context");
        }
    }
    record Sheet(String id, String name, String kind) { }
    /** A project reference is not a confirmed physical device identity. */
    record DeviceReference(String sourceKind, String sourceId, String linkedSchemaNodeId,
                           String deviceTypeId, String controllerInstanceId, String sheetId,
                           String label, String kind, List<PortGroup> ports, List<NetworkBinding> networks) {
        public DeviceReference { ports = List.copyOf(ports); networks = List.copyOf(networks); }
    }
    /** Declared groups stay grouped; counts do not allocate one entry per socket.
     * UNKNOWN role is not inferred from a connector shape such as RJ45.
     * null count means unavailable/invalid project data, not zero sockets. */
    record PortGroup(String sourceId, String cardId, String label, String connector,
                     String direction, String role, Integer count) { }
    record NetworkBinding(String sourceId, String networkId, String address, String subnetMask,
                          String gateway, List<Integer> ports, boolean allPorts) {
        public NetworkBinding { ports = List.copyOf(ports); }
    }
    record Snapshot(Context context, long revision, AddonHost.ProjectContext project, List<Sheet> sheets,
                    List<DeviceReference> devices) {
        public Snapshot {
            Objects.requireNonNull(context); Objects.requireNonNull(project); sheets = List.copyOf(sheets); devices = List.copyOf(devices);
        }
        /** Preserve the first context-only SDK constructor for existing binaries. */
        public Snapshot(Context context, long revision, AddonHost.ProjectContext project, List<Sheet> sheets) {
            this(context, revision, project, sheets, List.of());
        }
    }
    record Invalidation(Context context, long revision) { }
    /** null expected obtains the initial context. A different epoch/generation
     * fails with context_changed instead of silently returning another scene. */
    CompletionStage<Snapshot> readSnapshot(Context expected);
    AutoCloseable subscribeInvalidations(Consumer<Invalidation> callback);
    @Override void close();
}
