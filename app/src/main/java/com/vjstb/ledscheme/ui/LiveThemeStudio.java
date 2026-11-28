package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.theme.schema.ThemeContract;

import com.vjstb.ledscheme.theme.ThemeCodec;

import com.fasterxml.jackson.databind.node.*;
import com.formdev.flatlaf.FlatLaf;
import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.theme.BuiltInThemes;
import java.awt.*;
import java.awt.event.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import javax.swing.*;

import static com.vjstb.ledscheme.ui.ThemeStudioTools.*;

/** Edits a disposable running copy of the main window. Only Save returns a theme to the library. */
final class LiveThemeStudio extends JDialog {
    private final MainFrame frame;
    private final SettingsManager settings;
    private final Path session;
    private final ObjectNode draft;
    private final ThemeElementDesigner designer;
    private final JTextField name;
    private final JPanel inspector = new JPanel(new BorderLayout(0,8));
    private final JLabel inspectorTitle = new JLabel();
    private ThemeElementCatalog.Item inspected;
    private final JButton notes=new JButton();
    private final JButton classic=btn("applyClassic",()->applyBase("builtin-classic"));
    private final StudioPalettes palettes;
    private final ObjectNode initial;
    private final javax.swing.Timer redraw = new javax.swing.Timer(120,e -> redrawFaces());
    private void redrawFaces() {
        ThemeControls.previewFaces(frame.getContentPane(),StartupTheme.active().controls());
        frame.validate();
        designer.refresh();
    }

    LiveThemeStudio(MainFrame frame, SettingsManager settings, Path session, ObjectNode draft) {
        super(frame,ThemeDraft.t("title"),false);
        this.frame=frame;
        redraw.setRepeats(false);
        this.settings=settings;
        this.session=session;
        this.draft=draft;
        initial=draft.deepCopy();
        name=new JTextField(draft.path("name").asText(),18);
        designer=new ThemeElementDesigner(draft,frame);
        palettes=new StudioPalettes(this,frame,draft,designer,this::track);
        designer.setPaletteDrop(palettes::receive);
        designer.setParameterDrop(this::receiveParameter);
        designer.onInspect(this::inspect);
        designer.onAddLayer(this::addLayerMenu);
        designer.onLayoutChange(this::updateNotes);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { closeStudio(); }
        });
        JPanel top=new JPanel(new BorderLayout(8,0));
        JPanel bar=new JPanel(new WrapLayout(FlowLayout.LEADING,5,4));
        JLabel caption=new JLabel(ThemeDraft.t("name"));
        caption.setLabelFor(name);
        bar.add(caption);
        bar.add(name);
        JButton addElement = new JButton("+ " + t("add"));
        addElement.setName("addElement");
        addElement.addActionListener(e -> {
            JPopupMenu menu = new JPopupMenu();
            menu.add(inspectorMenu());
            addInstrumentMenu(menu);
            menu.add(t("commandButton")).addActionListener(a -> palettes.newButton());
            menu.add(t("stageGroup")).addActionListener(a -> editStages());
            menu.add(t("createPalette")).addActionListener(a -> palettes.create());
            menu.add(t("radial")).addActionListener(a -> radial());
            menu.show(addElement,0,addElement.getHeight());
        });
        bar.add(addElement);
        bar.add(classic);
        bar.add(btn("appearance",this::appearance));
        JButton radialEditor = btn("radial", this::radial);
        radialEditor.setName("radialEditor");
        bar.add(radialEditor);
        designer.addHistoryButtons(bar);
        JButton more = new JButton(t("more"));
        more.addActionListener(e -> {
            JPopupMenu menu = new JPopupMenu();
            JMenu bases = new JMenu(t("base"));
            for (String id : BuiltInThemes.IDS) bases.add(BuiltInThemes.load(id).name()).addActionListener(a->applyBase(id));
            menu.add(bases);
            menu.add(t("panels")).addActionListener(a -> palettes.menu());
            menu.add(ThemeDraft.t("save")).addActionListener(a -> export());
            menu.show(more,0,more.getHeight());
        });
        bar.add(more);
        top.add(bar);
        notes.setName("requiredStages");
        notes.addActionListener(e->editStages());
        top.add(notes,BorderLayout.LINE_END);
        add(top,BorderLayout.NORTH);
        JPanel editor = new JPanel(new BorderLayout(6,0));
        editor.add(designer, BorderLayout.CENTER);
        inspector.setPreferredSize(new Dimension(250,220));
        inspector.setBorder(BorderFactory.createEmptyBorder(10,8,8,10));
        inspectorTitle.setFont(inspectorTitle.getFont().deriveFont(Font.BOLD));
        inspector.add(inspectorTitle, BorderLayout.NORTH);
        editor.add(inspector, BorderLayout.EAST);
        inspect(null);
        add(editor);
        JPanel bottom=new JPanel(new BorderLayout());
        JPanel finish=new JPanel(new FlowLayout(FlowLayout.TRAILING));
        finish.add(btn("save",()->finish("saved.json",0)));
        finish.add(btn("close",this::closeStudio));
        bottom.add(finish,BorderLayout.LINE_END);
        add(bottom,BorderLayout.SOUTH);
        Rectangle usable=GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(usable.width,1500),Math.min(usable.height,930));
        setLocationRelativeTo(frame);
        updateNotes();
        addWindowListener(new WindowAdapter(){
            @Override public void windowOpened(WindowEvent event){ palettes.sync(); }
        });
    }

    private static String stageName(String id) { return StageSwitcher.displayName(StageNavigation.nativeId(id)); }
    private void updateNotes(){
        var messages = review(draft);
        String text = messages.isEmpty() ? t("reviewOk") : String.join(" • ",messages);
        notes.setText(messages.isEmpty()?t("reviewButton"):"!  " + t("reviewCount",messages.size()));
        notes.setForeground(messages.isEmpty()?UIManager.getColor("Label.foreground"):new Color(0xED9D29));
        notes.setToolTipText(text);
        notes.getAccessibleContext().setAccessibleName(text);
        classic.setVisible(draft.path("stages").size() == 1 && ThemeContract.SETUP.equals(draft.path("stages").path(0).asText()));
    }
    private List<String> review(ObjectNode state) {
        var issues = ThemeWorkflowReview.notes(state,state.path("workflow").asText("selected"),ThemeWorkflowReview.access(frame,state),
                Modules.isEnabled(Modules.SCENE_3D),Modules.isEnabled(Modules.CONTENT_PREVIEW));
        issues.addAll(ThemeElementCatalog.attachmentNotes(frame,state));
        return issues;
    }

    private void editStages(){
        ObjectNode previous=draft.deepCopy(), next=draft.deepCopy();
        JPanel options=new JPanel(new BorderLayout(8,8));
        JPanel checklist=new JPanel(new GridLayout(0,1,0,4));
        options.add(checklist,BorderLayout.NORTH);
        checklist.add(new JLabel(t("purpose")));
        List<String> workflows=ThemeWorkflowReview.WORKFLOWS;
        JComboBox<String> purpose=new JComboBox<>(workflows.stream().map(w->t("work."+w)).toArray(String[]::new));
        purpose.setSelectedIndex(Math.max(0,workflows.indexOf(next.path("workflow").asText("selected"))));
        checklist.add(purpose);
        checklist.add(new JLabel(t("stagesHint")));
        var choices=new java.util.LinkedHashMap<String,JCheckBox>();
        var selectedStages = new java.util.HashSet<String>();
        if (draft.has("stages")) draft.path("stages").forEach(n -> selectedStages.add(n.asText()));
        else selectedStages.addAll(ThemeContract.stages());
        selectedStages.add(ThemeContract.SETUP);
        JTextArea report=new JTextArea(7,43);
        report.setEditable(false); report.setLineWrap(true); report.setWrapStyleWord(true);
        report.setFont(new JLabel().getFont());
        Runnable refresh=()->{
            String profile=workflows.get(purpose.getSelectedIndex());
            if (profile.equals("selected")) next.remove("workflow"); else next.put("workflow",profile);
            ArrayNode list=next.putArray("stages");
            for(String key:ThemeContract.stages()){
                JCheckBox choice=choices.get(key);
                if(choice==null ? selectedStages.contains(key) : choice.isSelected()) list.add(key);
            }
            var lines=review(next);
            report.setText((lines.isEmpty()?t("reviewOk"):String.join("\n",lines))+"\n\n"+t("optional."+profile));
            report.setCaretPosition(0);
        };
        for (String key : ThemeContract.stages()) {
            if (!StageSwitcher.moduleEnabled(StageNavigation.nativeId(key))) continue;
            boolean mandatory = ThemeContract.SETUP.equals(key);
            JCheckBox box = new JCheckBox(mandatory ? t("setupRequired") : stageName(key), selectedStages.contains(key));
            if (mandatory) box.setEnabled(false);
            choices.put(key,box); checklist.add(box);
            box.addActionListener(e->refresh.run());
        }
        purpose.addActionListener(e->refresh.run());
        refresh.run();
        options.add(new JScrollPane(report));
        if(JOptionPane.showConfirmDialog(this,options,t("chooseStages"),JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION) return;
        if(!previous.equals(next)){draft.setAll(next); if (!next.has("workflow")) draft.remove("workflow"); refreshDraft();track(previous);}
    }
    private void track(ObjectNode before){
        designer.trackDraft(before,()->{previewStyle();refreshDraft();inspect(inspected);});
        updateNotes();
    }
    private void refreshDraft() {
        try {
            StartupTheme.preview(ThemeCodec.parse(draft.toString()));
            frame.studioStagesChanged();
            ThemeControls.previewFaces(frame.getContentPane(),StartupTheme.active().controls());
            frame.validate();
            palettes.sync();
            designer.refresh();
            updateNotes();
        } catch(IOException e){error(e);}
    }
    private void applyBase(String id){
        if (JOptionPane.showConfirmDialog(this,t("replace"),BuiltInThemes.load(id).name(),JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION) return;
        ObjectNode before=draft.deepCopy();
        draft.removeAll();
        draft.setAll(ThemeDraft.initial(BuiltInThemes.load(id)));
        if(!finish("draft.json",ThemeStudioSession.SWITCH_BASE)) {draft.removeAll(); draft.setAll(before);}
    }
    private void showInspector(String title, JComponent content) {
        inspectorTitle.setText(title);
        inspectorTitle.setToolTipText(title);
        var layout = (BorderLayout)inspector.getLayout();
        var old = layout.getLayoutComponent(BorderLayout.CENTER);
        if (old != null) inspector.remove(old);
        inspector.add(UiKit.widthTrackingScroll(content), BorderLayout.CENTER);
        inspector.revalidate();
        inspector.repaint();
    }

    private List<String> freeInspectorModes(String currentId) {
        var free = new java.util.ArrayList<>(com.vjstb.ledscheme.theme.VisualTheme.InspectorLayer.MODES);
        if (!Modules.isEnabled(Modules.STRUCTURE))
            free.removeIf(com.vjstb.ledscheme.theme.VisualTheme.InspectorLayer::needsStructure);
        for (var layer : draft.path("inspectors")) {
            if (!layer.path("id").asText().equals(currentId)) free.remove(layer.path("mode").asText());
        }
        return free;
    }

    private JMenu inspectorMenu() {
        JMenu menu = new JMenu(t("inspectorLayer"));
        menu.setName("addInspector");
        for (String mode : freeInspectorModes(null)) {
            var entry = menu.add(t("mode." + mode));
            entry.setName("addInspector." + mode);
            entry.addActionListener(e -> addInspector(mode));
        }
        if (menu.getItemCount() == 0) menu.add(t("noFreeMode")).setEnabled(false);
        return menu;
    }

    private void addLayerMenu(JButton source) {
        JPopupMenu menu = new JPopupMenu();
        menu.add(inspectorMenu());
        addInstrumentMenu(menu);
        menu.add(t("createPalette")).addActionListener(e -> palettes.create());
        menu.add(t("commandButton")).addActionListener(e -> palettes.newButton());
        menu.show(source, 0, source.getHeight());
    }

    private void addInstrumentMenu(JPopupMenu menu) {
        for (String kind : List.of("indicator","slider","number")) {
            JMenu group = new JMenu(t("widget."+kind));
            for (String binding : com.vjstb.ledscheme.theme.VisualTheme.Instrument.choices(kind)) {
                var entry = group.add(t("value."+binding));
                entry.setName("add."+kind+"."+binding);
                entry.addActionListener(e -> {
                    if (draft.path("instruments").size() >= 64) {
                        JOptionPane.showMessageDialog(this,t("widget.limit"));
                        return;
                    }
                    var before = draft.deepCopy();
                    String role = StageNavigation.controlId(frame.designerStage());
                    String id = "w"+java.util.UUID.randomUUID().toString().substring(0,18);
                    draft.withArray("instruments").addObject().put("id",id).put("stage",role == null ? "libraries" : role.substring(6))
                            .put("kind",kind).put("binding",binding);
                    refreshDraft();
                    designer.selectInspector(id);
                    track(before);
                });
            }
            menu.add(group);
        }
        var catalog = menu.add(t("addFromCatalog"));
        catalog.setName("add.parameter");
        catalog.addActionListener(e -> {
            var chosen = ParameterPicker.choose(this, null);
            if (chosen != null) addInstrument(null, chosen.kind(), chosen.parameter().id());
        });
    }

    /** The view chooser last offered after a drop; kept so a test can drive it without a native popup window. */
    JPopupMenu viewsMenu;

    private static boolean english() { return "en".equals(com.vjstb.ledscheme.i18n.UiText.locale().getLanguage()); }

    /** A value carried from a panel was dropped: offer the views that fit it, then place the instrument. */
    private void receiveParameter(String id, String stageKey, Point screen) {
        var parameter = com.vjstb.ledscheme.theme.ParameterCatalog.find(id);
        if (parameter == null) return;
        JPopupMenu menu = new JPopupMenu(parameter.display(english()));
        menu.setName("parameterViews");
        viewsMenu = menu;
        for (String kind : parameter.views()) {
            var item = menu.add(t("widget." + kind));
            item.setName("view." + kind);
            item.addActionListener(e -> addInstrument(stageKey, kind, id));
        }
        Point at = new Point(screen);
        SwingUtilities.convertPointFromScreen(at, designer);
        menu.show(designer, at.x, at.y);
    }

    /** One instrument = one undo step. {@code stageKey} null means the stage being designed. */
    void addInstrument(String stageKey, String kind, String parameterId) {
        if (draft.path("instruments").size() >= 64) {
            JOptionPane.showMessageDialog(this, t("widget.limit"));
            return;
        }
        var before = draft.deepCopy();
        String role = StageNavigation.controlId(frame.designerStage());
        String stage = stageKey != null ? stageKey : role == null ? "libraries" : role.substring(6);
        String id = "w" + java.util.UUID.randomUUID().toString().substring(0, 18);
        draft.withArray("instruments").addObject().put("id", id).put("stage", stage).put("kind", kind).put("param", parameterId);
        String target = stageKey == null ? null : StageNavigation.nativeId(stageKey);
        if (target != null && !target.equals(frame.designerStage())) frame.gotoStage(target);
        refreshDraft();
        designer.selectInspector(id);
        track(before);
    }

    private void inspectInstrument(JPanel actions, BoundInstrument widget) {
        var entries = draft.withArray("instruments");
        for (int i=0; i<entries.size(); i++) {
            var entry = (ObjectNode)entries.get(i);
            if (!widget.definition.id().equals(entry.path("id").asText())) continue;
            var definition = widget.definition;
            var parameter = com.vjstb.ledscheme.theme.ParameterCatalog.find(definition.parameter());
            var source = new JLabel(parameter == null ? t("value.unknown", definition.parameter()) : parameter.display(english()));
            source.setName("instrumentSource");
            var label = new JLabel(t("widget.binding"));
            label.setLabelFor(source);
            actions.add(label);
            actions.add(source);
            var pick = new JButton(t("pickParameter"));
            pick.setName("pickParameter");
            pick.addActionListener(e -> {
                var chosen = ParameterPicker.choose(this, definition.kind());
                if (chosen != null) changeInstrument(entry, chosen.parameter().id(), chosen.kind(), null);
            });
            actions.add(pick);
            if (parameter != null) {
                var kinds = parameter.views();
                var views = new JComboBox<>(kinds.stream().map(k -> t("widget." + k)).toArray(String[]::new));
                views.setName("instrumentView");
                views.setSelectedIndex(Math.max(0, kinds.indexOf(definition.kind())));
                views.addActionListener(e -> {
                    String kind = kinds.get(views.getSelectedIndex());
                    if (!kind.equals(definition.kind())) changeInstrument(entry, parameter.id(), kind, definition.context());
                });
                var viewLabel = new JLabel(t("parameterView"));
                viewLabel.setLabelFor(views);
                actions.add(viewLabel);
                actions.add(views);
                addContextChoice(actions, entry, definition, parameter);
            }
            int index=i;
            actions.add(btn("deleteLayer", () -> {
                var before=draft.deepCopy();
                designer.removeInspectorPlacements(widget.definition.id());
                entries.remove(index);
                refreshDraft();
                inspect(null);
                track(before);
            }));
            return;
        }
    }

    /** What the instrument follows: the shared selection, or the screen/scene it was pinned to. */
    private void addContextChoice(JPanel actions, ObjectNode entry, com.vjstb.ledscheme.theme.VisualTheme.Instrument definition,
                                  com.vjstb.ledscheme.theme.ThemeParameter parameter) {
        var scope = parameter.scope();
        var screenScope = com.vjstb.ledscheme.theme.ThemeParameter.Scope.SCREEN;
        var sceneScope = com.vjstb.ledscheme.theme.ThemeParameter.Scope.SCENE;
        if (scope != screenScope && scope != sceneScope) return;
        var model = frame.studioModel();
        var values = new java.util.ArrayList<String>();
        var labels = new java.util.ArrayList<String>();
        values.add(com.vjstb.ledscheme.theme.VisualTheme.Instrument.SELECTION);
        labels.add(t("followSelection"));
        var screen = model.getCurrentScreen();
        var scene = model.getCurrentScene();
        if (scope == screenScope && screen != null) {
            values.add("screen:" + screen.getId());
            labels.add(t("pinTo", screen.getName()));
        } else if (scope == sceneScope && scene != null) {
            values.add("scene:" + scene.getId());
            labels.add(t("pinTo", scene.getName()));
        }
        String current = definition.objectContext();
        if (!values.contains(current)) { values.add(current); labels.add(t("pinnedElsewhere")); }
        var box = new JComboBox<>(labels.toArray(String[]::new));
        box.setName("instrumentContext");
        box.setSelectedIndex(values.indexOf(current));
        box.addActionListener(e -> {
            String next = values.get(box.getSelectedIndex());
            if (!next.equals(current)) changeInstrument(entry, parameter.id(), definition.kind(), next);
        });
        var caption = new JLabel(t("followsCaption"));
        caption.setLabelFor(box);
        actions.add(caption);
        actions.add(box);
    }

    /** Re-point an instrument at another value, view or object; an old binding is dropped so there is one source of truth. */
    private void changeInstrument(ObjectNode entry, String parameterId, String kind, String context) {
        var before = draft.deepCopy();
        var parameter = com.vjstb.ledscheme.theme.ParameterCatalog.find(parameterId);
        entry.remove("binding");
        entry.put("param", parameterId);
        entry.put("kind", parameter == null || parameter.views().contains(kind) ? kind : "indicator");
        boolean scoped = parameter != null && (parameter.scope() == com.vjstb.ledscheme.theme.ThemeParameter.Scope.SCREEN
                || parameter.scope() == com.vjstb.ledscheme.theme.ThemeParameter.Scope.SCENE);
        if (context == null || context.equals(com.vjstb.ledscheme.theme.VisualTheme.Instrument.SELECTION) || !scoped) entry.remove("context");
        else entry.put("context", context);
        String id = entry.path("id").asText();
        refreshDraft();
        designer.selectInspector(id);
        track(before);
    }

    private void addInspector(String mode) {
        if (!freeInspectorModes(null).contains(mode)) return;
        ObjectNode before = draft.deepCopy();
        String id = "i" + java.util.UUID.randomUUID().toString().substring(0, 18);
        draft.withArray("inspectors").addObject().put("id", id).put("mode", mode);
        frame.gotoStage(StageSwitcher.SETUP);
        refreshDraft();
        designer.selectInspector(id);
        track(before);
    }

    private void inspectLayer(JPanel actions, String id) {
        var layers = draft.withArray("inspectors");
        for (int i = 0; i < layers.size(); i++) {
            ObjectNode layer = (ObjectNode)layers.get(i);
            if (!id.equals(layer.path("id").asText())) continue;
            String mode = layer.path("mode").asText();
            var free = new java.util.ArrayList<>(freeInspectorModes(id));
            if (!free.contains(mode)) free.add(mode);
            var modes = new JComboBox<>(free.stream().map(m -> t("mode."+m)).toArray(String[]::new));
            modes.setName("inspectorMode");
            modes.setSelectedIndex(free.indexOf(mode));
            modes.addActionListener(e -> {
                ObjectNode before = draft.deepCopy();
                layer.put("mode", free.get(modes.getSelectedIndex()));
                refreshDraft();
                designer.selectInspector(id);
                track(before);
            });
            JLabel label = new JLabel(t("inspectorMode"));
            label.setLabelFor(modes);
            actions.add(label);
            actions.add(modes);
            final int index = i;
            actions.add(btn("deleteLayer", () -> {
                ObjectNode before = draft.deepCopy();
                designer.removeInspectorPlacements(id);
                layers.remove(index);
                refreshDraft();
                inspect(null);
                track(before);
            }));
            return;
        }
    }

    private void radial() {
        inspected = null;
        showInspector(t("radial"), ThemeStudioTools.radial(frame,draft,before -> {
            try { StartupTheme.preview(ThemeCodec.parse(draft.toString())); track(before); }
            catch (IOException e) { draft.removeAll(); draft.setAll(before); error(e); }
        }));
    }

    private void inspect(ThemeElementCatalog.Item item) {
        inspected = item;
        if (item == null) {
            showInspector(t("properties"),new JLabel("<html>"+t("selectHint")+"</html>"));
            return;
        }
        JPanel body = new JPanel(new BorderLayout(0,10));
        body.add(designer.selectionTools(), BorderLayout.SOUTH);
        if (item.component() instanceof AbstractButton button && ThemeControls.keyOf(button) != null)
            body.add(buttonAppearance(button));
        else body.add(new JLabel("<html>"+t("moveHint")+"</html>"), BorderLayout.NORTH);
        String dock = dockFor(item.component());
        JPanel actions = new JPanel(new GridLayout(0,1,0,4));
        if (item.component() instanceof AbstractButton button && button.getActionListeners().length>0) {
            JButton sector=btn("toRadial",()->{
                ObjectNode before=draft.deepCopy();
                if (!draft.has("cabinetMenu")) ThemeStudioTools.CABINET_KEYS.forEach(draft.putArray("cabinetMenu")::add);
                var menu=(ArrayNode)draft.get("cabinetMenu");
                String stageId=button.getClientProperty(ThemeControls.ID) instanceof String id && id.startsWith("stage.")
                        ? "stage:"+id.substring(6) : "element:"+item.id();
                boolean found=false;
                for (var node:menu) if (stageId.equals(node.asText())) found=true;
                if (!found) menu.add(stageId);
                try {StartupTheme.preview(ThemeCodec.parse(draft.toString()));track(before);radial();}
                catch(IOException e){draft.removeAll();draft.setAll(before);error(e);}
            });
            actions.add(sector);
        }
        if (item.component().getClientProperty("ave.theme.inspectorLayer") instanceof String layerId)
            inspectLayer(actions, layerId);
        BoundInstrument instrument = item.component() instanceof BoundInstrument b ? b
                : (BoundInstrument)SwingUtilities.getAncestorOfClass(BoundInstrument.class,item.component());
        if (instrument != null) inspectInstrument(actions,instrument);
        if (dock != null) actions.add(btn("dockBehavior", () -> editDock(dock)));
        Object role = item.component().getClientProperty(ThemeControls.ID);
        if (role instanceof String id && id.startsWith("stage."))
            actions.add(btn("navigationEdge",this::editNavigation));
        if (actions.getComponentCount()>0) {
            JPanel combined=new JPanel(new BorderLayout());
            combined.add(body); combined.add(actions,BorderLayout.SOUTH);
            showInspector(item.label(),combined);
        } else showInspector(item.label(),body);
    }

    private static String dockFor(Component c) {
        for (Component p=c;p!=null;p=p.getParent()) {
            if ("projectNavigation".equals(p.getName())) return "tree";
            if ("setupInspector".equals(p.getName())) return "inspector";
            if (p instanceof TimelinePanel) return "timeline";
            if (p instanceof JComponent j && "issues".equals(j.getClientProperty("ave.theme.dock"))) return "issues";
        }
        return null;
    }
    private static String panelText(String key) {
        return com.vjstb.ledscheme.i18n.UiText.get("themePanels",key);
    }
    private void editDock(String dock) {
        var rule=draft.path("panelOptions").path(dock);
        JPanel form=new JPanel(new GridLayout(0,1,0,5));
        var flags=new java.util.LinkedHashMap<String,JCheckBox>();
        for (String key:List.of("fold","hide","slide")) {
            JCheckBox b=new JCheckBox(panelText("allow"+Character.toUpperCase(key.charAt(0))+key.substring(1)),
                    rule.path(key).asBoolean(true));
            flags.put(key,b); form.add(b);
        }
        var states=List.of("open","fold","hide","slide");
        JComboBox<String> start=new JComboBox<>();
        Runnable reload=()->{
            Object previous=start.getSelectedItem(); start.removeAllItems();
            for(String state:states) if(state.equals("open") || flags.get(state).isSelected()) start.addItem(panelText(state));
            for(int i=0;i<start.getItemCount();i++) if(start.getItemAt(i).equals(previous)) start.setSelectedIndex(i);
        };
        reload.run();
        start.setSelectedItem(panelText(rule.path("start").asText("open")));
        flags.values().forEach(b->b.addActionListener(e->reload.run()));
        form.add(new JLabel(panelText("initial")));form.add(start);
        form.add(btn("applyLayout",()->{
            ObjectNode config=draft.withObject("/panelOptions").putObject(dock);
            flags.forEach((key,box)->config.put(key,box.isSelected()));
            config.put("start",states.stream().filter(st->panelText(st).equals(start.getSelectedItem())).findFirst().orElse("open"));
            finish("draft.json",ThemeStudioSession.SWITCH_BASE);
        }));
        showInspector(panelText(dock),form);
    }
    private void editNavigation() {
        var edges=List.of("top","right","bottom","left");
        JComboBox<String> positions=new JComboBox<>(edges.stream().map(edge->t("edge."+edge)).toArray(String[]::new));
        positions.setSelectedIndex(edges.indexOf(draft.path("navigation").path("position").asText("top")));
        JPanel form=new JPanel(new GridLayout(0,1,0,5));
        form.add(positions);
        form.add(btn("applyLayout",()->{
            var nav=draft.withObject("/navigation");
            nav.put("position",edges.get(positions.getSelectedIndex()));
            if (!nav.has("order")) {ArrayNode order=nav.putArray("order"); ThemeContract.stages().forEach(order::add);}
            finish("draft.json",ThemeStudioSession.SWITCH_BASE);
        }));
        showInspector(t("navigationEdge"),form);
    }

    private JPanel buttonAppearance(AbstractButton button) {
        String key=ThemeControls.keyOf(button);

        ObjectNode overrides=draft.path("controls").path(key) instanceof ObjectNode existing
                ? existing.deepCopy() : draft.objectNode();
        JPanel form=new JPanel(new GridLayout(0,1,0,4));
        var fields=new java.util.LinkedHashMap<String,JTextField>();
        for(String property:List.of("label","description")){
            for(String lang:List.of("ru","en")){
                JTextField input=new JTextField(overrides.path(property).path(lang).asText(""),22);
                if (lang.equals(com.vjstb.ledscheme.i18n.UiText.en()?"en":"ru"))
                    input.putClientProperty("JTextField.placeholderText",property.equals("label")?button.getText():button.getToolTipText());
                form.add(new JLabel(ThemeDraft.t(property+"."+lang))); form.add(input);
                fields.put(property+"."+lang,input);
            }
        }
        List<String> styles=com.vjstb.ledscheme.theme.VisualTheme.BUTTON_STYLES;
        JComboBox<String> style=new JComboBox<>(styles.stream().map(v->t("style."+v)).toArray(String[]::new));
        style.setSelectedIndex(Math.max(0,styles.indexOf(overrides.path("style").asText())));
        form.add(new JLabel(ThemeDraft.t("style")));form.add(style);
        Runnable apply = () -> {
            var current=draft.path("controls").path(key);
            ObjectNode candidate=current instanceof ObjectNode saved ? saved.deepCopy() : draft.objectNode();
            for (String property:List.of("label","description")) {
                String ru=fields.get(property+".ru").getText().strip(), en=fields.get(property+".en").getText().strip();
                if (ru.isEmpty() && en.isEmpty()) candidate.remove(property);
                else candidate.putObject(property).put("ru",ru.isEmpty()?en:ru).put("en",en.isEmpty()?ru:en);
            }
            if (style.getSelectedIndex()==0) candidate.remove("style");
            else candidate.put("style",styles.get(style.getSelectedIndex()));
            if (candidate.equals(current) || candidate.isEmpty() && current.isMissingNode()) return;
            ObjectNode before=draft.deepCopy();
            var controls=draft.withObject("/controls");
            if (candidate.isEmpty()) controls.remove(key); else controls.set(key,candidate);
            try { StartupTheme.preview(ThemeCodec.parse(draft.toString())); }
            catch(IOException ex){draft.removeAll();draft.setAll(before);error(ex);return;}
            redraw.restart();
            track(before);
        };
        for (JTextField input:fields.values()) {
            var document=(javax.swing.text.AbstractDocument)input.getDocument();
            document.setDocumentFilter(new javax.swing.text.DocumentFilter() {
                @Override public void replace(FilterBypass fb,int offset,int length,String text,
                        javax.swing.text.AttributeSet attrs) throws javax.swing.text.BadLocationException {
                    if (text != null && (fb.getDocument().getLength()-length+text.length()>80 || text.contains("<")
                            || text.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c)==Character.FORMAT))) {
                        Toolkit.getDefaultToolkit().beep(); return;
                    }
                    super.replace(fb,offset,length,text,attrs);
                }
            });
            document.addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override public void insertUpdate(javax.swing.event.DocumentEvent e) {apply.run();}
                @Override public void removeUpdate(javax.swing.event.DocumentEvent e) {apply.run();}
                @Override public void changedUpdate(javax.swing.event.DocumentEvent e) {apply.run();}
            });
        }
        style.addActionListener(e -> apply.run());
        return form;
    }

    private void appearance(){
        inspected = null;
        JPanel options=new JPanel(new GridLayout(0,1,0,5));
        options.add(new JLabel(t("styleLibrary")));
        try {
            var presets = new JComboBox<>(ThemeStyles.list().toArray(ThemeStyles.Style[]::new));
            presets.setName("appearancePreset");
            presets.setRenderer(new DefaultListCellRenderer() {
                @Override public Component getListCellRendererComponent(JList<?> list,Object value,int i,boolean selected,boolean focus) {
                    return super.getListCellRendererComponent(list, value == null ? t("chooseStyle") : value, i, selected, focus);
                }
            });
            presets.setSelectedIndex(-1);
            for (int i=0;i<presets.getItemCount();i++) {
                var style = presets.getItemAt(i);
                var matched = draft.deepCopy();
                ThemeStyles.apply(style.appearance(),matched);
                if (matched.equals(draft)) { presets.setSelectedIndex(i); break; }
            }
            presets.setToolTipText(t("chooseStyle"));
            presets.addActionListener(e -> {
                if (presets.getSelectedItem() instanceof ThemeStyles.Style selected) {
                    var before = draft.deepCopy();
                    ThemeStyles.apply(selected.appearance(),draft);
                    previewStyle(); track(before); appearance();
                }
            });
            options.add(presets);
        } catch (IOException ex) { options.add(new JLabel(ex.getLocalizedMessage())); }
        for(String key:List.of("background","surface","text","accent")){
            options.add(new JLabel(ThemeDraft.t(key)));
            JButton swatch=new JButton(draft.path("colors").path(key).asText());
            swatch.setBackground(Color.decode(swatch.getText()));
            options.add(swatch);
            swatch.addActionListener(e->{
                Color color=JColorChooser.showDialog(this,ThemeDraft.t(key),Color.decode(swatch.getText()));
                if(color!=null){
                    String hex=String.format("#%06X",color.getRGB()&0xffffff);
                    var before = draft.deepCopy();
                    swatch.setText(hex);
                    swatch.setBackground(color);
                    draft.withObject("/colors").put(key,hex);
                    previewStyle(); track(before);
                }
            });
        }
        for(String key:List.of("backdrop","corners","density")){
            List<String> values=key.equals("backdrop")?List.of("flat","grid","light"):key.equals("corners")?List.of("square","soft","round"):List.of("compact","normal","spacious");
            JComboBox<String> combo=new JComboBox<>(values.stream().map(v->t(key+"."+v)).toArray(String[]::new));
            combo.setSelectedIndex(Math.max(0,values.indexOf(draft.path(key).asText(key.equals("density") ? "normal" : ""))));
            combo.addActionListener(e->{var before = draft.deepCopy(); draft.put(key,values.get(combo.getSelectedIndex()));previewStyle();track(before);});
            options.add(new JLabel(t(key)));options.add(combo);
        }
        showInspector(t("appearance"),options);
    }
    private void previewStyle(){
        try{
            StartupTheme.preview(ThemeCodec.parse(draft.toString()));
            var laf=StartupTheme.base(LafStyle.byId(settings.activeProfile().getLafStyle()).createLaf());
            if(laf instanceof FlatLaf flat) StartupTheme.configure(flat);
            UIManager.setLookAndFeel(laf);
            Palette.applyImportedColors(StartupTheme.active().colors());
            SwingUtilities.updateComponentTreeUI(frame);
            SwingUtilities.updateComponentTreeUI(this);
            for (Window owned : getOwnedWindows()) if (owned.isDisplayable()) SwingUtilities.updateComponentTreeUI(owned);
            frame.validate(); designer.refresh();
        } catch(Exception ex){error(ex);}
    }
    private void export() {
        draft.put("name",name.getText().trim());
        JFileChooser chooser=new JFileChooser();
        chooser.setSelectedFile(new java.io.File("workspace.theme.json"));
        if(chooser.showSaveDialog(this)!=JFileChooser.APPROVE_OPTION) return;
        Path target=chooser.getSelectedFile().toPath();
        if(Files.exists(target) && JOptionPane.showConfirmDialog(this,
                com.vjstb.ledscheme.i18n.UiText.get("themeEditor","overwrite",target.getFileName()),
                getTitle(),JOptionPane.YES_NO_OPTION)!=JOptionPane.YES_OPTION) return;
        try { String json=draft.toPrettyString(); ThemeCodec.parse(json); Files.writeString(target,json); }
        catch(IOException ex) { error(ex); }
    }
    private boolean finish(String file,int status) {
        try {
            draft.put("name",name.getText().trim());
            String json=draft.toPrettyString();
            ThemeCodec.parse(json);
            Files.writeString(session.resolve(file),json);
            System.exit(status);
            return true;
        } catch(IOException ex){error(ex);return false;}
    }
    private void closeStudio(){
        draft.put("name",name.getText().trim());
        if(initial.equals(draft) || JOptionPane.showConfirmDialog(this,t("discard"),getTitle(),JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION) System.exit(0);
    }
    private void error(Exception ex){JOptionPane.showMessageDialog(this,ex.getLocalizedMessage(),getTitle(),JOptionPane.ERROR_MESSAGE);}
}
