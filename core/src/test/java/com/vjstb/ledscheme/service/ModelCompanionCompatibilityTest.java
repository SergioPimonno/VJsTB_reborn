package com.vjstb.ledscheme.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.CabinetType;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The isolated dependency must supply the angle contract from source, including copies and old JSON. */
class ModelCompanionCompatibilityTest {
    @Test void unknownFlatAndIndependentAngleLimitsSurviveCopiesAndJson() throws Exception {
        var json = new ObjectMapper(); var t = json.readValue("{\"name\":\"Old\"}", CabinetType.class);
        assertNull(t.getMaxConcaveAngleDeg()); assertNull(t.getMaxConvexAngleDeg());
        t.setMaxConcaveAngleDeg(0d); t.setMaxConvexAngleDeg(30d);
        for (var copy : new CabinetType[]{t.copy(), json.readValue(json.writeValueAsString(t), CabinetType.class)}) {
            assertEquals(0d, copy.getMaxConcaveAngleDeg()); assertEquals(30d, copy.getMaxConvexAngleDeg());
        }
    }
    @Test void malformedAnglesAreRejectedInsteadOfBecomingUnknownOrFlat() {
        var t = new CabinetType();
        for (double value : new double[]{-1,181,Double.NaN,Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> t.setMaxConcaveAngleDeg(value));
            assertThrows(IllegalArgumentException.class, () -> t.setMaxConvexAngleDeg(value));
        }
        t.setMaxConvexAngleDeg(180d); assertEquals(180d, t.getMaxConvexAngleDeg());
    }
}
