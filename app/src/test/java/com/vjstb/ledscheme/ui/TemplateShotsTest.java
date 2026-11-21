package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.net.NetCodec;
import java.io.File;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Dev helper, off by default: renders the bundled templates to PNG for a side-by-side look with the mockups. */
class TemplateShotsTest {
    @Test
    void render() throws Exception {
        String dir = System.getProperty("template.shots");
        Assumptions.assumeTrue(dir != null);
        com.formdev.flatlaf.FlatDarkLaf.setup();
        var specs = Map.of(
                "pult", Map.of("background", "#14161A", "surface", "#1C1F24", "text", "#D9DDE3", "accent", "#7ED957"),
                "objects", Map.of("background", "#16171B", "surface", "#202228", "text", "#E9EAEE", "accent", "#FF6B9A"));
        for (var e : specs.entrySet()) {
            try (var in = TemplateShotsTest.class.getResourceAsStream("/net/" + e.getKey() + ".net.json")) {
                var root = NetCodec.parse(new ObjectMapper().readTree(in));
                for (String stage : new String[] {"setup", "power"}) {
                    var r = NetDesignPreview.render(root, e.getValue(), 1192, 760, stage);
                    javax.imageio.ImageIO.write(r.image(), "png", new File(dir, e.getKey() + "_" + stage + ".png"));
                }
            }
        }
    }
}
