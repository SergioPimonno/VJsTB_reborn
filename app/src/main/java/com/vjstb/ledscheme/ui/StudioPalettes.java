package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.vjstb.ledscheme.i18n.UiText;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;

import static com.vjstb.ledscheme.ui.ThemeStudioTools.*;

/** The preview palettes and the installed tool windows share the same theme window definitions. */
final class StudioPalettes {
    private final JDialog owner;
    private final MainFrame frame;
    private final ObjectNode draft;
    private final ThemeElementDesigner designer;
    private final Consumer<ObjectNode> track;
    private final Map<String,JDialog> visible=new LinkedHashMap<>();


    StudioPalettes(JDialog owner,MainFrame frame,ObjectNode draft,ThemeElementDesigner designer,Consumer<ObjectNode> track){
        this.owner=owner;this.frame=frame;this.draft=draft;this.designer=designer;this.track=track;
    }
    private ArrayNode windows(){return (ArrayNode)draft.get("windows");}
    private static ArrayNode buttons(JsonNode win){return (ArrayNode)win.get("buttons");}
    private static String label(JsonNode node){return node.path(UiText.en()?"en":"ru").asText();}
    void menu(){
        JPopupMenu menu=new JPopupMenu();
        menu.add(t("createPalette")).addActionListener(e->create());
        for(JsonNode win:windows()) if(win.has("floating"))
            menu.add(label(win.path("title"))).addActionListener(e->{var d=visible.get(win.path("id").asText()); if(d!=null){d.setVisible(true);d.toFront();}});
        Point p=MouseInfo.getPointerInfo().getLocation();
        SwingUtilities.convertPointFromScreen(p,owner.getRootPane());menu.show(owner.getRootPane(),p.x,p.y);
    }
    void newButton() {
        var windows = new ArrayList<ObjectNode>();
        for (var node : windows()) if (node.has("floating")) windows.add((ObjectNode)node);
        ObjectNode win;
        if (windows.isEmpty()) win=create();
        else {
            JComboBox<String> choices=new JComboBox<>();
            windows.forEach(w -> choices.addItem(label(w.path("title"))));
            choices.addItem(t("createPalette"));
            if (JOptionPane.showConfirmDialog(owner,choices,t("commandButton"),JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION) return;
            int index=choices.getSelectedIndex();
            win=index==windows.size()?create():windows.get(index);
        }
        if (win!=null) addCommand(win);
    }
    ObjectNode create(){
        if(windows().size()>=8){JOptionPane.showMessageDialog(owner,t("maxPanels"));return null;}
        String name=JOptionPane.showInputDialog(owner,t("paletteName"),t("palette"));
        if(name==null || name.isBlank()) return null;
        if(name.trim().length()>80){JOptionPane.showMessageDialog(owner,t("nameLimit"));return null;}
        ObjectNode before=draft.deepCopy();
        ObjectNode win=windows().addObject().put("id","p"+UUID.randomUUID().toString().substring(0,12)).put("columns",1);
        win.putObject("title").put("ru",name.trim()).put("en",name.trim());
        win.putArray("buttons");
        win.putObject("floating").put("x",owner.getX()+owner.getWidth()-290-frame.getX()).put("y",owner.getY()+110-frame.getY());
        sync();track.accept(before);return win;
    }
    void sync(){
        visible.values().forEach(Window::dispose);visible.clear();
        if (!owner.isShowing())return;
        for(JsonNode win:windows()) if(win.has("floating")) show((ObjectNode)win);
    }
    private void show(ObjectNode win){
        JDialog dialog=new JDialog(owner,label(win.path("title")),Dialog.ModalityType.MODELESS);
        String id=win.path("id").asText();
        visible.put(id,dialog);
        dialog.setType(Window.Type.UTILITY);
        dialog.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
        JPanel items=new JPanel(new GridLayout(0,win.path("columns").asInt(1),3,3));
        if(buttons(win).isEmpty())items.add(new JLabel(t("dropHere"),SwingConstants.CENTER));
        for(JsonNode button:buttons(win)){
            JButton b=new JButton(label(button.path("label")));
            ThemeControls.applyButtonStyle(b, button.path("style").asText());
            b.setToolTipText(t("dragTool"));
            b.addMouseListener(new MouseAdapter(){
                private Point start;
                @Override public void mousePressed(MouseEvent e){start=e.getLocationOnScreen();}
                @Override public void mouseReleased(MouseEvent e){
                    if(start==null || !SwingUtilities.isLeftMouseButton(e) || start.distance(e.getLocationOnScreen())<5)return;
                    transfer(win,button,e.getLocationOnScreen());
                }
            });
            JPopupMenu context=new JPopupMenu();
            JMenu styles = new JMenu(ThemeDraft.t("style"));
            for (String style : com.vjstb.ledscheme.theme.VisualTheme.BUTTON_STYLES) {
                styles.add(t("style." + style)).addActionListener(e -> {
                    ObjectNode before = draft.deepCopy();
                    if ("standard".equals(style)) ((ObjectNode)button).remove("style");
                    else ((ObjectNode)button).put("style",style);
                    sync(); track.accept(before);
                });
            }
            context.add(styles);
            context.add(t("removeTool")).addActionListener(e->{ObjectNode before=draft.deepCopy();remove(win,button);restoreIfUnused(button);sync();designer.refresh();track.accept(before);});
            b.setComponentPopupMenu(context);items.add(b);
        }
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.LEADING));
        JButton plus=btn("command",()->addCommand(win));actions.add(plus);
        JButton options=new JButton("⋮");options.setToolTipText(t("panels"));actions.add(options);
        options.addActionListener(e->{
            JPopupMenu menu=new JPopupMenu();
            menu.add(t("removePalette")).addActionListener(ev->{
                ObjectNode before=draft.deepCopy();
                for(int i=0;i<windows().size();i++)if(win==windows().get(i)){windows().remove(i);break;}
                buttons(win).forEach(this::restoreIfUnused);
                sync();designer.refresh();track.accept(before);
            });menu.show(options,0,options.getHeight());
        });
        dialog.add(new JScrollPane(items));dialog.add(actions,BorderLayout.SOUTH);dialog.pack();
        dialog.setSize(Math.min(owner.getWidth(),Math.max(220,dialog.getWidth())),Math.min(owner.getHeight(),Math.max(95,dialog.getHeight())));
        int x=frame.getX()+win.path("floating").path("x").asInt(), y=frame.getY()+win.path("floating").path("y").asInt();
        dialog.setLocation(x,y);
        if(Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices())
                .noneMatch(d->d.getDefaultConfiguration().getBounds().contains(x+24,y+10))) dialog.setLocationRelativeTo(owner);
        dialog.addComponentListener(new ComponentAdapter(){
            @Override public void componentMoved(ComponentEvent e){if(dialog.isShowing())win.withObject("/floating")
                    .put("x",dialog.getX()-frame.getX()).put("y",dialog.getY()-frame.getY());}
        });
        dialog.setVisible(true);
    }
    private ObjectNode target(Point p){
        for(JsonNode win:windows()){
            JDialog d=visible.get(win.path("id").asText());
            if(d!=null && d.isShowing() && d.getBounds().contains(p))return (ObjectNode)win;
        }
        return null;
    }
    private boolean hasRoom(ObjectNode target){
        if(buttons(target).size()<64)return true;
        JOptionPane.showMessageDialog(owner,t("maxTools"));return false;
    }
    boolean receive(String id,String caption,Point point){
        ObjectNode win=target(point);
        if(win==null)return false;
        if(hasRoom(win)){
            ObjectNode before=draft.deepCopy();
            String text=caption.length()>80?caption.substring(0,80):caption;
            buttons(win).addObject().put("action","element:"+id).putObject("label").put("ru",text).put("en",text);
            designer.markInPalette(id);sync();track.accept(before);
        }
        return true;
    }
    private void transfer(ObjectNode from,JsonNode button,Point point){
        ObjectNode to=target(point);
        if(to==from || (to!=null && !hasRoom(to)))return;
        ObjectNode before=draft.deepCopy();
        String action=button.path("action").asText();
        if(to!=null) buttons(to).add(button.deepCopy());
        else if(!action.startsWith("element:") || !designer.dropFromPalette(action.substring(8),point))return;
        remove(from,button);sync();track.accept(before);
    }
    private static void remove(ObjectNode win,JsonNode button){
        for(int i=0;i<buttons(win).size();i++)if(buttons(win).get(i)==button){buttons(win).remove(i);return;}
    }
    private void restoreIfUnused(JsonNode button){
        String action=button.path("action").asText();
        if(!action.startsWith("element:"))return;
        for(JsonNode win:windows()) for(JsonNode b:buttons(win)) if(b.path("action").asText().equals(action))return;
        if(draft.path("elements") instanceof ObjectNode map) map.remove(action.substring(8));
    }
    private void addCommand(ObjectNode win){
        if(!hasRoom(win))return;
        var catalog = ThemeRadialCommands.catalog(frame, true);
        var options = new DefaultListModel<String>();
        var list = new JList<>(options);
        list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        list.setVisibleRowCount(13);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> view,Object id,int i,boolean selected,boolean focus) {
                var entry = catalog.get(id);
                return super.getListCellRendererComponent(view,entry.group() + "  ›  " + entry.label(),i,selected,focus);
            }
        });
        var search = new JTextField(27);
        search.putClientProperty("JTextField.placeholderText", t("commandSearch"));
        var groups = new JComboBox<String>();
        groups.addItem(t("allCommands"));
        catalog.values().stream().map(ThemeRadialCommands.Entry::group).distinct().forEach(groups::addItem);
        Runnable filter = () -> {
            options.clear();
            catalog.forEach((id,entry) -> {
                String text = entry.group() + " " + entry.label();
                if ((groups.getSelectedIndex() == 0 || entry.group().equals(groups.getSelectedItem()))
                        && SettingsDialog.matches(text,search.getText())) options.addElement(id);
            });
            if (!options.isEmpty()) list.setSelectedIndex(0);
        };
        onText(search, filter);
        groups.addActionListener(e -> filter.run());
        filter.run();
        JPanel header = new JPanel(new BorderLayout(5,0));
        header.add(groups,BorderLayout.WEST); header.add(search);
        JPanel panel = new JPanel(new BorderLayout(0,6));
        panel.add(header,BorderLayout.NORTH);
        JScrollPane results = new JScrollPane(list);
        results.setPreferredSize(new Dimension(540,295));
        panel.add(results);
        if (JOptionPane.showConfirmDialog(owner,panel,t("command"),JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION || list.isSelectionEmpty()) return;
        var ids = list.getSelectedValuesList();
        if (buttons(win).size() + ids.size() > 64) { JOptionPane.showMessageDialog(owner,t("maxTools")); return; }
        ObjectNode before = draft.deepCopy();
        for (String id : ids) {
            String label = catalog.get(id).label();
            String code = UiText.codeOf(label);
            var labels = buttons(win).addObject().put("action",id).putObject("label");
            for (String language : List.of("ru","en")) {
                String translated = label;
                if (code != null && code.contains(".")) {
                    int dot = code.indexOf('.');
                    translated = ResourceBundle.getBundle("i18n."+code.substring(0,dot),Locale.forLanguageTag(language))
                            .getString(code.substring(dot+1));
                }
                translated = translated.replaceAll("<[^>]*>", "").replace('<',' ').replaceAll("[\\p{Cntrl}\\p{Cf}]"," ").strip();
                if (translated.isEmpty()) translated = t("command");
                labels.put(language, translated.substring(0, Math.min(translated.length(),80)));
            }
        }
        sync(); track.accept(before);
    }
}
