package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.*;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Converter roles come from its downstream paths; optical sockets are not screen backups. */
class ConverterModeLabelTest {
    @TempDir Path dir;

    @Test void legacyUpstreamAloneDoesNotProveAConverterRole() {
        var f = new SignalPortLegendFixture(dir, false);
        f.chain.setBackupPortNumber(null);
        assertNull(f.model.converterModeLabel(f.scene, f.first));
        f.chain.setBackupPortNumber(5);
        assertNull(f.model.converterModeLabel(f.scene, f.first));
        f.first.setLabel("CVT4K-S Backup OPT3");
        assertNull(f.model.converterModeLabel(f.scene, f.first));
    }

    @Test void converterRoleUsesItsOwnScreenPathEvenWithMixedController() {
        var f = new SignalPortLegendFixture(dir, false);
        f.distinctEndpoints();
        f.connectEndpoint(false, f.first, f.mapping(false, f.first, 1).converterPortGroupId(), false);
        f.connectEndpoint(true, f.second, f.mapping(true, f.second, 5).converterPortGroupId(), true);
        assertEquals("Main", f.model.converterModeLabel(f.scene, f.first));
        assertEquals("Backup", f.model.converterModeLabel(f.scene, f.second));
        f.scene.getSchemaEdges().removeIf(e -> f.second.getId().equals(e.getFromNodeId())
                && f.controllerNode.getId().equals(e.getToNodeId()));
        assertNull(f.model.converterModeLabel(f.scene, f.second), "missing upstream is not a proven path");
    }

    @Test void explicitAssignmentsCanDescribeLegacyRolesButStaleMappingsCannotOverrideDirectPaths() {
        var f = new SignalPortLegendFixture(dir, false);
        var main = f.mapping(false, f.first, 1); var backup = f.mapping(true, f.second, 5);
        f.model.setSignalPortLegend(f.sheet, true, List.of(main, backup));
        assertEquals("Main", f.model.converterModeLabel(f.scene, f.first));
        assertEquals("Backup", f.model.converterModeLabel(f.scene, f.second));
        f.distinctEndpoints(); f.connectEndpoint(false, f.controllerNode, null, false);
        assertNull(f.model.converterModeLabel(f.scene, f.first));
        assertEquals("Backup", f.model.converterModeLabel(f.scene, f.second));
    }
}
