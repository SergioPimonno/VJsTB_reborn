package com.vjstb.ledscheme;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.service.PowerCalc;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.settings.SettingsStore;
import com.vjstb.ledscheme.settings.UserProfile;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Phase imbalance must include empty phases and survive restart/profile copying. */
class PhaseImbalanceTest {
    @Test
    void measuresDeviationFromMeanIncludingEmptyPhases() {
        assertEquals(0, PowerCalc.phaseImbalancePercent(0, 0, 0));
        assertEquals(0, PowerCalc.phaseImbalancePercent(900, 900, 900));
        assertEquals(10, PowerCalc.phaseImbalancePercent(1100, 1000, 900), 1e-9);
        assertEquals(100, PowerCalc.phaseImbalancePercent(1000, 1000, 0), 1e-9);
        assertEquals(200, PowerCalc.phaseImbalancePercent(0, 1000, 0), 1e-9);
        assertEquals(0, PowerCalc.phaseImbalancePercent(Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> PowerCalc.phaseImbalancePercent(-1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> PowerCalc.phaseImbalancePercent(Double.NaN, 0, 0));
    }

    @Test
    void oldProfilesDefaultToTenAndLimitsCannotBecomeInvalid() throws Exception {
        UserProfile old = new ObjectMapper().readValue("{}", UserProfile.class);
        assertTrue(old.isPhaseImbalanceEnabled());
        assertEquals(10, old.getPhaseImbalanceThresholdPercent());
        old.setPhaseImbalanceThresholdPercent(Double.NaN);
        assertEquals(10, old.getPhaseImbalanceThresholdPercent());
        old.setPhaseImbalanceThresholdPercent(-2);
        assertEquals(0, old.getPhaseImbalanceThresholdPercent());
        old.setPhaseImbalanceThresholdPercent(300);
        assertEquals(200, old.getPhaseImbalanceThresholdPercent());
    }

    @Test
    void retainsToggleAndThresholdAfterRestartAndProfileCopy(@TempDir Path dir) {
        SettingsStore store = new SettingsStore(dir.resolve("settings.json").toFile());
        SettingsManager first = new SettingsManager(store);
        first.setPhaseImbalanceEnabled(false);
        first.setPhaseImbalanceThresholdPercent(12.5);
        UserProfile loaded = new SettingsManager(store).activeProfile();
        assertFalse(loaded.isPhaseImbalanceEnabled());
        assertEquals(12.5, loaded.getPhaseImbalanceThresholdPercent());
        assertFalse(loaded.copy().isPhaseImbalanceEnabled());
        assertEquals(12.5, loaded.copy().getPhaseImbalanceThresholdPercent());
    }
}
