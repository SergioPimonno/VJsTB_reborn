package com.vjstb.ledscheme.theme;

import com.vjstb.ledscheme.i18n.UiText;
import java.util.List;
import java.util.Map;

/** Immutable library entries. The old renderer IDs remain readable in imported theme documents. */
public final class BuiltInThemes {
    public static final String SETUP = "setup";
    public static final List<String> STAGES=List.of(SETUP,"power","signal","masks","scene3d","output");
    public static final List<String> IDS=List.of("builtin-classic","builtin-guide","builtin-workspaces");
    public static final String NEW="new";
    private BuiltInThemes(){}
    public static boolean contains(String id){return id!=null && IDS.contains(id);}
    public static VisualTheme load(String id){
        if(!contains(id)) throw new IllegalArgumentException("Unknown built-in theme");
        String layout=id.substring("builtin-".length());
        String[] palette=switch(layout){
            case "guide" -> new String[]{"#12151C","#1B2029","#E9EEF5","#3DDC97"};
            case "workspaces" -> new String[]{"#0F1118","#161925","#E8EAF2","#7A6BF7"};
            default -> new String[]{"#0D1117","#21262D","#E6EDF3","#58A6FF"};
        };
        String name=UiText.get("themeDock","builtin."+layout);
        return new VisualTheme(1,name,Map.of("background",palette[0],"surface",palette[1],"text",palette[2],"accent",palette[3]),
                List.of(),null,Map.of(),layout,Map.of(),null,null,Map.of(),null,null,STAGES,null,List.of(),null,null);
    }
}
