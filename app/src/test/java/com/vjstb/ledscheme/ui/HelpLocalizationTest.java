package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.AppInfo;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.ContentSection;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.store.WorkspaceStore;
import com.vjstb.ledscheme.sync.LibrarySyncClient;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** A Russian server sync must not replace English help. Authored text is carried through verbatim. */
class HelpLocalizationTest {
    private final String previousLanguage = UiText.locale().getLanguage();

    @AfterEach
    void restoreLanguage() {
        UiText.initialize(previousLanguage);
    }

    @Test
    void legacyAndTaggedSectionsAreSelectedByLanguageWithoutChangingTheirText(@TempDir Path dir) {
        AppModel model = new AppModel(new WorkspaceStore(dir.resolve("workspace.json").toFile()));
        String payload = """
                {"sections":[{"title":"Старая запись","bodyHtml":"Текст"},
                    {"language":"en-GB","title":"Engineer’s note","bodyHtml":"Name on site: «Сцена»"}]}
                """;
        model.applyLibrarySyncItems(List.of(new LibrarySyncClient.LibraryItemDto(
                "global-guide-text", "GUIDE_TEXT", "Guide", payload, 1, false)));
        List<ContentSection> synced = model.getWorkspace().getLibrary().getGuideSections();
        assertEquals(2, synced.size());
        ContentSection legacy = synced.get(0);
        ContentSection english = synced.get(1);

        UiText.initialize("ru");
        assertEquals(List.of(legacy), GuideDialog.sectionsFor(synced));
        UiText.initialize("en");
        assertEquals("Choosing components", GuideDialog.sectionsFor(List.of(legacy)).get(0).getTitle());
        assertEquals(List.of(english), GuideDialog.sectionsFor(synced));

        // A partial translation cannot fill the three fixed text cards of the welcome tour.
        assertEquals("Project workflow", OnboardingDialog.sectionsFor(synced).get(1).getTitle());
        assertEquals(3, OnboardingDialog.sectionsFor(null).size());
        List<ContentSection> completeTour = List.of(english, english.copy(), english.copy());
        assertEquals(completeTour, OnboardingDialog.sectionsFor(completeTour));
        assertEquals("Name on site: «Сцена»", english.getBodyHtml());
        assertEquals("en-GB", english.copy().getLanguage());
    }

    @Test
    void englishHelpIncludesEveryTopicAndAllIllustrationsWithTheCurrentReleaseNotes() {
        UiText.initialize("ru");
        int guideSize = GuideDialog.defaultSections().size();
        int tourSize = OnboardingDialog.defaultSections().size();

        UiText.initialize("en");
        List<ContentSection> guide = GuideDialog.defaultSections();
        List<ContentSection> welcome = OnboardingDialog.defaultSections();
        assertEquals(guideSize, guide.size());
        assertEquals(tourSize, welcome.size());
        Pattern cyrillic = Pattern.compile("\\p{IsCyrillic}");
        assertTrue(java.util.stream.Stream.concat(guide.stream(), welcome.stream()).allMatch(section ->
                !section.getTitle().isBlank() && !section.getBodyHtml().isBlank()
                        && !cyrillic.matcher(section.getTitle() + section.getBodyHtml()).find()));
        assertTrue(welcome.get(0).getTitle().contains(AppInfo.VERSION));
        assertTrue(guide.stream().anyMatch(section -> section.getTitle().equals("Control room planner")));

        var pictures = Pattern.compile("guide:([A-Za-z0-9_.-]+[.]png)").matcher(
                guide.stream().map(ContentSection::getBodyHtml).collect(java.util.stream.Collectors.joining()));
        int count = 0;
        while (pictures.find()) {
            assertNotNull(GuideDialog.class.getResource("/guide/" + pictures.group(1)), pictures.group(1));
            count++;
        }
        assertTrue(count >= 5);
        String notes = OnboardingDialog.loadWhatsNewHtml();
        assertTrue(notes.contains("<!-- whats-new: " + AppInfo.VERSION + " -->"));
        assertFalse(cyrillic.matcher(notes).find());
    }
}
