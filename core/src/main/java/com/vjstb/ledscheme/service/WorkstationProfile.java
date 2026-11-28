package com.vjstb.ledscheme.service;

import java.util.Set;

/** Installed workflow and its indispensable tools; independent of optional feature choices. */
public enum WorkstationProfile {
    CUSTOM("custom", Set.of()),
    MANAGER("manager", Set.of("structure", "vehicle")),
    ENGINEER("engineer", Set.of("wiring", "masks", "scene3d", "structure", "receivers", "vehicle"));

    private final String id;
    private final Set<String> required;
    WorkstationProfile(String id, Set<String> required) { this.id = id; this.required = required; }
    public String id() { return id; }
    /** Engineering tools are not offered by AVM; external addons keep their own availability. */
    public boolean offers(String module) {
        return this != MANAGER || !Set.of("wiring", "masks", "scene3d", "receivers",
                "planner", "content_preview", "theme_designer", "agent_visualizer").contains(module);
    }
    public boolean requires(String module) { return required.contains(module); }
    public static WorkstationProfile fromId(String id) {
        for (var profile : values()) if (profile.id.equals(id)) return profile;
        return CUSTOM; // Legacy installations retain their explicitly chosen modules.
    }
}
