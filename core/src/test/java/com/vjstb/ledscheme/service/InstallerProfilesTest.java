package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Independently maintained Inno branches must match runtime defaults AND mandatory component policy. */
class InstallerProfilesTest {
    @Test void bothProductsMatchRuntimeAndEveryModuleIsPersisted() throws Exception {
        Path path = Path.of("../installer/ave_toolbox.iss");
        if (!Files.exists(path)) path = Path.of("installer/ave_toolbox.iss");
        String source = Files.readString(path);
        String components = source.split("\\[Components\\]", 2)[1].split("\\[Tasks\\]", 2)[0];
        String[] branches = components.split("#ifdef ManagerInstall", 2)[1].split("#else", 2);
        for (boolean manager : new boolean[]{true, false}) {
            String branch = branches[manager ? 0 : 1].split("#endif", 2)[0];
            var definitions = new HashMap<String, String>();
            var matcher = Pattern.compile("Name: \"([^\"]+)\";([^\\r\\n]*)").matcher(branch);
            while (matcher.find()) definitions.put(matcher.group(1), matcher.group(2));
            var profile = manager ? WorkstationProfile.MANAGER : WorkstationProfile.ENGINEER;
            for (var module : Modules.profileDefaults(manager).entrySet()) {
                String definition = definitions.getOrDefault(module.getKey(), "");
                var types = Pattern.compile("Types: ([^;\\r\\n]+)").matcher(definition);
                boolean selected = types.find() && java.util.List.of(types.group(1).trim().split(" +"))
                        .contains(manager ? "manager" : "full");
                assertEquals(module.getValue(), selected, profile + " preset: " + module.getKey());
                assertEquals(profile.requires(module.getKey()), definition.contains("Flags: fixed"),
                        profile + " mandatory: " + module.getKey());
                assertEquals(profile.offers(module.getKey()), definitions.containsKey(module.getKey()),
                        profile + " offered: " + module.getKey());
                assertTrue(source.contains("ModuleLine('" + module.getKey() + "', '" + module.getKey() + "')"));
            }
            assertTrue(definitions.get("base").contains("Flags: fixed"));
        }
        assertTrue(source.contains("'profile={#ProfileName}'"));
        String files = source.split("\\[Files\\]", 2)[1].split("\\[Icons\\]", 2)[0];
        assertFalse(files.contains("Source: \"{#AppImageDir}\\*\""),
                "never redistribute user data from a working image");
    }
}
