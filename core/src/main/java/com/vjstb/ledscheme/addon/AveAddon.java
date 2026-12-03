package com.vjstb.ledscheme.addon;

import java.awt.Window;
import java.util.List;

/**
 * Contract for an explicitly installed, separately packaged extension.
 * Providers are declared in META-INF/services and never bundled by the host.
 * An addon must keep initialization short; its UI and operations share one instance.
 */
public interface AveAddon extends AutoCloseable {
    int API_VERSION = 1;

    String id();
    String title();
    int apiVersion();
    void initialize(AddonHost host) throws Exception;
    void open(Window owner);
    List<AddonOperation> operations();
    /** Metadata only; readers expose cached values and must not enable monitoring. */
    default List<AddonService> services() { return List.of(); }

    @Override default void close() throws Exception { }
}
