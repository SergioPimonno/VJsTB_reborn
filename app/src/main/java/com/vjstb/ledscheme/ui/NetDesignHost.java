package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.theme.ParameterCatalog;
import com.vjstb.ledscheme.theme.ThemeParameter;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * The host a network is drawn with while it is being designed: no application panels, no model. Slots are boxes that
 * name the panel they stand for, collections give a few sample items and catalog values give sample numbers, so a
 * layout can be judged without a project. Nothing here changes the application.
 */
final class NetDesignHost implements NetView.Host {
    private static final String[] STAGES = {"setup", "power", "signal", "masks", "scene3d", "output"};

    @Override
    public void run(String command) {
        // nothing runs while designing
    }

    @Override
    public Component slot(String ref) {
        String text = switch (ref) {
            case "topbar" -> "topbar";
            case "status" -> "status";
            default -> ref;
        };
        return new Placeholder(text);
    }

    @Override
    public List<Map<String, Object>> collection(String name) {
        var out = new ArrayList<Map<String, Object>>();
        switch (name) {
            case "ui.stages" -> {
                for (String id : STAGES) out.add(NetView.item(id, StageSwitcher.displayName(StageNavigation.nativeId(id))));
            }
            case "scene.screens" -> {
                String[][] sample = {{"s1", "Screen 1", "8", "4"}, {"s2", "Screen 2", "3", "4"}, {"s3", "Screen 3", "3", "4"}};
                for (String[] s : sample) {
                    var m = new HashMap<String, Object>();
                    m.put("id", s[0]);
                    m.put("title", s[1]);
                    m.put("name", s[1]);
                    m.put("cols", Integer.parseInt(s[2]));
                    m.put("rows", Integer.parseInt(s[3]));
                    m.put("size", s[2] + "×" + s[3]);
                    m.put("cabinets", Integer.parseInt(s[2]) * Integer.parseInt(s[3]));
                    out.add(m);
                }
            }
            case "app.quick" -> {
                for (String id : new String[] {"planner", "vehicle"}) {
                    var m = new HashMap<String, Object>();
                    m.put("id", id);
                    m.put("title", id);
                    m.put("controlId", "quick." + id);
                    out.add(m);
                }
            }
            default -> { }
        }
        return out;
    }

    @Override
    public NetView.ScreenGrid grid(String screenId) {
        // a sample shape: 8x4 with a notch, so a strip looks like a strip
        return new NetView.ScreenGrid(4, screenId.equals("s2") || screenId.equals("s3") ? 3 : 8,
                screenId.equals("s1") ? java.util.Set.of(0, 1, 7) : java.util.Set.of());
    }

    @Override
    public Component engine(String ref, Map<String, Object> options) {
        return new Placeholder("engine:" + ref + (options.get("view") instanceof String v ? ":" + v : ""));
    }

    @Override
    public ThemeParameter parameter(String id) {
        return ParameterCatalog.find(id);
    }

    @Override
    public Object read(String param, String context) {
        ThemeParameter p = ParameterCatalog.find(param);
        if (p == null) return null;
        return switch (p.type()) {
            case BOOLEAN -> Boolean.TRUE;
            case ENUM -> p.choices().isEmpty() ? null : p.choices().get(0).id();
            case NUMBER -> {
                double lo = p.min() == null ? 0 : p.min(), hi = p.max() == null ? 100 : p.max();
                yield p.integer() ? (Object) (double) Math.round(lo + (hi - lo) * 0.42) : (Object) (lo + (hi - lo) * 0.42);
            }
        };
    }

    /** Seeds the runtime values a network may read, the same names the running window provides. */
    static void seed(NetRuntime runtime, int width, int height, String stage) {
        runtime.set("ui.stage", stage);
        runtime.set("ui.group", NetShell.stageGroup(stage));
        runtime.set("ui.screen", "s1");
        runtime.set("ui.width", width);
        runtime.set("ui.height", height);
        NetShell.seedTexts(runtime);
    }

    /** A box standing for an application panel. */
    static final class Placeholder extends JPanel {
        private final String ref;

        Placeholder(String ref) {
            super(new GridBagLayout());
            this.ref = ref;
            setOpaque(false);
            setPreferredSize(new java.awt.Dimension(80, 24));
            String label = ref.startsWith("engine:") ? UiText.get("netStudio", "engineBox", ref.substring("engine:".length()))
                    : ref.startsWith("stage:") ? UiText.get("netStudio", "slotsStage",
                    StageSwitcher.displayName(StageNavigation.nativeId(ref.substring(6)) == null
                            ? StageSwitcher.LIBRARIES : StageNavigation.nativeId(ref.substring(6))))
                    : ref.equals("status") ? UiText.get("netStudio", "slotsStatus") : UiText.get("netStudio", "slotsTop");
            JLabel text = new JLabel(label);
            text.setForeground(Color.GRAY);
            add(text);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setColor(new Color(128, 128, 128, 40));
            g2.fillRect(0, 0, getWidth(), getHeight());
            g2.setColor(new Color(128, 128, 128, 140));
            g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[] {4f, 3f}, 0f));
            g2.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            g2.dispose();
            super.paintComponent(g);
        }

        String ref() {
            return ref;
        }
    }
}
