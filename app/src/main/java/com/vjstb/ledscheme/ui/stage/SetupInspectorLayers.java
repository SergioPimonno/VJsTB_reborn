package com.vjstb.ledscheme.ui.stage;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.theme.VisualTheme.InspectorLayer;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Container;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.*;

/** Extra inspectors share the native forms and the project's current selection. */
final class SetupInspectorLayers extends com.vjstb.ledscheme.ui.StageLayerLayout {
    static final String SLOT = "ave.theme.inspectorLayer";
    private final SetupStagePanel stage;
    private final Map<String, Slot> slots = new LinkedHashMap<>();

    SetupInspectorLayers(SetupStagePanel stage) { this.stage = stage; }

    boolean hasSlots() { return !slots.isEmpty(); }

    boolean owns(String mode) {
        return slots.values().stream().anyMatch(slot -> slot.layer.mode().equals(mode));
    }

    void configure(List<InspectorLayer> definitions) {
        slots.values().removeIf(slot -> {
            if (definitions.contains(slot.layer)) return false;
            slot.release();
            stage.remove(slot);
            return true;
        });
        for (var layer : definitions) {
            if (slots.containsKey(layer.id())) continue;
            var slot = new Slot(layer);
            slots.put(layer.id(), slot);
            stage.add(slot, SLOT, 0);
        }
        refresh();
        stage.revalidate();
        stage.repaint();
    }

    void refresh() {
        for (var slot : slots.values()) {
            String mode = slot.layer.mode();
            JPanel card = stage.cardFor(mode);
            String prerequisite = stage.inspectorPrerequisite(mode);
            if (InspectorLayer.needsStructure(mode) && !Modules.isEnabled(Modules.STRUCTURE))
                prerequisite = "layerModule";
            if (prerequisite == null && card != null) {
                if (card.getParent() != slot) {
                    var header = ((BorderLayout)card.getLayout()).getLayoutComponent(NORTH);
                    if (header != null) header.setVisible(false);
                    slot.add(card, "editor");
                    slot.card = card;
                }
                slot.pages.show(slot, "editor");
            } else {
                slot.release();
                slot.hint.setText("<html>" + UiText.get("themeStudio", prerequisite == null ? "layer.scene" : prerequisite) + "</html>");
                slot.pages.show(slot, "hint");
            }
        }
    }

    @Override public void addLayoutComponent(Component component, Object constraints) {
        if (!(component instanceof Slot)) super.addLayoutComponent(component, constraints);
    }

    @Override public void layoutContainer(Container parent) {
        super.layoutContainer(parent);
        if (slots.isEmpty()) return;
        int columns = slots.size() > 2 ? 2 : 1;
        int rows = (slots.size() + columns - 1) / columns;
        int gap = 6;
        int width = Math.max(1, Math.min(290, (parent.getWidth() - (columns+1)*gap) / columns));
        int height = Math.max(1, Math.min(325, (parent.getHeight() - (rows+1)*gap) / rows));
        int index = 0;
        for (Slot slot : slots.values()) {
            int x = Math.max(0, parent.getWidth() - (columns - index%columns)*(width+gap));
            slot.setBounds(x, gap+(index/columns)*(height+gap), width, height);
            index++;
        }
    }

    static String title(String mode) { return UiText.get("themeStudio", "mode." + mode); }

    private static final class Slot extends JPanel {
        final InspectorLayer layer;
        final CardLayout pages = new CardLayout();
        final JLabel hint = new JLabel();
        JPanel card;

        Slot(InspectorLayer layer) {
            this.layer = layer;
            setName("inspector." + layer.id());
            putClientProperty(SLOT, layer.id());
            if ("screen".equals(layer.mode()))
                putClientProperty(com.vjstb.ledscheme.ui.ThemeElementCatalog.CAPABILITY, "setup.inspector");
            setLayout(pages);
            setBorder(BorderFactory.createTitledBorder(UiText.get("themeStudio", "layerTitle", title(layer.mode()))));
            hint.setBorder(BorderFactory.createEmptyBorder(6,8,6,8));
            add(hint, "hint");
        }

        void release() {
            if (card == null) return;
            if (card.getParent() == this) {
                remove(card);
                var header = ((BorderLayout)card.getLayout()).getLayoutComponent(NORTH);
                if (header != null) header.setVisible(true);
                card.setVisible(true);
            }
            card = null;
        }
    }
}
