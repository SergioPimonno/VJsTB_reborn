package com.vjstb.ledscheme.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The guide text is shown in paragraphs with the lead-in of each in bold; structured text is left alone. */
class GuideFormatterTest {
    @Test
    void lineBreaksBecomeParagraphsAndTheLeadInIsBold() {
        String html = GuideFormatter.body("\u00ABПоказать 3D\u00BB \u2014 открывает окно.<br><br>Вторая мысль без вводного слова.");
        assertEquals("<p><b>\u00ABПоказать 3D\u00BB</b> \u2014 открывает окно.</p><p>Вторая мысль без вводного слова.</p>", html);
    }

    @Test
    void aLongParagraphIsCutAtASentenceEnd() {
        String sentence = "Это довольно длинное предложение, которое занимает место в тексте руководства. ";
        String long_ = sentence.repeat(12).strip();
        String html = GuideFormatter.body(long_);
        long paragraphs = html.split("<p>").length - 1;
        assertTrue(paragraphs >= 3, html);
        for (String p : html.split("</p>")) {
            String text = p.replace("<p>", "");
            assertTrue(text.length() <= GuideFormatter.PARAGRAPH_LIMIT + sentence.length(), "paragraph too long: " + text.length());
            assertTrue(text.isEmpty() || text.endsWith("."), "cut inside a sentence: " + text);
        }
    }

    @Test
    void structuredTextAndNoLeadInAreLeftAlone() {
        String structured = "<p>Уже абзац.</p><ul><li>пункт</li></ul>";
        assertEquals(structured, GuideFormatter.body(structured));
        assertFalse(GuideFormatter.body("Просто предложение без тире.").contains("<b>"));
        assertEquals("", GuideFormatter.body(null));
    }

    @Test
    void thePageHasTheTitleAsAHeading() {
        String page = GuideFormatter.page("Планер", "Текст.");
        assertTrue(page.startsWith("<html><body><h2>Планер</h2><p>Текст.</p>"), page);
    }

    @Test
    void everyBuiltInSectionComesOutAsParagraphs() {
        for (var section : GuideDialog.defaultSections()) {
            String html = GuideFormatter.body(section.getBodyHtml());
            boolean structured = section.getBodyHtml().matches("(?is).*<\s*(p|ul|ol|li|table|h[1-6]|div|pre)[\s>].*");
            if (structured) continue; // its author laid it out
            assertTrue(html.contains("<p>"), section.getTitle());
            assertFalse(html.contains("<br"), section.getTitle() + ": a break is left");
        }
    }
}
