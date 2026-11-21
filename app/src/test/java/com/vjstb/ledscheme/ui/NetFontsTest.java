package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** The bundled fonts load, and the style value is checked by the codec. */
class NetFontsTest {
    @Test
    void bundledFontsLoad() {
        assertNotNull(NetFonts.get("rubik", false));
        assertEquals("Fira Sans Condensed", NetFonts.get("fira", false).getFamily());
        assertNotNull(NetFonts.get("fira", true));
        assertNull(NetFonts.get("comic", false));
    }

    @Test
    void theStyleFontIsChecked() throws Exception {
        var m = new com.fasterxml.jackson.databind.ObjectMapper();
        com.vjstb.ledscheme.net.NetCodec.parse(m.readTree("{\"type\":\"text\",\"style\":{\"font\":\"rubik\"}}"));
        try {
            com.vjstb.ledscheme.net.NetCodec.parse(m.readTree("{\"type\":\"text\",\"style\":{\"font\":\"comic\"}}"));
            throw new AssertionError("an unknown font must be refused");
        } catch (java.io.IOException expected) {
            // refused
        }
    }
}
