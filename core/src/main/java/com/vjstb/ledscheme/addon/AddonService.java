package com.vjstb.ledscheme.addon;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Local read-only service. Metadata/subscription must be short and do no I/O.
 * Readers return cached JSON-compatible values; opening/reading never enables
 * monitoring. An optional, separately invoked retainer grants a scoped resource
 * lease. Acquisition and cleanup must be bounded; reads remain side-effect free.
 * The host supplies the authenticated publisher identity. */
public record AddonService(String name, int major, Set<String> operations, Reader reader, Invalidations invalidations, Retainer retainer) {
    /** Binary/source compatible constructor for read-only publishers. */
    public AddonService(String name, int major, Set<String> operations, Reader reader, Invalidations invalidations) {
        this(name, major, operations, reader, invalidations, null);
    }
    public AddonService {
        if (name == null || !name.matches("[a-z][a-z0-9._-]{0,63}") || major < 1)
            throw new IllegalArgumentException("Invalid service identity");
        operations = Set.copyOf(operations);
        if (operations.isEmpty() || operations.size() > 64 || operations.stream().anyMatch(s -> !s.matches("[a-z][a-zA-Z0-9._-]{0,63}")))
            throw new IllegalArgumentException("Invalid read operations");
        Objects.requireNonNull(reader); Objects.requireNonNull(invalidations);
    }
    @FunctionalInterface public interface Reader { Map<String,Object> read(String operation, Map<String,Object> input) throws Exception; }
    @FunctionalInterface public interface Invalidations { AutoCloseable subscribe(Runnable invalidated) throws Exception; }
    @FunctionalInterface public interface Retainer { AutoCloseable retain(Map<String,Object> input) throws Exception; }
}
