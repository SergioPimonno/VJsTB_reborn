package com.vjstb.ledscheme.ui;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.theme.*;
import java.awt.*;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;

/** Browsing and preview use a separate draft. Only an explicit startup selection changes the active choice. */
final class ThemeBrowser extends JDialog {
    private record Item(String id, String name, boolean builtIn, ObjectNode document) {
        @Override public String toString() { return name; }
    }
    private final MainFrame main;
    private final SettingsManager settings;
    private final Consumer<String> updated;
    private final JList<Item> themes = new JList<>(), styles = new JList<>();
    private final JTabbedPane tabs = new JTabbedPane();
    private final JPanel sample = new JPanel(new BorderLayout(10,10));
    private final JPanel actions = UiKit.wrappingRow(FlowLayout.LEADING,6,4);
    private String startup;
    private boolean loading, launching, rendering;
    private ObjectNode desired;
    private String renderedKey;
    private final javax.swing.Timer renderDelay = new javax.swing.Timer(300, e -> renderSelected());
    private final java.util.Map<String,java.awt.image.BufferedImage> previews = new java.util.LinkedHashMap<>();
    private final JPanel thumbnail = new JPanel() {
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            var image = previews.get(renderedKey);
            if (image == null) return;
            double scale = Math.min((double)getWidth()/image.getWidth(),(double)getHeight()/image.getHeight());
            int w = (int)Math.round(image.getWidth()*scale), h = (int)Math.round(image.getHeight()*scale);
            Graphics2D g = (Graphics2D)graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(image,(getWidth()-w)/2,(getHeight()-h)/2,w,h,null);
            } finally { g.dispose(); }
        }
    };

    ThemeBrowser(Window owner, SettingsManager settings, Consumer<String> updated) {
        super(owner,t("browser"),ModalityType.DOCUMENT_MODAL);
        Window window = owner;
        while (window != null && !(window instanceof MainFrame)) window = window.getOwner();
        main = window instanceof MainFrame f ? f : null;
        this.settings = settings;
        renderDelay.setRepeats(false);
        thumbnail.setLayout(new BorderLayout());
        thumbnail.setOpaque(false);
        this.updated = updated;
        tabs.addTab(t("themes"),new JScrollPane(themes));
        tabs.addTab(t("styles"),new JScrollPane(styles));
        for (var list : List.of(themes, styles)) {
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.setFixedCellHeight(32);
            list.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) showSelection(); });
        }
        tabs.addChangeListener(e -> showSelection());
        var split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,tabs,sample);
        split.setDividerLocation(236);
        add(split);
        add(actions,BorderLayout.SOUTH);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(Math.min(960,owner.getWidth()), Math.min(540,owner.getHeight()));
        setLocationRelativeTo(owner);
        reload(null);
    }

    private static String t(String key,Object... args) { return UiText.get("themeLibrary",key,args); }

    private void reload(String id) {
        loading = true;
        try {
            var snapshot = ThemeLibrary.snapshot();
            startup = snapshot.selectedId();
            var tm = new DefaultListModel<Item>();
            for (String key : BuiltInThemes.IDS) {
                var theme = BuiltInThemes.load(key);
                tm.addElement(new Item(key,theme.name(),true,ThemeDraft.initial(theme)));
            }
            var names = new java.util.HashMap<String,Integer>();
            for (var item : java.util.Collections.list(tm.elements())) names.merge(item.name(),1,Integer::sum);
            for (var entry : snapshot.entries()) names.merge(entry.name(),1,Integer::sum);
            for (var entry : snapshot.entries()) {
                String name = names.get(entry.name()) == 1 ? entry.name() : entry.name()+" ["+entry.id().substring(0,8)+"]";
                tm.addElement(new Item(entry.id(),name,false,ThemeDraft.initial(ThemeLibrary.load(entry.id()))));
            }
            var sm = new DefaultListModel<Item>();
            for (var style : ThemeStyles.list())
                sm.addElement(new Item(style.id(),style.name(),style.builtIn(),style.appearance()));
            String base = themes.getSelectedValue() == null ? startup : themes.getSelectedValue().id();
            themes.setModel(tm);
            styles.setModel(sm);
            for (var list : List.of(themes,styles)) {
                int selected = 0;
                for (int i=0; i<list.getModel().getSize(); i++) {
                    var key = list.getModel().getElementAt(i).id();
                    if (key.equals(id)) { selected = i; break; }
                    if (list == themes && key.equals(base)) selected = i;
                }
                list.setSelectedIndex(selected);
            }
        } catch (IOException e) { error(e); }
        finally { loading = false; }
        showSelection();
    }

    private void showSelection() {
        if (loading) return;
        boolean style = tabs.getSelectedIndex() == 1;
        var item = (style ? styles : themes).getSelectedValue();
        var base = themes.getSelectedValue();
        if (item == null || base == null) return;
        ObjectNode doc = base.document().deepCopy();
        if (style) ThemeStyles.apply(item.document(),doc);
        sample.removeAll();
        sample.setBorder(BorderFactory.createEmptyBorder(18,18,18,18));
        var colors = doc.path("colors");
        Color bg = Color.decode(colors.path("background").asText());
        Color fg = Color.decode(colors.path("text").asText());
        Color surface = Color.decode(colors.path("surface").asText());
        Color accent = Color.decode(colors.path("accent").asText());
        sample.setBackground(bg);
        JPanel header = new JPanel(new GridLayout(0,1,0,5));
        header.setOpaque(false);
        var title = new JLabel(item.name());
        title.putClientProperty("html.disable",true);
        title.setFont(title.getFont().deriveFont(Font.BOLD,22f));
        title.setForeground(fg);
        header.add(title);
        String description = style ? t("onTheme",base.name()) : item.id().equals(startup) ? t("startup",base.name()) :
                item.builtIn() ? t("builtin") : t("savedTheme");
        var hint = new JLabel(description);
        hint.putClientProperty("html.disable",true);
        hint.setForeground(fg); header.add(hint);
        sample.add(header,BorderLayout.NORTH);
        JPanel chips = new JPanel(new GridLayout(1,4,6,0));
        chips.setOpaque(false);
        for (Color color : List.of(bg,surface,fg,accent)) {
            JPanel chip = new JPanel();
            chip.setBackground(color);
            chip.setBorder(BorderFactory.createLineBorder(fg));
            chips.add(chip);
        }
        chips.setPreferredSize(new Dimension(200,26));
        sample.add(chips,BorderLayout.SOUTH);
        desired = doc;
        String key = doc.toString();
        thumbnail.removeAll();
        if (!key.equals(renderedKey) || !previews.containsKey(key)) {
            renderedKey = key;
            if (!previews.containsKey(key)) {
                var pending = new JLabel(t("loadingPreview"),SwingConstants.CENTER);
                pending.setForeground(fg); thumbnail.add(pending);
                renderDelay.restart();
            }
        }
        sample.add(thumbnail);
        actions.removeAll();
        action("view",() -> launch(doc,base.id(),true,true),!launching);
        if (style) {
            action("createStyled",() -> {
                var draft = doc.deepCopy();
                String name = JOptionPane.showInputDialog(this,t("themeName"),base.name()+" · "+item.name());
                if (name == null || name.isBlank()) return;
                draft.put("name",name.strip());
                var saved = ThemeLibrary.save(null,draft.toString());
                tabs.setSelectedIndex(0); reload(saved.id()); updated.accept(saved.id());
            },true);
        } else {
            action("select",() -> {ThemeLibrary.select(item.id());reload(item.id());updated.accept(item.id());},!item.id().equals(startup));
            action("import",() -> {String imported = SettingsDialog.importTheme(this); if (imported != null) {reload(imported);updated.accept(imported);}},true);
            if (Modules.isEnabled(Modules.THEME_DESIGNER)) {
                action("new",() -> launch(ThemeStudioSession.draft(BuiltInThemes.NEW,true,settings),null,true,false),!launching);
                action("copy",() -> launch(ThemeStudioSession.draft(item.id(),true,settings),item.id(),true,false),!launching);
                action("edit",() -> launch(doc,item.id(),false,false),!launching && !item.builtIn());
            }
            action("extract",() -> {
                String name=JOptionPane.showInputDialog(this,t("styleName"),item.name());
                if (name==null || name.isBlank()) return;
                String id=ThemeStyles.save(name,ThemeStore.parse(doc.toString()));
                tabs.setSelectedIndex(1); reload(id);
            },true);
        }
        action("delete",() -> {
            String confirmation = style ? "confirmDeleteStyle" : item.id().equals(startup) ? "confirmActive" : "confirmDelete";
            if (JOptionPane.showConfirmDialog(this,t(confirmation,item.name()),t("delete"),
                    JOptionPane.OK_CANCEL_OPTION,JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) return;
            if (style) ThemeLibrary.deleteStyle(item.id());
            else ThemeLibrary.delete(item.id());
            reload(null); updated.accept(null);
        },!item.builtIn() && !launching);
        revalidate(); repaint();
    }

    private void renderSelected() {
        if (rendering || !isShowing() || desired == null || previews.containsKey(renderedKey)) return;
        String key = renderedKey;
        rendering = true;
        try {
            ThemeStudioSession.thumbnail(main,settings,desired,image -> {
                if (!isDisplayable() || image == null) return;
                if (previews.size() >= 12) previews.remove(previews.keySet().iterator().next());
                previews.put(key,image);
                if (key.equals(renderedKey)) { thumbnail.removeAll();thumbnail.revalidate();thumbnail.repaint(); }
            }, () -> {
                rendering = false;
                if (isShowing() && !key.equals(renderedKey)) renderDelay.restart();
            }, ex -> thumbnailFailed(key));
        } catch (IOException ex) { rendering = false; thumbnailFailed(key); }
    }

    private void thumbnailFailed(String key) {
        if (!key.equals(renderedKey) || !isDisplayable()) return;
        thumbnail.removeAll();
        var label = new JLabel(t("fullPreview"),SwingConstants.CENTER);
        label.setForeground(Color.decode(desired.path("colors").path("text").asText()));
        thumbnail.add(label); thumbnail.revalidate(); thumbnail.repaint();
    }

    private void launch(ObjectNode doc,String id,boolean copy,boolean previewOnly) throws IOException {
        launching = true; showSelection();
        try {
            ThemeStudioSession.launch(main,settings,id,copy,doc.deepCopy(),previewOnly,saved -> {
                reload(saved); updated.accept(saved);
            }, () -> {launching = false;showSelection();},this::error);
        } catch (IOException | RuntimeException e) { launching = false;showSelection();throw e; }
    }

    @FunctionalInterface private interface Task { void run() throws IOException; }
    private void action(String key,Task task,boolean enabled) {
        var button = new JButton(t(key)); button.setEnabled(enabled);
        button.addActionListener(e -> { try {task.run();} catch(IOException ex){error(ex);} });
        actions.add(button);
    }

    private void error(IOException ex) {
        JOptionPane.showMessageDialog(this,t("error",ex.getLocalizedMessage()),getTitle(),JOptionPane.ERROR_MESSAGE);
    }
}
