package com.vjstb.ledscheme.equipment;

import java.net.URL;
import java.net.URLClassLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import static org.junit.jupiter.api.Assertions.assertEquals;

class EquipmentTextTest {
    /** A newer test host must not mask a missing translation or a dependency on its UiText class. */
    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void standaloneMessagesUseBothLanguagesAndPreserveTheOriginalItemLabel() throws Exception {
        URL addon = EquipmentText.class.getProtectionDomain().getCodeSource().getLocation();
        String property = "ave.companyEquipment.language";
        String previous = System.getProperty(property);
        try (var isolated = new URLClassLoader(new URL[]{addon}, ClassLoader.getPlatformClassLoader())) {
            var type = isolated.loadClass(EquipmentText.class.getName());
            var title = type.getMethod("tr", String.class);
            var format = type.getMethod("tr", String.class, Object[].class);
            System.clearProperty(property);
            assertEquals("Комплектация компании", title.invoke(null, "addon.title"));
            System.setProperty(property, "en");
            assertEquals("Company equipment", title.invoke(null, "addon.title"));
            String original = "Кабель 'А' {0}";
            assertEquals("Choose the exact 1C item for " + original,
                    format.invoke(null, "check.chooseExactItem", new Object[]{original}));
        } finally {
            if (previous == null) System.clearProperty(property);
            else System.setProperty(property, previous);
        }
    }
}
