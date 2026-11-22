package com.vjstb.ledscheme.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Makes the text of the guide easier to read at display time. The built-in sections and the server ones
 * ({@code GUIDE_TEXT}) are runs of sentences separated by line breaks; shown as they are they look like one block.
 * Here a section becomes paragraphs with space between them, a long paragraph is cut at a sentence end, and the lead-in
 * of a paragraph («Button» — what it does) is bold. A section that already has its own structure (paragraphs, lists,
 * tables, headings) is left as it is. The same code serves both sources, so a server text improves without a new upload.
 */
final class GuideFormatter {
    /** A paragraph longer than this is cut at a sentence end. */
    static final int PARAGRAPH_LIMIT = 330;

    private static final Pattern BREAKS = Pattern.compile("(?i)(?:\\s*<br\\s*/?>\\s*)+");
    private static final Pattern STRUCTURE = Pattern.compile("(?i)<\\s*(p|ul|ol|li|table|h[1-6]|div|pre)[\\s>]");
    private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.!?»)])\\s+(?=[А-ЯЁA-Z«\"])");
    private static final Pattern LEAD_IN = Pattern.compile("^(«[^»<]{2,60}»|[^<—]{3,48}?)(\\s+—\\s)");

    private GuideFormatter() {}

    /** The page of a section: its title as a heading, then the body in paragraphs. */
    static String page(String title, String bodyHtml) {
        StringBuilder html = new StringBuilder("<html><body>");
        if (title != null && !title.isBlank()) html.append("<h2>").append(title).append("</h2>");
        html.append(body(bodyHtml)).append("</body></html>");
        return html.toString();
    }

    static String body(String bodyHtml) {
        if (bodyHtml == null || bodyHtml.isBlank()) return "";
        if (STRUCTURE.matcher(bodyHtml).find()) return bodyHtml; // its author structured it already
        StringBuilder out = new StringBuilder();
        for (String block : BREAKS.split(bodyHtml.strip())) {
            if (block.isBlank()) continue;
            for (String paragraph : split(block.strip())) out.append("<p>").append(lead(paragraph)).append("</p>");
        }
        return out.toString();
    }

    /** A block cut into paragraphs of reasonable length at sentence ends. */
    static List<String> split(String block) {
        List<String> out = new ArrayList<>();
        if (block.length() <= PARAGRAPH_LIMIT) {
            out.add(block);
            return out;
        }
        StringBuilder current = new StringBuilder();
        for (String sentence : SENTENCE_END.split(block)) {
            if (current.length() > 0 && current.length() + sentence.length() > PARAGRAPH_LIMIT) {
                out.add(current.toString().strip());
                current.setLength(0);
            }
            if (current.length() > 0) current.append(' ');
            current.append(sentence);
        }
        if (current.length() > 0) out.add(current.toString().strip());
        return out;
    }

    /** «Name» — what it does: the name in bold. Only at the start of a paragraph and only when it is short. */
    static String lead(String paragraph) {
        if (paragraph.startsWith("<")) return paragraph;
        var m = LEAD_IN.matcher(paragraph);
        if (!m.find()) return paragraph;
        return "<b>" + m.group(1) + "</b>" + paragraph.substring(m.start(2));
    }
}
