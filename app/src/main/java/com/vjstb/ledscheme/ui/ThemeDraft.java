package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.theme.VisualTheme;
/** JSON document shared by the live editor, import and export. */
final class ThemeDraft {
    private ThemeDraft() {}
    static final ObjectMapper JSON = new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL);
    static String t(String key) { return UiText.get("themeEditor", key); }

    static ObjectNode initial(VisualTheme current) {
        if (current != null) return JSON.valueToTree(current);
        ObjectNode node = JSON.createObjectNode();
        node.put("version", 1).put("name", t("newTheme"));
        node.putObject("colors").put("background", "#162332").put("surface", "#24364A")
                .put("text", "#EAF3FA").put("accent", "#59C7DB");
        node.putArray("windows");
        return node;
    }

}
