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
        /** Coalesced best-effort invalidations outside EDT. Recover any missed
         * notification by reading a complete snapshot; callbacks must be short. */
        AutoCloseable subscribe(Runnable invalidated);
        @Override void close();
    }
}
