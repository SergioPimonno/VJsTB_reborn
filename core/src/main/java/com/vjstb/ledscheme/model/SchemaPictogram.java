package com.vjstb.ledscheme.model;

import java.util.List;

/** Visual cable endpoint without sockets. Excluded from equipment lists and network inventory. */
public class SchemaPictogram {
    public static final List<String> ICONS = List.of("access-point-network", "cctv", "laptop",
            "microphone-outline", "monitor", "projector", "router-network", "server", "speaker",
            "television", "video-input-antenna", "video-input-hdmi", "video-outline", "video-switch-outline");
    public String iconId = "monitor";
    public int color = 0xff236b96;
    public SchemaPictogram copy() {
        SchemaPictogram result = new SchemaPictogram(); result.iconId = iconId; result.color = color; return result;
    }
}
