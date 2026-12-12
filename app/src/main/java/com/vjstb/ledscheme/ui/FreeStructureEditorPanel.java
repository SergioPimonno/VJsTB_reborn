package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.FreeStructureTemplatePanel.t;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.model.Scene;
import com.vjstb.ledscheme.model.StageVizLayout;
import com.vjstb.ledscheme.service.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import javax.swing.*;

/** Scene-owned assembly editor. Only completed gestures enter AppModel and its normal undo/save path. */
public final class FreeStructureEditorPanel extends JPanel {
    final AppModel model;
    final StageViz3DPanel view;
    final FreeStructureInteraction interaction;
    private final JComboBox<Assembly> assemblies=new JComboBox<>();
    private final JComboBox<Template> templates=new JComboBox<>();
    private final DefaultListModel<Instance> instances=new DefaultListModel<>();
    private final JList<Instance> parts=new JList<>(instances);
    private final JComboBox<Connector> connectors=new JComboBox<>();
    private final JComboBox<Target> targets=new JComboBox<>();
    private final JTextField[] values=new JTextField[6];
    private final String[] displayedAngles=new String[3];
    private final JLabel sceneLabel=new JLabel(), status=new JLabel(" ");
    private final JButton add, copy, remove, apply, anchor, connect, disconnect, undo;
    private final List<JButton> sceneActions=new ArrayList<>();
    private final AppModel.Listener listener=this::reload;
    private final StageVizLayout layout=new StageVizLayout();
    private Scene scene;
    private String assemblyId, selectedId, connectorId;
    private Target fixed;
    private Assembly draft;
    private boolean syncing, disposed;
    final java.util.LinkedHashSet<String> selectedIds=new java.util.LinkedHashSet<>();
    final UnifiedStructureToolsPanel tools;
    private final Structure3DPanel legacy;
    final boolean screenBound;
    StructureWorkspacePanel workspace;
    private String currentScreenId;
    private com.vjstb.ledscheme.model.Screen screenPreview,towerPreview;
    private StructureAutoPlacementPanel autoPlacement;
    private Assembly rowPreview;
    void previewRow(Assembly row){rowPreview=row;view.reload();if(row!=null)view.frameAll();}
    private final JComboBox<com.vjstb.ledscheme.model.Screen> screenPicker=new JComboBox<>();
    void previewTowers(com.vjstb.ledscheme.model.Screen screen){towerPreview=screen;view.reload();view.frameAll();}
    void previewTowerGesture(com.vjstb.ledscheme.model.Screen screen){towerPreview=screen;view.reload();}
    com.vjstb.ledscheme.model.Screen selectedScreen(){return model.getCurrentScreen();}
    Assembly newAssembly(){return screenBound&&selectedScreen()!=null?Assembly.forScreen(selectedScreen().getName(),selectedScreen().getId()):Assembly.empty(t("assembly"));}
    Assembly insertionAssembly(){Assembly a=assembly();return a==null?newAssembly():a;}
    Pose frame(){Assembly a=assembly();return a==null?Pose.IDENTITY:FreeStructureGeometry.frame(a,scene);}
    Pose worldPose(Pose p){return frame().compose(p);}
    Pose localPose(Pose p){return frame().inverse().compose(p);}
    Pose connectorWorld(Instance i,String c){return worldPose(FreeStructureOps.worldConnector(i,c));}
    void previewScreen(com.vjstb.ledscheme.model.Screen screen){screenPreview=screen;view.reload();view.frameAll();}
    private List<StageViz3DPanel.Item> screenItems(){
        if(!screenBound||selectedScreen()==null||model.typeOf(selectedScreen())==null)return List.of();
        var screen=screenPreview!=null?screenPreview:selectedScreen();
        var one=new Scene();one.getScreens().add(screen);layout.getPlacements().clear();
        layout.getPlacements().add(PrerigLayouts.placement(screen,model.typeOf(screen),model.getWorkspace()));
        return StageVizSceneItems.build(model,one,layout,0,2048,2048);
    }
    List<com.vjstb.ledscheme.service.stageviz.WorldMesh> displayMeshes(){
        var all=new ArrayList<com.vjstb.ledscheme.service.stageviz.WorldMesh>();
        if(scene!=null)for(var screen:scene.getScreens())if(!screenBound||screen==selectedScreen())all.addAll(legacy.worldMeshes(towerPreview!=null&&towerPreview.getId().equals(screen.getId())?towerPreview:screen,workspace!=null));
        all.addAll(symbolMeshes());
        if(workspace!=null)all.addAll(workspace.insertionMeshes());
        if(rowPreview!=null)all.addAll(FreeStructureGeometry.evaluate(rowPreview,scene).worldMeshes());
        return all;
    }
    List<com.vjstb.ledscheme.service.stageviz.WorldMesh> symbolMeshes(){
        var all=new ArrayList<com.vjstb.ledscheme.service.stageviz.WorldMesh>();
        if(geometry()!=null)all.addAll(geometry().worldMeshes());
        if(screenBound&&scene!=null&&selectedScreen()!=null)for(var other:scene.getFreeStructureAssemblies())
            if(selectedScreen().getId().equals(other.screenId())&&!Objects.equals(other.id(),assemblyId))
                all.addAll(FreeStructureGeometry.evaluate(other,scene).worldMeshes());
        return all;
    }
    void selectOwnerAssembly(String instanceId){
        if(!screenBound||scene==null||instanceId==null)return;
        for(var a:scene.getFreeStructureAssemblies())if(Objects.equals(currentScreenId,a.screenId())&&!Objects.equals(assemblyId,a.id())
                &&a.instances().stream().anyMatch(i->i.id().equals(instanceId))){
            assemblyId=a.id();selectedIds.clear();selectedId=null;connectorId=null;fixed=null;reload();return;
        }
    }

    record Target(String instanceId,String connectorId,String label) { @Override public String toString(){return label;} }

    public FreeStructureEditorPanel(AppModel model) {this(model,false);}
    public FreeStructureEditorPanel(AppModel model,boolean screenBound) {
        super(new BorderLayout(8,8)); this.model=model;this.screenBound=screenBound;
        setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
        legacy=new Structure3DPanel(model,false);
        interaction=new FreeStructureInteraction(this);
        view=new StageViz3DPanel(new StageViz3DPanel.Host() {
            public List<StageViz3DPanel.Item> items(){return screenItems();}
            public StageVizLayout layout(){return layout;}
            public void onSelected(String id){select(id,null);}
            public void onPlacementChanged(String id,boolean finished) { }
            public List<com.vjstb.ledscheme.service.stageviz.WorldMesh> worldMeshes(){return displayMeshes();}
            public List<StageViz3DPanel.WorldLine> worldLines(com.vjstb.ledscheme.model.StageVizCamera camera){return interaction.lines(camera);}
            public List<StageViz3DPanel.WorldMarker> worldMarkers(){
                var markers=new ArrayList<>(interaction.markers());
                if(rowPreview!=null){var frames=FreeStructureGeometry.evaluate(rowPreview,scene).connectors();
                    var pair=rowPreview.instances().getFirst().templateSnapshot().rowPair();
                    for(int n=0;n<rowPreview.instances().size();n++){var instance=rowPreview.instances().get(n);int index=n;
                        for(var f:frames)if(f.instanceId().equals(instance.id())&&(f.connectorId().equals(pair.rightConnectorId())||index==0&&f.connectorId().equals(pair.leftConnectorId()))){
                            var p=f.worldPose();markers.add(new StageViz3DPanel.WorldMarker(new double[]{p.x(),p.y(),p.z()},Color.CYAN,
                                    index==0&&f.connectorId().equals(pair.leftConnectorId())?t("rowAnchor"):Integer.toString(index+1),true));
                        }
                    }
                }
                return markers;
            }
            public StageViz3DPanel.WorldInput worldInput(){return interaction;}
            public String inputHint(){return "";}
        });
        view.setName("free3dViewport");
        assemblies.setName("free3dAssemblies"); templates.setName("free3dTemplates"); parts.setName("free3dParts");
        connectors.setName("free3dConnectors"); targets.setName("free3dTargets"); status.setName("free3dStatus");
        assemblies.setRenderer(renderer(a->((Assembly)a).name()));
        templates.setRenderer(renderer(a->((Template)a).name()+" · v"+((Template)a).revision()));
        parts.setCellRenderer(renderer(a->{Instance i=(Instance)a;return (instances.indexOf(i)+1)+" · "+i.templateSnapshot().name()+groupSuffix(i.id());}));
        connectors.setRenderer(renderer(a->((Connector)a).name()+" · "+((Connector)a).group()));
        parts.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);

        JPanel top=new JPanel(new BorderLayout(8,4));
        JPanel assemblyBar=new JPanel(new FlowLayout(FlowLayout.LEFT,6,0));
        assemblies.setPreferredSize(new Dimension(240,28));
        assemblyBar.add(new JLabel(t("assemblyLabel")));assemblyBar.add(assemblies);
        JButton create=button("newAssembly",()->{
            String name=JOptionPane.showInputDialog(this,t("assemblyName"),t("assembly"));
            if(name!=null && !name.isBlank()) { Assembly a=screenBound&&selectedScreen()!=null?Assembly.forScreen(name.trim(),selectedScreen().getId()):Assembly.empty(name.trim()); assemblyId=a.id(); model.setFreeStructureAssembly(a); }
        }); sceneActions.add(create); assemblyBar.add(create);
        JButton duplicateAssembly=button("copyAssembly",()->{Assembly a=assembly();if(a!=null){Assembly b=FreeStructureOps.copy(a,a.name()+" "+t("copySuffix"));assemblyId=b.id();model.setFreeStructureAssembly(b);}});
        sceneActions.add(duplicateAssembly); assemblyBar.add(duplicateAssembly);
        undo=button("undo",()->{interaction.cancel();model.undo();}); assemblyBar.add(undo);
        assemblyBar.add(button("frameAll",()->{view.frameAll();orbitDefault();}));
        if(screenBound){
            screenPicker.setName("structure.currentScreen");screenPicker.setRenderer(renderer(a->((com.vjstb.ledscheme.model.Screen)a).getName()));
            JPanel screenRow=new JPanel(new BorderLayout(6,0));screenRow.add(new JLabel(t("selectedScreen")),BorderLayout.WEST);screenRow.add(screenPicker,BorderLayout.CENTER);top.add(screenRow,BorderLayout.NORTH);
            screenPicker.addActionListener(e->{if(!syncing&&screenPicker.getSelectedItem() instanceof com.vjstb.ledscheme.model.Screen s&&s!=model.getCurrentScreen())model.selectScreen(s);});
            autoPlacement=new StructureAutoPlacementPanel(model,this);top.add(autoPlacement,BorderLayout.SOUTH);
        }else top.add(sceneLabel,BorderLayout.NORTH);
        top.add(assemblyBar,BorderLayout.CENTER);add(top,BorderLayout.NORTH);

        JPanel left=new JPanel(); left.setLayout(new BoxLayout(left,BoxLayout.Y_AXIS));
        left.add(new JLabel(t(screenBound?"symbolPalette":"libraryParts"))); templates.setMaximumSize(new Dimension(Integer.MAX_VALUE,28));left.add(templates);
        JPanel libraryButtons=new JPanel(new GridLayout(1,2,4,0));
        add=button("addPart",()->{Template template=(Template)templates.getSelectedItem();if(template==null)return;
            Assembly a=insertionAssembly();
            Assembly b=FreeStructureOps.add(a,template,Pose.IDENTITY); assemblyId=b.id();selectedId=b.instances().getLast().id();selectedIds.clear();selectedIds.add(selectedId);
            model.setFreeStructureAssembly(b);view.frameAll();orbitDefault();});
        if(screenBound)add.setText(t("insertToScreen"));
        libraryButtons.add(add);left.add(libraryButtons);
        left.add(Box.createVerticalStrut(10));left.add(new JLabel(t("placedParts")));
        JScrollPane listScroll=new JScrollPane(parts);listScroll.setPreferredSize(new Dimension(275,80));left.add(listScroll);
        JPanel partButtons=new JPanel(new GridLayout(1,2,4,0));
        copy=button("copy",()->{Assembly a=assembly();if(selectedId==null || a==null)return;
            Assembly b=FreeStructureOps.duplicateSelection(a,selectedIds,Pose.of(500,0,0,0,0,0));
            selectedId=b.instances().get(a.instances().size()).id();selectedIds.clear();
            b.instances().subList(a.instances().size(),b.instances().size()).forEach(i->selectedIds.add(i.id()));commit(b);});
        remove=button("remove",()->{Assembly a=assembly();if(selectedId!=null && a!=null)commit(FreeStructureOps.removeSelection(a,selectedIds));});
        partButtons.add(copy);partButtons.add(remove);left.add(partButtons);
        left.add(Box.createVerticalStrut(10));
        JPanel placement=new JPanel();placement.setLayout(new BoxLayout(placement,BoxLayout.Y_AXIS));
        JPanel modes=new JPanel(new GridLayout(1,2,4,0));ButtonGroup group=new ButtonGroup();
        for(boolean rotate:new boolean[]{false,true}) { JToggleButton b=new JToggleButton(t(rotate?"rotate":"move"),!rotate);
            b.setName(rotate?"free3d.rotate":"free3d.move"); group.add(b);modes.add(b);
            b.addActionListener(e->{interaction.cancel();interaction.rotate=rotate;view.reload();}); }
        left.add(modes);
        JLabel moveHint=new JLabel(t("componentHint"));moveHint.setToolTipText(t("componentTip"));left.add(moveHint);
        JPanel numeric=new JPanel(new GridLayout(6,2,4,3));
        String[] labels={"X, mm","Y, mm","Z, mm",t("yaw"),t("pitch"),t("roll")};
        for(int i=0;i<6;i++) { values[i]=new JTextField(9);values[i].setName("free3dValue"+i);
            JLabel label=new JLabel(labels[i]);label.setLabelFor(values[i]);numeric.add(label);numeric.add(values[i]); }
        placement.add(numeric);apply=button("applyPose",this::applyPose);placement.add(apply);
        JPanel connections=new JPanel();connections.setLayout(new BoxLayout(connections,BoxLayout.Y_AXIS));
        connections.add(Box.createVerticalStrut(10));connections.add(new JLabel(t("selectedConnector")));connections.add(connectors);
        anchor=button("anchor",()->{if(selectedId!=null && connectorId!=null){fixed=target(selectedId,connectorId);refreshSelection();}});connections.add(anchor);
        JLabel targetLabel=new JLabel(t("targetConnector"));targetLabel.setLabelFor(targets);connections.add(targetLabel);connections.add(targets);
        JPanel connectionButtons=new JPanel(new GridLayout(1,2,4,0));
        connect=button("connect",this::connect); disconnect=button("disconnect",this::disconnect);
        connectionButtons.add(connect);connectionButtons.add(disconnect);connections.add(connectionButtons);
        for(Component c:connections.getComponents())if(c instanceof JComponent jc){jc.setAlignmentX(LEFT_ALIGNMENT);jc.setMaximumSize(new Dimension(Integer.MAX_VALUE,jc.getPreferredSize().height));}
        tools=new UnifiedStructureToolsPanel(this);tools.points.add(connections);
        JTabbedPane inspector=tools.tabs;inspector.setName("constructorInspector");
        inspector.addTab(t("preciseAndConnect"),new JScrollPane(placement));
        JPanel navigation=new JPanel(new BorderLayout(4,4));
        JScrollPane paletteScroll=new JScrollPane(left);paletteScroll.setPreferredSize(new Dimension(320,270));
        navigation.add(paletteScroll,BorderLayout.NORTH);navigation.add(inspector,BorderLayout.CENTER);
        navigation.setMinimumSize(new Dimension(275,250));
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,navigation,view);split.setResizeWeight(0);split.setDividerLocation(360);
        add(split,BorderLayout.CENTER);
        JPanel bottom=new JPanel(new BorderLayout(4,4));status.setForeground(Palette.WARN);bottom.add(status,BorderLayout.NORTH);
        JLabel hint=new JLabel("<html>"+t("editorHint")+"</html>");bottom.add(hint,BorderLayout.CENTER);add(bottom,BorderLayout.SOUTH);
        assemblies.addActionListener(e->{if(!syncing){interaction.cancel();Assembly a=(Assembly)assemblies.getSelectedItem();assemblyId=a==null?null:a.id();selectedIds.clear();selectedId=null;connectorId=null;fixed=null;reload();view.frameAll();orbitDefault();}});
        templates.addActionListener(e->{if(!syncing)add.setEnabled(scene!=null && templates.getSelectedItem()!=null);});
        parts.addListSelectionListener(e->{if(!syncing && !e.getValueIsAdjusting()){
            interaction.cancel();selectedIds.clear();parts.getSelectedValuesList().forEach(i->selectedIds.add(i.id()));
            selectedId=parts.getSelectedValue()==null?null:parts.getSelectedValue().id();connectorId=null;expandGroups();refreshSelection();}});
        connectors.addActionListener(e->{if(!syncing){Connector c=(Connector)connectors.getSelectedItem();connectorId=c==null?null:c.connectorId();refreshTargets();view.reload();}});
        targets.addActionListener(e->{if(!syncing){fixed=(Target)targets.getSelectedItem();refreshButtons();view.reload();}});
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("ESCAPE"),"cancelGesture");
        getActionMap().put("cancelGesture",new AbstractAction(){public void actionPerformed(java.awt.event.ActionEvent e){interaction.cancel();tools.surfaceMode(0);}});
        model.addListener(listener);reload();
    }
    private static DefaultListCellRenderer renderer(Function<Object,String> label) { return new DefaultListCellRenderer(){
        @Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f){return super.getListCellRendererComponent(l,v==null?"":label.apply(v),i,s,f);}
    }; }
    private JButton button(String key,Runnable action) { JButton b=new JButton(t(key));b.setName("free3d."+key);
        b.addActionListener(e->{try{interaction.cancel();status.setText(" ");action.run();}catch(RuntimeException failure){showError(failure.getMessage());}});return b; }
    void showError(String message){status.setText(message==null?t("editFailed"):message);}
    Assembly assembly(){if(draft!=null)return draft;return savedAssembly();}
    Assembly savedAssembly(){return scene==null?null:scene.getFreeStructureAssemblies().stream().filter(a->a.id().equals(assemblyId)).findFirst().orElse(null);}
    FreeStructureGeometry.Geometry geometry(){Assembly a=assembly();return a==null?null:FreeStructureGeometry.evaluate(a,scene);}
    String selectedId(){return selectedId;}
    String connectorId(){return connectorId;}
    Target fixed(){return fixed;}
    Scene scene(){return scene;}
    void preview(Assembly a){draft=a;view.reload();updateValues();}
    void clearPreview(){draft=null;if(view!=null){view.reload();updateValues();}}
    void commit(Assembly a){draft=null;model.setFreeStructureAssembly(a);}
    void select(String id,String connector){select(id,connector,false);}
    void select(String id,String connector,boolean additive){
        if(workspace!=null)workspace.symbolSelected();
        interaction.cancel();if(!additive)selectedIds.clear();
        if(id!=null){if(additive && selectedIds.contains(id)){
            selectedIds.remove(id);Assembly a=assembly();if(a!=null)for(Group g:a.groups())if(g.members().contains(id))selectedIds.removeAll(g.members());
        }else selectedIds.add(id);}
        selectedId=selectedIds.contains(id)?id:selectedIds.stream().findFirst().orElse(null);connectorId=connector;
        expandGroups();refreshSelection();
    }
    void expandGroups(){Assembly a=assembly();if(a!=null)for(Group g:a.groups())if(g.members().stream().anyMatch(selectedIds::contains))selectedIds.addAll(g.members());}
    String groupSuffix(String id){Assembly a=assembly();if(a==null)return "";return a.groups().stream().filter(g->g.members().contains(id)).map(g->" ["+g.name()+"]").findFirst().orElse("");}
    Group selectedGroup(){Assembly a=assembly();return a==null||selectedId==null?null:a.groups().stream().filter(g->g.members().contains(selectedId)).findFirst().orElse(null);}
    void insert(Template template){Assembly a=insertionAssembly();
        Assembly b=FreeStructureOps.add(a,template,Pose.IDENTITY);assemblyId=b.id();selectedId=b.instances().getLast().id();selectedIds.clear();selectedIds.add(selectedId);
        commit(b);view.frameAll();orbitDefault();}
    Template chosenTemplate(){return (Template)templates.getSelectedItem();}
    void chooseInserted(Assembly b){assemblyId=b.id();selectedId=b.instances().getLast().id();selectedIds.clear();selectedIds.add(selectedId);reload();view.frameAll();}
    void selectConnector(String id,String connector){select(id,connector);}

    private Target target(String id,String connector) {Assembly a=assembly();Instance i=a.instance(id);return new Target(id,connector,
            (a.instances().indexOf(i)+1)+" · "+i.templateSnapshot().name()+" / "+i.templateSnapshot().connector(connector).name());}
    private boolean occupied(String id,String connector){Assembly a=assembly();return a!=null && a.joints().stream().anyMatch(j->uses(j,id,connector));}
    private static boolean uses(Joint j,String id,String c){return Objects.equals(j.aInstanceId(),id)&&Objects.equals(j.aConnectorId(),c)||Objects.equals(j.bInstanceId(),id)&&Objects.equals(j.bConnectorId(),c);}
    private void connect(){Assembly a=assembly();Target dest=(Target)targets.getSelectedItem();if(a==null||dest==null||selectedId==null||connectorId==null)return;
        Assembly b=FreeStructureOps.connect(a,dest.instanceId(),dest.connectorId(),selectedId,connectorId);commit(b);status.setText(t("connected"));}
    private void disconnect(){Assembly a=assembly();if(a==null)return;Joint j=a.joints().stream().filter(x->uses(x,selectedId,connectorId)).findFirst().orElse(null);
        if(j!=null)commit(FreeStructureOps.disconnect(a,j.id()));}
    private void applyPose(){Assembly a=assembly();if(a==null||selectedId==null)return;double[] n=new double[6];
        try{for(int k=0;k<6;k++){n[k]=Double.parseDouble(values[k].getText().trim().replace(',','.'));if(!Double.isFinite(n[k]))throw new NumberFormatException();}}
        catch(NumberFormatException e){throw new IllegalArgumentException(t("poseInvalid"));}
        Pose p=Pose.of(n[0],n[1],n[2],n[3],n[4],n[5]);
        if(values[3].getText().equals(displayedAngles[0])&&values[4].getText().equals(displayedAngles[1])&&values[5].getText().equals(displayedAngles[2])){
            Pose old=a.instance(selectedId).pose();p=new Pose(n[0],n[1],n[2],old.qx(),old.qy(),old.qz(),old.qw());
        }
        if(!FreeStructureOps.coincident(a.instance(selectedId).pose(),p))commit(FreeStructureOps.moveSelection(a,selectedIds,selectedId,p));
    }
    private void reload(){if(disposed)return;
        if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(this::reload);return;}
        interaction.cancel(); boolean sceneChanged=scene!=model.getCurrentScene()||screenBound&&!Objects.equals(currentScreenId,model.getCurrentScreen()==null?null:model.getCurrentScreen().getId());scene=model.getCurrentScene();
        currentScreenId=model.getCurrentScreen()==null?null:model.getCurrentScreen().getId();
        if(sceneChanged){screenPreview=null;selectedIds.clear();assemblyId=null;selectedId=null;connectorId=null;fixed=null;status.setText(" ");}
        syncing=true;
        if(screenBound){screenPicker.removeAllItems();if(scene!=null)for(var s:scene.getScreens())screenPicker.addItem(s);screenPicker.setSelectedItem(model.getCurrentScreen());}
        if(autoPlacement!=null)autoPlacement.refresh();
        String templateId=templates.getSelectedItem() instanceof Template t?t.templateId():null;
        templates.removeAllItems();for(Template t:model.getFreeStructureTemplates()){templates.addItem(t);if(t.templateId().equals(templateId))templates.setSelectedItem(t);}
        assemblies.removeAllItems();if(scene!=null)for(Assembly a:scene.getFreeStructureAssemblies())if(!screenBound||Objects.equals(a.screenId(),currentScreenId)){assemblies.addItem(a);if(a.id().equals(assemblyId))assemblies.setSelectedItem(a);}
        Assembly chosen=(Assembly)assemblies.getSelectedItem();assemblyId=chosen==null?null:chosen.id();
        sceneLabel.setText(screenBound?(selectedScreen()==null?t("chooseScreen"):t("screenSymbols")+": "+selectedScreen().getName()):scene==null?t("noScene"):t("scene")+": "+scene.getName());syncing=false;
        refreshSelection();if(sceneChanged){view.frameAll();orbitDefault();}
    }
    private void refreshSelection(){syncing=true;Assembly a=assembly();instances.clear();if(a!=null)a.instances().forEach(instances::addElement);
        Instance selected=a==null?null:a.instances().stream().filter(i->i.id().equals(selectedId)).findFirst().orElse(null);
        if(selected==null){selectedId=null;connectorId=null;}
        selectedIds.removeIf(id->a==null||a.instances().stream().noneMatch(i->i.id().equals(id)));
        if(selected!=null)selectedIds.add(selected.id());expandGroups();
        parts.setSelectedIndices(java.util.stream.IntStream.range(0,instances.size()).filter(k->selectedIds.contains(instances.get(k).id())).toArray());
        connectors.removeAllItems();if(selected!=null)for(Connector c:selected.templateSnapshot().connectors()){connectors.addItem(c);if(c.connectorId().equals(connectorId))connectors.setSelectedItem(c);}
        Connector c=(Connector)connectors.getSelectedItem();connectorId=c==null?null:c.connectorId();
        syncing=false;refreshTargets();updateValues();view.setWorldSelection(selectedIds,selectedId);view.reload();if(tools!=null)tools.refresh();
        if(workspace!=null)workspace.selectionChanged();
    }
    private void refreshTargets(){syncing=true;targets.removeAllItems();Assembly a=assembly();
        Connector source=(Connector)connectors.getSelectedItem();
        if(a!=null && source!=null && !occupied(selectedId,connectorId))for(Instance i:a.instances())if(!i.id().equals(selectedId))for(Connector c:i.templateSnapshot().connectors())
            if(c.group().equals(source.group()) && !occupied(i.id(),c.connectorId()))targets.addItem(target(i.id(),c.connectorId()));
        if(fixed!=null)for(int k=0;k<targets.getItemCount();k++)if(targets.getItemAt(k).instanceId().equals(fixed.instanceId())&&targets.getItemAt(k).connectorId().equals(fixed.connectorId()))targets.setSelectedIndex(k);
        // Do not silently choose a target. Both ends of the connection are explicit.
        boolean found=false;if(fixed!=null)for(int k=0;k<targets.getItemCount();k++)if(targets.getItemAt(k).equals(fixed))found=true;
        if(!found)targets.setSelectedIndex(-1);
        syncing=false;refreshButtons();
    }
    private void refreshButtons(){Assembly a=assembly();boolean has=selectedId!=null&&a!=null;
        add.setEnabled(scene!=null&&(!screenBound||selectedScreen()!=null)&&templates.getSelectedItem()!=null);sceneActions.forEach(b->b.setEnabled(scene!=null&&(!screenBound||selectedScreen()!=null)));
        copy.setEnabled(has);remove.setEnabled(has);apply.setEnabled(has);undo.setEnabled(model.canUndo());
        anchor.setEnabled(has&&connectorId!=null&&!occupied(selectedId,connectorId));connect.setEnabled(has&&targets.getSelectedItem()!=null);
        disconnect.setEnabled(has&&connectorId!=null&&occupied(selectedId,connectorId));
        for(JTextField f:values)f.setEnabled(has);
    }
    private void updateValues(){Assembly a=assembly();if(a==null||selectedId==null){for(JTextField f:values)f.setText("");return;}
        Instance instance=a.instances().stream().filter(i->i.id().equals(selectedId)).findFirst().orElse(null);if(instance==null)return;
        Pose p=instance.pose();Pose r=new Pose(0,0,0,p.qx(),p.qy(),p.qz(),p.qw());Vec x=r.point(1,0,0),y=r.point(0,1,0),z=r.point(0,0,1);
        double[] e=StructureOrient.euler(new double[][]{{x.x(),y.x(),z.x()},{x.y(),y.y(),z.y()},{x.z(),y.z(),z.z()}});
        double[] n={p.x(),p.y(),p.z(),e[0],e[1],e[2]};for(int k=0;k<6;k++)values[k].setText(String.format(java.util.Locale.ROOT,"%.6f",n[k]));
        for(int k=0;k<3;k++)displayedAngles[k]=values[k+3].getText();
    }
    private void orbitDefault(){var c=view.getCamera();var g=geometry();if(g==null||g.bounds()==null)return;var b=g.bounds();
        double[] center={(b.min().x()+b.max().x())/2,(b.min().y()+b.max().y())/2,(b.min().z()+b.max().z())/2};
        com.vjstb.ledscheme.service.stageviz.StageVizMath.orbit(c,center,28,18,1);view.setCamera(c);}
    public void dispose(){if(disposed)return;interaction.cancel();disposed=true;model.removeListener(listener);view.dispose();}
}
