package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import java.awt.BorderLayout;
import java.util.*;
import java.util.List;
import javax.swing.*;

/** Reviewable declaration from a frozen chassis socket to an existing converter block. */
public final class OpticalRoutingPanel extends JPanel {
    public record Socket(String card, String group, int index, String label) {
        @Override public String toString() { return label; }
    }
    public record Choice(SchemaSheet sheet, OpticalRoute route, String label) {
        @Override public String toString() { return label; }
    }
    private final AppModel model;
    private final ControllerInstance controller;
    final JComboBox<Socket> source = new JComboBox<>();
    final JComboBox<Choice> destination = new JComboBox<>();

    public OpticalRoutingPanel(AppModel model, ControllerInstance controller) {
        super(new BorderLayout(6, 8));
        this.model = model; this.controller = controller;
        setName("opticalRouting");
        int cardIndex = 0;
        for (SchemaCard card : controller.getCards()) {
            cardIndex++;
            int groupIndex = 0;
            for (CardPort p : card.getPorts()) {
                groupIndex++;
                if (!OpticalRouting.fiber(p) || p.getDirection() == PortDirection.IN) continue;
                for (int i = 1; i <= p.getCount(); i++) source.addItem(new Socket(card.getId(), p.getId(), i,
                        controller.getLabel() + " / " + UiText.get("portLegend", "group", cardIndex, groupIndex, p.getConnectorType()) + " #" + i));
            }
        }
        JPanel fields = new JPanel(new java.awt.GridLayout(0, 1, 4, 4));
        JLabel sourceLabel = new JLabel(text("source")); sourceLabel.setLabelFor(source);
        JLabel destinationLabel = new JLabel(text("destination")); destinationLabel.setLabelFor(destination);
        fields.add(sourceLabel); fields.add(source); fields.add(destinationLabel); fields.add(destination);
        add(fields, BorderLayout.CENTER);
        JLabel hint = new JLabel("<html><div style='width:640px'>" + text("hint") + "</div></html>");
        hint.setName("opticalHint");
        add(hint, BorderLayout.SOUTH);
        source.setName("opticalSource"); destination.setName("opticalDestination");
        destination.setPrototypeDisplayValue(new Choice(null, null, "Controller / Card 1 Fiber 4 → Converter / Fiber 2 → Ethernet P1–8                      "));
        source.addActionListener(e -> refreshChoices());
        destination.addActionListener(e -> {
            Choice choice = (Choice) destination.getSelectedItem();
            destination.setToolTipText(choice == null ? text("select") : choice.label());
        });
        refreshChoices();
    }
    private static String text(String key) { return UiText.get("opticalRouting", key); }
    private void refreshChoices() {
        destination.removeAllItems();
        Socket socket = (Socket) source.getSelectedItem();
        if (socket == null) return;
        Scene scene = model.getCurrentScene();
        for (SchemaSheet sheet : scene.getSchemaSheets()) {
            if (sheet.getMode() != SchemaMode.SIGNAL) continue;
            Set<String> seen = new HashSet<>();
            for (var output : SignalPortLegend.outputs(model, scene, sheet.getId(), controller.getId())) {
                SchemaNode cvt = OpticalRouting.node(scene, output.nodeId());
                SchemaEdge edge = model.schemaEdgesOfSheet(scene, sheet.getId()).stream()
                        .filter(e -> e.getId().equals(output.edgeId())).findFirst().orElseThrow();
                boolean forward = edge.getToNodeId().equals(cvt.getId());
                SchemaNode node = OpticalRouting.node(scene, forward ? edge.getFromNodeId() : edge.getToNodeId());
                String from = forward ? edge.getFromPortId() : edge.getToPortId();
                String to = forward ? edge.getToPortId() : edge.getFromPortId();
                CardPort a = OpticalRouting.group(node.getCards(), from), b = OpticalRouting.group(cvt.getCards(), to);
                if (a == null || b == null || !OpticalRouting.fiber(a) || !OpticalRouting.fiber(b)) continue;
                for (int ns = 1; ns <= a.getCount(); ns++) for (int cs = 1; cs <= b.getCount(); cs++) {
                    for (int count : new int[]{8, 10}) {
                        var old = sheet.getOpticalRoutes().stream().filter(r -> r.controllerId().equals(controller.getId())
                                && r.cardId().equals(socket.card()) && r.fiberGroupId().equals(socket.group())
                                && r.fiberSocket() == socket.index()).findFirst().orElse(null);
                        String id = old == null ? UUID.randomUUID().toString() : old.id();
                        OpticalRoute r = new OpticalRoute(id, controller.getId(), socket.card(), socket.group(), socket.index(),
                                edge.getId(), ns, cs, cvt.getId(), output.groupId(), output.port(), count);
                        if (!OpticalRouting.valid(model, scene, sheet.getId(), r)) continue;
                        String key = edge.getId() + "/" + ns + "/" + cs + "/" + output.groupId() + "/" + output.port();
                        if (!seen.add(key)) continue;
                        String label = sheet.getName() + " / " + output.label() + " / Fiber #" + ns + " → #" + cs
                                + " / P" + output.port() + "–" + (output.port() + count - 1);
                        destination.addItem(new Choice(sheet, r, label));
                    }
                }
            }
        }
        // A visible choice is not confirmation: the engineer must select the exact physical path.
        destination.setSelectedIndex(-1);
    }
    public void apply() {
        Choice choice = (Choice) destination.getSelectedItem();
        if (choice == null) throw new IllegalArgumentException(text("select"));
        model.setOpticalRoute(choice.sheet(), choice.route());
    }
    public static void show(java.awt.Component owner, AppModel model, ControllerInstance controller) {
        OpticalRoutingPanel panel = new OpticalRoutingPanel(model, controller);
        while (JOptionPane.showConfirmDialog(owner, panel, text("configure"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            try { panel.apply(); return; }
            catch (IllegalArgumentException ex) { JOptionPane.showMessageDialog(owner, ex.getMessage(), text("configure"), JOptionPane.WARNING_MESSAGE); }
        }
    }
}
