package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.net.NetCodec;
import com.vjstb.ledscheme.net.NetNode;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The "Objects" look built from nodes: screen list, the scene's front view (an engine node) and a stage card. */
class ObjectsTemplateTest {
    private static final Map<String, String> COLORS = Map.of("background", "#16171B", "surface", "#202228",
            "text", "#E9EAEE", "accent", "#FF6B9A");

    @Test
    void theTemplateIsValidAndCoversEveryStage() throws Exception {
        NetNode root;
        try (var in = ObjectsTemplateTest.class.getResourceAsStream("/net/objects.net.json")) {
            assertNotNull(in);
            root = NetCodec.parse(new ObjectMapper().readTree(in));
        }
        assertNull(NetCodec.problem(root));
        JsonNode r = ThemeVerify.check(root, COLORS, false);
        assertEquals(0, r.at("/coverage/counts/missing").asInt(), r.at("/coverage/items").toString());
        for (JsonNode issue : r.path("issues")) assertFalse("error".equals(issue.path("severity").asText()), issue.toString());
    }
}
