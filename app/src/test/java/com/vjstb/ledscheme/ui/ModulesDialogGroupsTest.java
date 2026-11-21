package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.Modules;
import org.junit.jupiter.api.Test;

/** Every optional module belongs to a named group of the Modules window, and every group has a heading. */
class ModulesDialogGroupsTest {
    @Test
    void everyModuleHasAGroupAndEveryGroupAHeading() {
        for (Modules.Info i : Modules.optional()) {
            assertTrue(ModulesDialog.GROUPS.containsKey(i.id()), "module without a group: " + i.id());
        }
        for (String g : new java.util.HashSet<>(ModulesDialog.GROUPS.values())) {
            String text = UiText.get("optionalModules", "group." + g);
            assertTrue(text != null && !text.isBlank() && !text.contains("group."), "no heading for group " + g);
        }
        assertTrue(!UiText.get("optionalModules", "group.ffmpeg").contains("group."));
    }
}
