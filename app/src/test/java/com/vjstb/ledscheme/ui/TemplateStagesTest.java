package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** A template of nodes brings every stage with it: the draft of a new theme starts with Setup alone. */
class TemplateStagesTest {
    @Test
    void startingFromATemplateEnablesAllStages() {
        ThemeStudioApi.attach(null, null);
        ThemeStudioApi.startDraft(com.vjstb.ledscheme.theme.BuiltInThemes.NEW, null);
        assertEquals(1, ThemeStudioApi.currentDraft().path("stages").size(), "a blank draft has Setup alone");
        ThemeStudioNet.start("pult");
        assertEquals(com.vjstb.ledscheme.theme.schema.ThemeContract.stages().size(), ThemeStudioApi.currentDraft().path("stages").size());
        ThemeStudioApi.startDraft(com.vjstb.ledscheme.theme.BuiltInThemes.NEW, null);
        ThemeStudioNet.start("blank");
        assertEquals(1, ThemeStudioApi.currentDraft().path("stages").size(), "a blank network keeps the draft as it is");
    }
}
