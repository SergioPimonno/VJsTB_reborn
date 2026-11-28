package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.AppPaths;
import com.vjstb.ledscheme.ProductIdentity;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Required tools must survive explicit false flags; AVM must not share AVE's installed identity or data. */
class WorkstationProfileTest {
    @AfterEach void reset() {
        System.clearProperty("ave.product");
        System.clearProperty("ave.app");
        System.clearProperty("ave.data");
        Modules.reload();
    }

    @Test void managerCannotLoseItsCalculatorsAndDoesNotOfferNovaEvenWithWiring() {
        Properties flags = new Properties();
        flags.setProperty("profile", "manager");
        flags.setProperty("structure", "false");
        flags.setProperty("vehicle", "false");
        flags.setProperty("wiring", "true");
        Modules.setForTest(flags);
        assertTrue(Modules.isEnabled(Modules.STRUCTURE));
        assertTrue(Modules.isEnabled(Modules.VEHICLE));
        assertFalse(Modules.supportsNovaLct());
    }

    @Test void engineerCannotDisableProductionEssentialsButOptionalToolsRemainOptional() {
        Properties flags = new Properties();
        flags.setProperty("profile", "engineer");
        for (Modules.Info info : Modules.optional()) flags.setProperty(info.id(), "false");
        Modules.setForTest(flags);
        for (String id : new String[]{Modules.WIRING, Modules.MASKS, Modules.SCENE_3D,
                Modules.STRUCTURE, Modules.RECEIVERS, Modules.VEHICLE}) assertTrue(Modules.isEnabled(id), id);
        assertFalse(Modules.isEnabled(Modules.CONTENT_PREVIEW));
        assertFalse(Modules.isEnabled(Modules.THEME_DESIGNER));
        assertTrue(Modules.supportsNovaLct());
    }

    @Test void requiredFlagsAreWrittenAndProfileSurvivesReload(@TempDir Path dir) throws Exception {
        System.setProperty("ave.app", dir.toString());
        System.setProperty("ave.data", dir.resolve("data").toString());
        Modules.reload();
        Modules.saveProfile(WorkstationProfile.MANAGER,
                Map.of(Modules.VEHICLE, false, Modules.STRUCTURE, false, Modules.WIRING, false), null);
        Properties saved = new Properties();
        try (var input = Files.newInputStream(dir.resolve("modules.properties"))) { saved.load(input); }
        assertEquals("manager", saved.getProperty("profile"));
        assertEquals("true", saved.getProperty("vehicle"));
        assertEquals("true", saved.getProperty("structure"));
        Modules.reload();
        assertEquals(WorkstationProfile.MANAGER, Modules.profile());
    }

    @Test void launcherIdentityKeepsInstalledProductsAndTheirDefaultDataSeparate(@TempDir Path dir) {
        System.setProperty("ave.app", dir.toString());
        System.setProperty("ave.product", "avm");
        Properties stale = new Properties();
        stale.setProperty("profile", "engineer");
        Modules.setForTest(stale);
        assertEquals(WorkstationProfile.MANAGER, Modules.profile());
        assertEquals("AVM_Toolbox", ProductIdentity.name());
        assertEquals(".avm-toolbox", AppPaths.dataDir().getName());
        System.setProperty("ave.product", "ave");
        assertEquals(WorkstationProfile.ENGINEER, Modules.profile());
        assertEquals("AVE_ToolBox", ProductIdentity.name());
        assertEquals(".led-scheme", AppPaths.dataDir().getName());
    }
}
