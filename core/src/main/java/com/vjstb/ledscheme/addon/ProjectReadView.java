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
    record Snapshot(Context context, long revision, AddonHost.ProjectContext project, List<Sheet> sheets) {
        public Snapshot {
            Objects.requireNonNull(context); Objects.requireNonNull(project); sheets = List.copyOf(sheets);
        }
    }
    record Invalidation(Context context, long revision) { }
    /** null expected obtains the initial context. A different epoch/generation
     * fails with context_changed instead of silently returning another scene. */
    CompletionStage<Snapshot> readSnapshot(Context expected);
    AutoCloseable subscribeInvalidations(Consumer<Invalidation> callback);
    @Override void close();
}
