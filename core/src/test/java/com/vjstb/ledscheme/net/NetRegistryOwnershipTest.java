package com.vjstb.ledscheme.net;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** A designer listing node kinds must never be able to disable validation or rendering globally. */
class NetRegistryOwnershipTest {
    @Test void callersCannotRemoveNodeKindsThroughThePublicCatalog() throws Exception {
        var names = NetCodec.types();
        assertThrows(UnsupportedOperationException.class, names::clear);
        assertThrows(UnsupportedOperationException.class, () -> names.remove("text"));
        var iterator = names.iterator(); iterator.next();
        assertThrows(UnsupportedOperationException.class, iterator::remove);
        assertEquals("text", NetCodec.parse(new ObjectMapper().readTree(
                "{\"type\":\"text\",\"params\":{\"text\":\"Still supported\"}}")).type());
        var description = NetCodec.describe();
        ((com.fasterxml.jackson.databind.node.ObjectNode) description.get("types")).removeAll();
        assertTrue(NetCodec.describe().path("types").has("text"), "catalog JSON must also be detached");
    }
}
