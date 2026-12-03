package com.vjstb.ledscheme.devicetessera;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import static com.vjstb.ledscheme.devicetessera.TesseraContract.*;
import static org.junit.jupiter.api.Assertions.*;

/** A write can be hidden behind GET in Tessera. Test raw targets at the boundary,
 * including encodings that a generic HTTP helper might normalize or forward. */
class TesseraContractTest {
    private final TesseraContract sx40 = forProfile("sx40", "3.5.2");
    @Test void bootstrapCannotReadSensorsOrProject() {
        var boot = identity();
        assertEquals(Set.of(Field.PROCESSOR_TYPE, Field.SERIAL_NUMBER, Field.SOFTWARE), boot.fields());
        assertNull(boot.model());
        assertThrows(IllegalArgumentException.class, () -> boot.requireRead("GET", Field.CPU_C.target(), 0));
    }
    @ParameterizedTest @ValueSource(strings = {"?set=1", "?set=0", "?SET=1", "?%73et=1", "?help=1", "?", "#set=1", "/", "%3fset=1"})
    void rejectsAnyExtraPartOfTheTarget(String suffix) {
        assertThrows(IllegalArgumentException.class, () -> sx40.requireRead("GET", Field.PROCESSOR_NAME.target() + suffix, 0));
    }
    @ParameterizedTest @ValueSource(strings = {"/api/system/actions/reboot", "/api/system/actions/shutdown", "/api/system",
            "/api", "/api/../api/system/processor-type", "/api/system/%70rocessor-type", "//api/system/processor-type",
            "http://192.0.2.1/api/system/processor-type", "/api/input/active/refresh-rate", "/api/output/global/brightness",
            "/API/SYSTEM/PROCESSOR-TYPE", "/api/system/processor-type\r\nX-Test: value"})
    void rejectsWritesBranchesNormalizedPathsAndOldExamples(String target) {
        assertThrows(IllegalArgumentException.class, () -> sx40.requireRead("GET", target, 0));
    }
    @Test void onlyBodylessUppercaseGetMatchesCanonicalTargets() {
        for (String method : List.of("PUT", "POST", "HEAD", "get", "GET "))
            assertThrows(IllegalArgumentException.class, () -> sx40.requireRead(method, Field.SOFTWARE.target(), 0));
        for (int length : new int[]{-1, 1, 100})
            assertThrows(IllegalArgumentException.class, () -> sx40.requireRead("GET", Field.SOFTWARE.target(), length));
        assertThrows(IllegalArgumentException.class, () -> sx40.requireRead(null, Field.SOFTWARE.target(), 0));
        assertThrows(IllegalArgumentException.class, () -> sx40.requireRead("GET", null, 0));
        assertSame(Field.SOFTWARE, sx40.requireRead("GET", "/api/system/software-version", 0));
    }
    @Test void rejectsUnqualifiedFirmwareAndModelRatherThanExpandingBrandSupport() {
        for (String version : List.of("3.5.1", "3.5.2-r2", "3.5.3", "V3.5.2", "3.5.2 "))
            assertThrows(IllegalArgumentException.class, () -> forProfile("sx40", version));
        for (String model : List.of("sx80", "SX40", "helios", "", "sx40 "))
            assertThrows(IllegalArgumentException.class, () -> forProfile(model, "3.5.2"));
        assertThrows(IllegalArgumentException.class, () -> forProfile(null, "3.5.2"));
    }
    @Test void modelSpecificSensorsFollowTheDocumentNotSimilarNames() {
        assertTrue(sx40.fields().contains(Field.CPU_C)); assertFalse(sx40.fields().contains(Field.DSP_C));
        assertEquals(sx40.fields(), forProfile("s8", "3.5.2").fields());
        var m2 = forProfile("m2", "3.5.2");
        assertTrue(m2.fields().containsAll(Set.of(Field.DSP_C, Field.FPGA_C, Field.FRONT_C, Field.REAR_C)));
        assertFalse(m2.fields().contains(Field.FPGA_RPM)); assertFalse(m2.fields().contains(Field.CPU_C));
        for (String model : List.of("s4", "t1")) {
            var profile = forProfile(model, "3.5.2");
            assertTrue(profile.fields().contains(Field.DSP_C)); assertFalse(profile.fields().contains(Field.FPGA_C));
        }
        assertTrue(forProfile("t8", "3.5.2").fields().stream().noneMatch(f -> f.type() == Type.TEMPERATURE));
        assertThrows(IllegalArgumentException.class, () -> m2.requireRead("GET", Field.CPU_C.target(), 0));
    }
    @Test void exposedCollectionsCannotBroadenTheReadAllowlist() {
        assertThrows(UnsupportedOperationException.class, () -> sx40.fields().add(Field.DSP_C));
        assertThrows(UnsupportedOperationException.class, () -> Field.CPU_C.models().add(Model.T8));
    }
}
