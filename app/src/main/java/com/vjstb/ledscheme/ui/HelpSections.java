package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.ContentSection;
import java.util.List;
import java.util.Locale;

/** The server may send sections for several languages. Untagged legacy records are Russian. */
final class HelpSections {
    private HelpSections() {}

    static Locale language(String tag) {
        return Locale.forLanguageTag(tag == null || tag.isBlank() ? "ru" : tag.trim());
    }

    static List<ContentSection> inCurrentLanguage(List<ContentSection> sections) {
        if (sections == null) {
            return List.of();
        }
        String current = UiText.locale().getLanguage();
        return sections.stream()
                .filter(section -> section != null
                        && current.equals(language(section.getLanguage()).getLanguage()))
                .toList();
    }
}
