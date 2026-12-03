package com.vjstb.ledscheme.addon;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionStage;

/** Narrow local bridge, independent of HTTP/MCP scopes and private classloaders. */
public interface AddonServices {
    record Descriptor(String publisherId, String name, int major, String generation, Set<String> operations) {
        public Descriptor { operations = Set.copyOf(operations); }
    }
    Handle open(String publisherId, String name, int major);
    interface Handle extends AutoCloseable {
        Descriptor descriptor();
        /** Completion handlers run on bounded host workers and must be short;
         * use an asynchronous continuation for expensive work. Closing the
         * handle cancels its pending reads. */
        CompletionStage<Map<String,Object>> read(String operation, Map<String,Object> input);
        /** Explicit resource acquisition, never called by read/open/subscribe.
         * The host revokes the resource on owner or publisher close, including
         * late acquisitions after a timeout. Release may perform bounded cleanup:
         * call close() on a worker, not EDT. Failed cleanup is reported to caller. */
        default CompletionStage<AutoCloseable> retain(Map<String,Object> input) {
            return java.util.concurrent.CompletableFuture.failedFuture(new AddonException("service_read_only", "Resource leases unavailable"));
        }
        /** Coalesced best-effort invalidations outside EDT. Recover any missed
         * notification by reading a complete snapshot; callbacks must be short. */
        AutoCloseable subscribe(Runnable invalidated);
        @Override void close();
    }
}
