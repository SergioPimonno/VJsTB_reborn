package com.vjstb.ledscheme.api;

/** App-provided operation groups (rendering/export) without a core -> Swing UI dependency. */
public interface ApiExtension {
    void register(ApiRegistry registry);
}
