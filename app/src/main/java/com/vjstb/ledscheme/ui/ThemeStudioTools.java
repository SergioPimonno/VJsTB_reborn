package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.theme.VisualTheme;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.*;

final class ThemeStudioTools {
    static final List<String> CABINET_KEYS = List.of("visibility", "add", "shape", "rotation", "type");
    private ThemeStudioTools() {}
    static String t(String key, Object... args) { return UiText.get("themeStudio", key, args); }

    static <T> List<T> cabinetItems(Map<String,T> available, VisualTheme theme) {
        if (theme == null || theme.cabinetMenu() == null) return List.copyOf(available.values());
        return theme.cabinetMenu().stream().filter(available::containsKey).map(available::get).toList();
    }

    static List<RadialMenu.Item> ring(List<RadialMenu.Item> sectors) {
        // Leave room for labels and keep every command reachable on a small display.
        if (sectors.size() <= 8) return sectors;
        int tail = ((sectors.size()-2) / 7) * 7;
        List<RadialMenu.Item> page = List.copyOf(sectors.subList(tail,sectors.size()));
        while (tail > 0) {
            var previous = new java.util.ArrayList<>(sectors.subList(tail-7,tail));
            previous.add(RadialMenu.Item.branch(t("more"),Palette.ACCENT,page));
            page = previous;
            tail -= 7;
        }
        return page;
    }

    static JPanel radial(MainFrame frame, ObjectNode draft, Consumer<ObjectNode> changed) {
        var commands = ThemeRadialCommands.catalog(frame, true);
        var labels = new LinkedHashMap<String,String>();
        var groups = new LinkedHashMap<String,String>();
        for (String key : CABINET_KEYS) {
            labels.put(key, t("radial." + key));
            groups.put(key, t("cabinetGroup"));
        }
        commands.forEach((id, cmd) -> { labels.put(id, cmd.label()); groups.put(id, cmd.group()); });
        DefaultListModel<String> order = new DefaultListModel<>();
        if (draft.path("cabinetMenu").isArray()) draft.path("cabinetMenu").forEach(n -> order.addElement(n.asText()));
        else order.addAll(CABINET_KEYS);
        JList<String> list = new JList<>(order);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setVisibleRowCount(6);
        list.setName("radialOrder");
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l,Object value,int i,boolean sel,boolean focus) {
                return super.getListCellRendererComponent(l, (i+1) + ". " + labels.getOrDefault(value,t("otherContext")), i, sel, focus);
            }
        });
        JComboBox<String> group = new JComboBox<>(groups.values().stream().distinct().toArray(String[]::new));
        JComboBox<String> choices = new JComboBox<>();
        choices.setName("radialChoices");
        choices.setRenderer(new DefaultListCellRenderer(){
            @Override public Component getListCellRendererComponent(JList<?> l,Object value,int i,boolean sel,boolean focus) {
                return super.getListCellRendererComponent(l,labels.getOrDefault(value,""),i,sel,focus);
            }
        });
        JButton add = new JButton(t("addSector"));
        JTextField search = new JTextField(15);
        search.putClientProperty("JTextField.placeholderText", t("commandSearch"));
        Runnable reload = () -> {
            String query = search.getText().strip().toLowerCase(UiText.locale());
            choices.removeAllItems();
            groups.forEach((key,g) -> { if ((query.isEmpty() ? g.equals(group.getSelectedItem()) : (g+" "+labels.get(key)).toLowerCase(UiText.locale()).contains(query)) && !order.contains(key)) choices.addItem(key); });
            add.setEnabled(choices.getItemCount() > 0);
        };
        Runnable save = () -> {
            ObjectNode before = draft.deepCopy();
            var next = draft.putArray("cabinetMenu");
            for (int i=0;i<order.size();i++) next.add(order.get(i));
            changed.accept(before);
            reload.run();
        };
        onText(search,reload);
        group.setSelectedItem(t("stageGroup"));
        group.addActionListener(e -> reload.run());
        add.addActionListener(e -> {
            if (choices.getSelectedItem() instanceof String key) {
                order.addElement(key); list.setSelectedIndex(order.size()-1); save.run();
            }
        });
        JPanel actions = UiKit.wrappingRow(FlowLayout.LEADING, 3, 2);
        JButton up = new JButton(t("up")), down = new JButton(t("down")), remove = new JButton(t("removeSector"));
        Runnable buttons = () -> {
            int i = list.getSelectedIndex(); up.setEnabled(i>0); down.setEnabled(i>=0 && i+1<order.size()); remove.setEnabled(i>=0);
        };
        for (int offset : new int[]{-1,1}) {
            JButton b = offset < 0 ? up : down;
            actions.add(b);
            b.addActionListener(e -> {
                int i=list.getSelectedIndex();
                String id=order.remove(i); order.add(i+offset,id); list.setSelectedIndex(i+offset); save.run();
            });
        }
        actions.add(remove);
        remove.addActionListener(e -> {
            int i=list.getSelectedIndex(); order.remove(i); list.setSelectedIndex(Math.min(i,order.size()-1)); save.run();
        });
        list.addListSelectionListener(e -> buttons.run());
        if (!order.isEmpty()) list.setSelectedIndex(0);
        reload.run(); buttons.run();
        JPanel tools = new JPanel(new GridLayout(0,1,0,4));
        tools.add(search); tools.add(new JLabel(t("category"))); tools.add(group); tools.add(choices); tools.add(add);
        JPanel body = new JPanel(new BorderLayout(0,8));
        body.add(tools,BorderLayout.NORTH); body.add(new JScrollPane(list)); body.add(actions,BorderLayout.SOUTH);
        JPanel result = new JPanel(new BorderLayout(0,8));
        result.add(body,BorderLayout.NORTH);
        JButton preview = btn("tryRing", () -> {
            var sectors = new java.util.ArrayList<RadialMenu.Item>();
            for (int i=0;i<order.size();i++) {
                final int index=i;
                String label=labels.getOrDefault(order.get(i),t("otherContext"));
                sectors.add(RadialMenu.Item.leaf(label,Palette.ACCENT,()->list.setSelectedIndex(index)));
            }
            Point p=list.getLocationOnScreen();
            RadialMenu.show(list,p.x+list.getWidth()/2,p.y+list.getHeight()/2,ring(sectors));
        });
        JPanel previewRow=new JPanel(new FlowLayout(FlowLayout.LEADING));
        previewRow.add(preview);
        result.add(previewRow,BorderLayout.CENTER);
        result.add(new JLabel("<html>"+t("radialHint")+"</html>"),BorderLayout.SOUTH);
        return result;
    }

    static void onText(JTextField field, Runnable changed) {
        field.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { changed.run(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { changed.run(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { changed.run(); }
        });
    }

    static JButton btn(String key,Runnable run) {
        JButton button=new JButton(t(key));
        button.addActionListener(e->run.run());
        return button;
    }
}
