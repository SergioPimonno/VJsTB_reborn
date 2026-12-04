package com.vjstb.ledscheme.addon;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/** Revokes resources requested by this provider even if it forgets to close them
 * or fails during initialize. Existing demand/checklist behavior is delegated. */
final class ScopedAddonHost implements AddonHost, AutoCloseable {
    private final AddonHost delegate;
    private final AddonServiceDirectory.Client services;
    private final Set<OwnedView> views = new HashSet<>();
    private volatile boolean closed;
    ScopedAddonHost(AddonHost delegate) { this(delegate, null); }
    ScopedAddonHost(AddonHost delegate, AddonServiceDirectory.Client services) {
        this.delegate = Objects.requireNonNull(delegate); this.services = services;
    }
    public Optional<AddonServices> addonServices() {
        if (closed) throw new AddonException("module_disabled", "Addon is stopped");
        return Optional.ofNullable(services);
    }
    public Path dataDirectory() { return delegate.dataDirectory(); }
    public List<PackageResource> managedPackages() { return delegate.managedPackages(); }
    public String equipmentChecklistJson() { return delegate.equipmentChecklistJson(); }
    public ProjectContext currentProject() { return delegate.currentProject(); }
    public List<DemandSource> demandSources() { return delegate.demandSources(); }
    public DemandSnapshot readDemand(String id) { return delegate.readDemand(id); }
    public synchronized Optional<ProjectReadView> projectReadView() {
        if (closed) throw new AddonException("module_disabled", "Addon is stopped");
        if (views.size() >= 32) throw new AddonException("resource_limit", "Too many project views");
        return delegate.projectReadView().map(view -> { var owned = new OwnedView(view); views.add(owned); return owned; });
    }
    private final class OwnedView implements ProjectReadView {
        private final ProjectReadView delegate;
        private volatile boolean released;
        OwnedView(ProjectReadView delegate) { this.delegate = delegate; }
        private void check() { if (released || closed) throw new AddonException("module_disabled", "Addon is stopped"); }
        public CompletionStage<Snapshot> readSnapshot(Context expected) {
            try { check(); return delegate.readSnapshot(expected).thenApply(value -> { check(); return value; }); }
            catch (RuntimeException failure) { return java.util.concurrent.CompletableFuture.failedFuture(failure); }
        }
        public CompletionStage<NetworkPreview> renderNetwork(Context expected, int maxWidth, int maxHeight) {
            try { check(); return delegate.renderNetwork(expected, maxWidth, maxHeight).thenApply(value -> { check(); return value; }); }
            catch (RuntimeException failure) { return java.util.concurrent.CompletableFuture.failedFuture(failure); }
        }
        public CompletionStage<ProjectDiagrams.Catalog> readDiagramCatalog(Context expected,long expectedRevision) {
            try{check();return delegate.readDiagramCatalog(expected,expectedRevision).thenApply(value->{check();return value;});}
            catch(RuntimeException failure){return java.util.concurrent.CompletableFuture.failedFuture(failure);}
        }
        public CompletionStage<ProjectDiagrams.Preview> renderDiagram(Context expected,long expectedRevision,ProjectDiagrams.Key key,int width,int height) {
            try{check();return delegate.renderDiagram(expected,expectedRevision,key,width,height).thenApply(value->{check();return value;});}
            catch(RuntimeException failure){return java.util.concurrent.CompletableFuture.failedFuture(failure);}
        }
        public CompletionStage<SignalTopology> readSignalTopology(Context expected, long expectedRevision) {
            try { check(); return delegate.readSignalTopology(expected, expectedRevision).thenApply(value -> { check(); return value; }); }
            catch (RuntimeException failure) { return java.util.concurrent.CompletableFuture.failedFuture(failure); }
        }
        public CompletionStage<ProjectImages.Catalog> readImageCatalog(Context expected, long expectedRevision) {
            try { check(); return delegate.readImageCatalog(expected, expectedRevision).thenApply(value -> { check(); return value; }); }
            catch (RuntimeException failure) { return java.util.concurrent.CompletableFuture.failedFuture(failure); }
        }
        public CompletionStage<ProjectImages.Catalog> readWiringImageCatalog(Context expected, long expectedRevision) {
            try { check(); return delegate.readWiringImageCatalog(expected, expectedRevision).thenApply(value -> { check(); return value; }); }
            catch (RuntimeException failure) { return java.util.concurrent.CompletableFuture.failedFuture(failure); }
        }
        public CompletionStage<ProjectImages.Preview> renderImage(Context expected, long expectedRevision, ProjectImages.Key key, int maxWidth, int maxHeight) {
            try { check(); return delegate.renderImage(expected, expectedRevision, key, maxWidth, maxHeight).thenApply(value -> { check(); return value; }); }
            catch (RuntimeException failure) { return java.util.concurrent.CompletableFuture.failedFuture(failure); }
        }
        public CompletionStage<ProjectImages.Export> exportImage(Context expected, long expectedRevision, ProjectImages.Key key, Path target,
                boolean allowCrop, java.util.function.BooleanSupplier cancelled) {
            try { check(); return delegate.exportImage(expected, expectedRevision, key, target, allowCrop, cancelled).thenApply(value -> { check(); return value; }); }
            catch (RuntimeException failure) { return java.util.concurrent.CompletableFuture.failedFuture(failure); }
        }
        public AutoCloseable subscribeInvalidations(Consumer<Invalidation> callback) {
            Objects.requireNonNull(callback); check();
            return delegate.subscribeInvalidations(value -> { if (!released && !closed) callback.accept(value); });
        }
        public void close() {
            synchronized (ScopedAddonHost.this) { if (released) return; released = true; views.remove(this); }
            delegate.close();
        }
    }
    public void close() {
        List<OwnedView> remaining;
        synchronized (this) { if (closed) return; closed = true; remaining = List.copyOf(views); }
        RuntimeException failure = null;
        if (services != null) try { services.close(); } catch (RuntimeException problem) { failure = problem; }
        for (var view : remaining) try { view.close(); }
        catch (RuntimeException problem) { if (failure == null) failure = problem; else failure.addSuppressed(problem); }
        if (failure != null) throw failure;
    }
}
