package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.theme.ThemeLibrary;
import com.vjstb.ledscheme.theme.VisualTheme;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** A style carries appearance only, so changing it preserves the user's panels and commands. */
final class ThemeStyles {
    record Style(String id, String name, ObjectNode appearance, boolean builtIn) {
        @Override public String toString() { return name; }
    }

    private ThemeStyles() {}

    static List<Style> list() throws IOException {
        var result = new ArrayList<Style>();
        result.add(preset("drafting","#162333","#223449","#EDF5FF","#61CBEE","square","grid","compact"));
        result.add(preset("artist","#302535","#413448","#FFF1FC","#FAB576","round","light","spacious"));
        result.add(preset("paper","#F7F5EE","#FFFFFF","#20282E","#146477","soft","flat","normal"));
        result.add(preset("console","#161917","#252B26","#F2F7EB","#B9DE60","square","flat","compact"));
        for (var entry : ThemeLibrary.styles().entrySet())
            result.add(new Style(entry.getKey(),entry.getValue().name(),ThemeDraft.initial(entry.getValue()),false));
        return result;
    }

    private static Style preset(String id,String bg,String surface,String text,String accent,String corners,String backdrop,String density) {
        var doc = ThemeDraft.initial(null);
        String name = ThemeStudioTools.t("preset."+id);
        doc.put("name",name).put("corners",corners).put("backdrop",backdrop).put("density",density);
        doc.withObject("/colors").put("background",bg).put("surface",surface).put("text",text).put("accent",accent);
        return new Style(id,name,doc,true);
    }

    static void apply(ObjectNode appearance,ObjectNode target) {
        for (String property : List.of("colors","corners","backdrop","density")) {
            if (appearance.has(property)) target.set(property, appearance.get(property).deepCopy());
            else target.remove(property);
        }
    }

    static String save(String name, VisualTheme source) throws IOException {
        var style = ThemeDraft.initial(null);
        style.put("name",name.strip());
        apply(ThemeDraft.initial(source),style);
        return ThemeLibrary.saveStyle(style.toString());
    }
}
