package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.formdev.flatlaf.extras.FlatSVGIcon;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

/**
 * The whole bundled Lucide set must really draw: a button of a theme may name any of its icons, and an icon that the SVG
 * loader cannot read would show as an empty square. Every file is loaded and painted (the set is small files, about a
 * second in all), so a broken file in a future update of the set is caught here and not by a user.
 */
class BundledIconsTest {
    @Test
    void everyIconOfTheSetLoadsAndPaintsSomething() throws Exception {
        JsonNode names;
        try (var in = BundledIconsTest.class.getResourceAsStream("/icons/lucide/index.json")) {
            names = new ObjectMapper().readTree(in);
        }
        assertTrue(names.size() > 1500);
        var empty = new java.util.ArrayList<String>();
        for (JsonNode n : names) {
            var icon = new FlatSVGIcon("icons/lucide/" + n.asText() + ".svg", 16, 16);
            assertTrue(icon.hasFound(), n.asText() + " is not found");
            var image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
            var g = image.createGraphics();
            icon.paintIcon(null, g, 0, 0);
            g.dispose();
            boolean any = false;
            for (int y = 0; y < 16 && !any; y++) for (int x = 0; x < 16 && !any; x++) any = (image.getRGB(x, y) >>> 24) != 0;
            if (!any) empty.add(n.asText());
        }
        assertEquals(0, empty.size(), "icons that paint nothing: " + empty);
    }

    @Test
    void aButtonNodeShowsAnIconFromTheFullSet() {
        assertTrue(ShellIcons.of("a-arrow-down", 16).getIconWidth() == 16);
        assertTrue(ShellIcons.of("zoom-in", 16).getIconWidth() == 16);
    }
}
