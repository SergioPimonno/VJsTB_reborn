package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.FreeStructureTemplatePanel.t;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.stageviz.WorldMesh;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.*;

/** One scene canvas and one selection tree. Template authoring is an explicit, detached context. */
public final class StructureWorkspacePanel extends JPanel {
    final AppModel model;
    final FreeStructureEditorPanel editor;
    final JTree tree = new JTree();
    final StructureAutoPlacementPanel automatic;
    private final CardLayout contexts = new CardLayout(), inspectors = new CardLayout();
    private final JPanel context = new JPanel(contexts), inspector = new JPanel(inspectors);
    private final JPanel sceneContext = new JPanel(new BorderLayout(6,6));
    private final JLabel selection = new JLabel(), message = new JLabel(" ");
    private final JTextField[] poseFields = new JTextField[6];
    private final JButton undo, editTemplate, delete, copy;
    private boolean fillingPose;
    private long poseGeneration;
    private Pose displayedPose = Pose.IDENTITY;
    private final String[] displayedNumbers = new String[6];
    private final long[] editedGeneration = {-1,-1,-1,-1,-1,-1};
    private final JTextField search = new JTextField();
    private final DefaultListModel<Template> paletteModel = new DefaultListModel<>();
    final JList<Template> palette = new JList<>(paletteModel);
    private final JPanel palettePanel = new JPanel(new BorderLayout(4,4));
    private final AppModel.Listener listener = this::reload;
    private StructureScreenFormPanel form;
    private FreeStructureEditorPanel author;
    private Template authorSource;
    private JTextField authorName;
    private StructureRowPairPanel authorPair;
    private boolean syncing, disposed;
    private String screenId;
    private int tower = -1;
    private Screen towerStart, towerDraft;
    private Template inserting;
    private Pose insertionPose = Pose.IDENTITY;
    private Assembly ghost;
    private record Node(String screen, int tower, String instance, String label) {
        @Override public String toString(){return label;}
    }

    public StructureWorkspacePanel(AppModel model) {
        super(new BorderLayout());this.model=model;
        editor=new FreeStructureEditorPanel(model,true);
        editor.workspace=this;
        automatic=new StructureAutoPlacementPanel(model,editor);
        setName("structureWorkspace");
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.LEFT,6,3));
        actions.add(button("addTower",()->{
            cancelTransient();Screen s=screen();if(s==null)return;
            int n=placements(s).size();double x=n==0?0:placements(s).getLast().getAnchorXMm()+1500;
            int added=model.addStructureTower(s,x,0,0);if(added>=0)selectTower(added);
        }));
        actions.add(button("addSymbol",()->{cancelTransient();filterPalette();inspectors.show(inspector,"palette");}));
        actions.add(automatic.open);
        automatic.open.addActionListener(e->{cancelInsertion();inspectors.show(inspector,"auto");});
        undo=button("undo",()->{cancelTransient();model.undo();});actions.add(undo);
        actions.add(button("frameAll",this::frameAll));
        sceneContext.add(actions,BorderLayout.NORTH);

        tree.setName("structure.tree");tree.setRootVisible(false);tree.setShowsRootHandles(true);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);
        tree.addTreeSelectionListener(e->{if(!syncing)selectTree(e.getNewLeadSelectionPath());});
        JScrollPane treeScroll=new JScrollPane(tree);treeScroll.setMinimumSize(new Dimension(150,160));

        JPanel properties=new JPanel(new BorderLayout(6,6));
        selection.setName("structure.selection");selection.setBorder(BorderFactory.createEmptyBorder(6,6,6,6));
        properties.add(selection,BorderLayout.NORTH);
        JPanel controls=new InspectorColumn();
        JPanel modes=new JPanel(new GridLayout(1,2,4,4));ButtonGroup mode=new ButtonGroup();
        for(boolean rotate:new boolean[]{false,true}){
            JToggleButton b=new JToggleButton(t(rotate?"rotate":"move"),!rotate);b.setName("structure."+(rotate?"rotate":"move"));
            mode.add(b);modes.add(b);b.addActionListener(e->{editor.interaction.cancel();editor.interaction.rotate=rotate;editor.view.reload();});
        }
        controls.add(modes);
        JPanel fields=new JPanel(new GridLayout(6,2,4,4));
        String[] labels={"X, mm","Y, mm","Z, mm",t("yaw"),t("pitch"),t("roll")};
        for(int k=0;k<6;k++){poseFields[k]=new JTextField(7);poseFields[k].setName("structure.pose"+k);bindPoseField(k);
            JLabel label=new JLabel(labels[k]);label.setLabelFor(poseFields[k]);fields.add(label);fields.add(poseFields[k]);}
        controls.add(fields);
        JPanel edits=new JPanel(new GridLayout(1,2,4,4));
        copy=button("copy",this::copySelected);delete=button("remove",this::removeSelected);edits.add(copy);edits.add(delete);controls.add(edits);
        editTemplate=button("editTemplate",()->openTemplate(selectedTemplate()));controls.add(editTemplate);
        controls.add(button("screenForm",this::showForm));
        modes.setToolTipText(t("workspaceHint"));
        for(Component c:controls.getComponents())if(c instanceof JComponent jc){jc.setAlignmentX(LEFT_ALIGNMENT);jc.setMaximumSize(new Dimension(Integer.MAX_VALUE,jc.getPreferredSize().height));}
        properties.add(new JScrollPane(controls),BorderLayout.CENTER);
        inspector.add(properties,"properties");JPanel autoCard=new JPanel(new BorderLayout());autoCard.setBorder(BorderFactory.createEmptyBorder(8,8,8,8));autoCard.add(automatic,BorderLayout.NORTH);inspector.add(autoCard,"auto");
        buildPalette();inspector.add(palettePanel,"palette");inspector.setMinimumSize(new Dimension(220,200));

        JSplitPane canvasAndInspector=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,editor.view,inspector);
        canvasAndInspector.setResizeWeight(1);canvasAndInspector.setDividerLocation(820);canvasAndInspector.setBorder(null);
        canvasAndInspector.addComponentListener(new java.awt.event.ComponentAdapter(){
            @Override public void componentResized(java.awt.event.ComponentEvent e){SwingUtilities.invokeLater(()->{
                int max=canvasAndInspector.getWidth()-Math.max(260,inspector.getMinimumSize().width)-canvasAndInspector.getDividerSize();
                if(max>=280&&canvasAndInspector.getDividerLocation()>max)canvasAndInspector.setDividerLocation(max);
            });}
        });
        editor.view.setMinimumSize(new Dimension(280,220));
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,treeScroll,canvasAndInspector);
        split.setResizeWeight(0);split.setDividerLocation(205);split.setBorder(null);
        sceneContext.add(split,BorderLayout.CENTER);message.setName("structure.message");message.setBorder(BorderFactory.createEmptyBorder(4,8,4,8));
        sceneContext.add(message,BorderLayout.SOUTH);context.add(sceneContext,"scene");add(context);
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("ESCAPE"),"cancel");
        getActionMap().put("cancel",new AbstractAction(){public void actionPerformed(java.awt.event.ActionEvent e){cancelTransient();}});
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("control Z"),"undo");
        getActionMap().put("undo",new AbstractAction(){public void actionPerformed(java.awt.event.ActionEvent e){undo.doClick();}});
        model.addListener(listener);reload();
    }

    private JButton button(String key,Runnable action){JButton b=new JButton(t(key));b.setName("structure."+key);
        b.addActionListener(e->{try{action.run();}catch(RuntimeException failure){message.setText(failure.getMessage());}});return b;}
    Screen screen(){return model.getCurrentScreen();}
    void frameAll(){
        editor.view.frameAll();var camera=editor.view.getCamera();
        // Orbit the already fitted shared camera, keeping its target and distance. Towers are visible on entry.
        var meshes=editor.displayMeshes();double z=meshes.isEmpty()?0:meshes.stream().flatMap(m->m.vertices().stream()).mapToDouble(WorldMesh.Point::z).average().orElse(0);
        double distance=Math.max(2000,Math.abs(camera.getZMm()-z));
        editor.view.setCamera(com.vjstb.ledscheme.service.stageviz.StageVizMath.lookAt(t("workspaceTitle"),new double[]{camera.getXMm(),camera.getYMm(),z},145,-25,distance));
    }
    static List<StructureTowerPlacement> placements(AppModel m,Screen s){
        if(s==null||s.getMountType()!=ScreenMountType.STRUCTURE)return List.of();
        if(s.isStructureManualLayout())return s.getStructureTowerPlacements();
        if(s.getStructureFrameCells().isEmpty()||!StructureCurveMath.separateTowers(s))return List.of();
        return StructureLayoutMath.autoLayoutOf(s,m.typeOf(s),m.getWorkspace());
    }
    private List<StructureTowerPlacement> placements(Screen s){return placements(model,s);}
    boolean towerSelected(){return tower>=0&&tower<placements(screen()).size();}
    private String towerOwner(){return "tower:"+screen().getId()+":"+tower;}
    void selectTower(int index){editor.select(null,null);tower=index;selectionChanged();}
    boolean pickTower(String id){if(id==null||screen()==null||!id.startsWith("tower:"+screen().getId()+":"))return false;
        int index=Integer.parseInt(id.substring(id.lastIndexOf(':')+1));if(index>=placements(screen()).size())return false;
        selectTower(index);return true;}
    void symbolSelected(){tower=-1;}
    void selectionChanged(){if(disposed||syncing)return;updateSelection();}

    private void selectTree(TreePath path){
        if(path==null)return;
        TreePath[] selectionPaths=tree.getSelectionPaths();
        Object value=((DefaultMutableTreeNode)path.getLastPathComponent()).getUserObject();if(!(value instanceof Node n))return;
        cancelTransient();
        Screen target=model.getCurrentScene().getScreens().stream().filter(s->s.getId().equals(n.screen())).findFirst().orElse(null);
        if(target==null)return;if(target!=screen())model.selectScreen(target);
        if(n.tower()>=0)selectTower(n.tower());
        else if(n.instance()!=null){editor.selectOwnerAssembly(n.instance());editor.select(n.instance(),null);
            TreePath[] paths=selectionPaths;if(paths!=null)for(TreePath p:paths){Object v=((DefaultMutableTreeNode)p.getLastPathComponent()).getUserObject();
                if(v instanceof Node other&&other.instance()!=null&&!other.instance().equals(n.instance())&&editor.assembly().instances().stream().anyMatch(i->i.id().equals(other.instance())))editor.select(other.instance(),null,true);}}
        else editor.select(null,null);
        inspectors.show(inspector,"properties");
    }
    private void reload(){if(disposed)return;if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(this::reload);return;}
        if(!Objects.equals(screenId,screen()==null?null:screen().getId())){cancelTransient();tower=-1;screenId=screen()==null?null:screen().getId();}
        syncing=true;DefaultMutableTreeNode root=new DefaultMutableTreeNode();
        if(model.getCurrentScene()!=null)for(Screen s:model.getCurrentScene().getScreens()){
            DefaultMutableTreeNode sn=new DefaultMutableTreeNode(new Node(s.getId(),-1,null,s.getName()));root.add(sn);
            for(var p:placements(s))sn.add(new DefaultMutableTreeNode(new Node(s.getId(),p.getTowerIndex(),null,t("tower")+" "+(p.getTowerIndex()+1))));
            for(Assembly a:model.getCurrentScene().getFreeStructureAssemblies())if(s.getId().equals(a.screenId()))for(Instance i:a.instances())
                sn.add(new DefaultMutableTreeNode(new Node(s.getId(),-1,i.id(),i.templateSnapshot().name())));
        }
        tree.setModel(new DefaultTreeModel(root));for(int k=0;k<tree.getRowCount();k++)tree.expandRow(k);syncing=false;
        if(tower>=placements(screen()).size())tower=-1;
        automatic.refresh();filterPalette();updateSelection();undo.setEnabled(model.canUndo());if(form!=null&&form.isShowing())form.refresh();
    }
    private void updateSelection(){
        poseGeneration++;java.util.Arrays.fill(editedGeneration,-1);fillingPose=true;
        syncing=true;List<TreePath> paths=new ArrayList<>();
        DefaultMutableTreeNode root=(DefaultMutableTreeNode)tree.getModel().getRoot();
        var nodes=root.depthFirstEnumeration();while(nodes.hasMoreElements()){
            DefaultMutableTreeNode node=(DefaultMutableTreeNode)nodes.nextElement();if(!(node.getUserObject() instanceof Node n)||!Objects.equals(n.screen(),screenId))continue;
            if(towerSelected()?n.tower()==tower:n.instance()!=null?editor.selectedIds.contains(n.instance()):editor.selectedId()==null&&n.tower()<0)paths.add(new TreePath(node.getPath()));
        }
        tree.setSelectionPaths(paths.toArray(TreePath[]::new));syncing=false;
        boolean symbol=editor.selectedId()!=null&&editor.assembly()!=null;boolean selected=towerSelected()||symbol;
        selection.setText(towerSelected()?t("tower")+" "+(tower+1):symbol?editor.assembly().instance(editor.selectedId()).templateSnapshot().name():screen()==null?t("chooseScreen"):screen().getName());
        Pose p=towerSelected()?towerLocalPose(towerDraft==null?screen():towerDraft):symbol?editor.assembly().instance(editor.selectedId()).pose():screen()==null?Pose.IDENTITY:FreeStructureGeometry.screenFrame(screen());
        displayedPose=p;double[] a=angles(p),v={p.x(),p.y(),p.z(),a[0],a[1],a[2]};
        for(int k=0;k<6;k++){displayedNumbers[k]=java.math.BigDecimal.valueOf(v[k]).setScale(6,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();poseFields[k].setText(displayedNumbers[k]);poseFields[k].putClientProperty("JComponent.outline",null);poseFields[k].setEnabled(selected||screen()!=null);}
        // A screen has a horizontal pose and elevation, not arbitrary pitch/roll.
        if(!selected){poseFields[1].setEnabled(false);poseFields[4].setEnabled(false);poseFields[5].setEnabled(false);}
        fillingPose=false;delete.setEnabled(selected);copy.setEnabled(selected);editTemplate.setEnabled(symbol);
        if(towerSelected())editor.view.setWorldSelection(java.util.Set.of(towerOwner()),towerOwner());
        editor.view.reload();
    }
    private Pose towerLocalPose(Screen s){var p=placements(s).get(tower);return Pose.of(p.getAnchorXMm(),p.getElevationMm(),p.getAnchorZMm(),p.getYawDeg(),p.getPitchDeg(),p.getRollDeg());}
    private Pose towerFrame(){Screen s=screen();return Pose.of(s.getStructurePoseXMm(),0,s.getStructurePoseZMm(),s.getStructurePoseYawDeg(),0,0);}
    private Pose towerPivot(){double[] p=StructureGizmoMath.pivotLocal(StructureCurveMath.towerSpecOf(screen(),model.getWorkspace(),tower));return Pose.of(p[0],p[1],p[2],0,0,0);}
    Pose towerWorldPose(){return towerFrame().compose(towerLocalPose(towerDraft==null?screen():towerDraft)).compose(towerPivot());}
    void beginTowerGesture(){model.checkStructureMaterialization(screen());towerStart=screen();towerDraft=null;}
    void previewTower(Pose world){if(screen()!=towerStart){cancelTowerGesture();return;}
        Screen draft=towerStart.copy();draft.setStructureTowerPlacements(placements(towerStart).stream().map(StructureTowerPlacement::copy).collect(java.util.stream.Collectors.toCollection(ArrayList::new)));draft.setStructureManualLayout(true);
        Pose local=towerFrame().inverse().compose(world).compose(towerPivot().inverse());var p=draft.towerPlacementOf(tower);double[] a=angles(local);
        p.setAnchorXMm(local.x());p.setElevationMm(local.y());p.setAnchorZMm(local.z());p.setYawDeg(a[0]);p.setPitchDeg(a[1]);p.setRollDeg(a[2]);
        towerDraft=draft;editor.previewTowerGesture(draft);updateSelection();
    }
    void finishTowerGesture(){Screen before=towerStart,draft=towerDraft;towerStart=null;towerDraft=null;editor.previewTowerGesture(null);
        if(before!=null&&screen()==before&&draft!=null){var p=draft.towerPlacementOf(tower);var old=placements(before).get(tower);
            if(!FreeStructureOps.coincident(Pose.of(old.getAnchorXMm(),old.getElevationMm(),old.getAnchorZMm(),old.getYawDeg(),old.getPitchDeg(),old.getRollDeg()),Pose.of(p.getAnchorXMm(),p.getElevationMm(),p.getAnchorZMm(),p.getYawDeg(),p.getPitchDeg(),p.getRollDeg())))
                model.setStructureTowerPose(before,tower,p.getAnchorXMm(),p.getAnchorZMm(),p.getElevationMm(),p.getYawDeg(),p.getPitchDeg(),p.getRollDeg(),true,true);}
        updateSelection();}
    void cancelTowerGesture(){towerStart=null;towerDraft=null;editor.previewTowerGesture(null);}
    static double[] angles(Pose p){Pose r=new Pose(0,0,0,p.qx(),p.qy(),p.qz(),p.qw());Vec x=r.point(1,0,0),y=r.point(0,1,0),z=r.point(0,0,1);
        return StructureOrient.euler(new double[][]{{x.x(),y.x(),z.x()},{x.y(),y.y(),z.y()},{x.z(),y.z(),z.z()}});}
    private void bindPoseField(int index){JTextField field=poseFields[index];field.setToolTipText(t("poseCommitHint"));
        field.getDocument().addDocumentListener(new DocumentListener(){
            private void edit(){if(!fillingPose)editedGeneration[index]=poseGeneration;}
            public void insertUpdate(DocumentEvent e){edit();}public void removeUpdate(DocumentEvent e){edit();}public void changedUpdate(DocumentEvent e){edit();}
        });
        field.addActionListener(e->commitPoseField(index,editedGeneration[index]));
        field.addFocusListener(new java.awt.event.FocusAdapter(){@Override public void focusLost(java.awt.event.FocusEvent e){
            long generation=editedGeneration[index];
            // Let selection/delete/reload finish first. A stale focus event must never edit its successor.
            SwingUtilities.invokeLater(()->commitPoseField(index,generation));
        }});
        field.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"),"cancelNumber");
        field.getActionMap().put("cancelNumber",new AbstractAction(){public void actionPerformed(java.awt.event.ActionEvent e){
            fillingPose=true;field.setText(displayedNumbers[index]);fillingPose=false;editedGeneration[index]=-1;
            field.putClientProperty("JComponent.outline",null);message.setText(" ");
        }});
    }
    private void commitPoseField(int index,long generation){
        if(disposed||fillingPose||generation<0||generation!=poseGeneration||editedGeneration[index]!=generation||!poseFields[index].isEnabled()||!poseFields[index].isShowing())return;
        JTextField field=poseFields[index];
        try{
            double value=Double.parseDouble(field.getText().trim().replace(',','.'));
            if(!Double.isFinite(value))throw new NumberFormatException();
            if(value==Double.parseDouble(displayedNumbers[index])){editedGeneration[index]=-1;return;}
            Pose old=displayedPose;double[] a=angles(old),n={old.x(),old.y(),old.z(),a[0],a[1],a[2]};
            if(value==n[index]){editedGeneration[index]=-1;return;}n[index]=value;
            editedGeneration[index]=-1;message.setText(" ");applyPose(n,index,old);
        }catch(RuntimeException failure){field.putClientProperty("JComponent.outline","error");
            message.setText(failure instanceof NumberFormatException?t("poseInvalid"):failure.getMessage());}
    }
    private void applyPose(double[] n,int index,Pose old){
        Pose p=Pose.of(n[0],n[1],n[2],n[3],n[4],n[5]);
        if(index<3)p=new Pose(n[0],n[1],n[2],old.qx(),old.qy(),old.qz(),old.qw());
        if(towerSelected()){
            double[] oldAngles=angles(old);
            if(index>=3){
                var stable=new StructureOrient.TowerPose(old.x(),old.y(),old.z(),oldAngles[0],oldAngles[1],oldAngles[2])
                        .withAnglesKeepingPivot(StructureGizmoMath.pivotLocal(StructureCurveMath.towerSpecOf(screen(),model.getWorkspace(),tower)),n[3],n[4],n[5]);
                n[0]=stable.x();n[1]=stable.y();n[2]=stable.z();
            }
            model.setStructureTowerPose(screen(),tower,n[0],n[2],n[1],n[3],n[4],n[5],true,true);
        }
        else if(editor.selectedId()!=null)editor.commit(FreeStructureOps.moveSelection(editor.assembly(),editor.selectedIds,editor.selectedId(),p));
        else if(screen()!=null)model.setStructureScreenPose(screen(),n[0],n[2],n[3],true,true);
    }
    private void copySelected(){if(towerSelected()){int n=model.copyStructureTower(screen(),tower);selectTower(n);}
        else if(editor.assembly()!=null){Assembly a=editor.assembly(),b=FreeStructureOps.duplicateSelection(a,editor.selectedIds,Pose.of(500,0,0,0,0,0));editor.commit(b);editor.chooseInserted(b);}}
    private void removeSelected(){if(towerSelected())model.removeStructureTower(screen(),tower);
        else if(editor.assembly()!=null)editor.commit(FreeStructureOps.removeSelection(editor.assembly(),editor.selectedIds));}

    private void buildPalette(){search.setName("structure.symbolSearch");search.putClientProperty("JTextField.placeholderText",t("searchSymbols"));palettePanel.add(search,BorderLayout.NORTH);
        palette.setName("structure.symbolPalette");palette.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);palette.setFixedCellHeight(74);
        palette.setCellRenderer(new DefaultListCellRenderer(){@Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f){
            JLabel label=(JLabel)super.getListCellRendererComponent(l,v instanceof Template tp?tp.name():"",i,s,f);if(v instanceof Template tp)label.setIcon(new SymbolIcon(tp));return label;}});
        palettePanel.add(new JScrollPane(palette),BorderLayout.CENTER);JPanel bottom=new JPanel(new GridLayout(0,1,4,4));
        bottom.add(button("insertToScreen",()->beginInsertion(palette.getSelectedValue())));
        JButton edit=button("editTemplate",()->openTemplate(palette.getSelectedValue()));edit.setName("structure.paletteEditTemplate");bottom.add(edit);
        bottom.add(button("newTemplate",()->openTemplate(null)));
        bottom.add(button("cancel",()->{cancelTransient();inspectors.show(inspector,"properties");}));palettePanel.add(bottom,BorderLayout.SOUTH);
        search.getDocument().addDocumentListener(new DocumentListener(){public void insertUpdate(DocumentEvent e){filterPalette();}public void removeUpdate(DocumentEvent e){filterPalette();}public void changedUpdate(DocumentEvent e){filterPalette();}});
    }
    private void filterPalette(){Template old=palette.getSelectedValue();paletteModel.clear();String q=search.getText().toLowerCase(java.util.Locale.ROOT);
        for(Template t:model.getFreeStructureTemplates())if(t.name().toLowerCase(java.util.Locale.ROOT).contains(q))paletteModel.addElement(t);
        if(old!=null)for(int k=0;k<paletteModel.size();k++)if(paletteModel.get(k).templateId().equals(old.templateId()))palette.setSelectedIndex(k);
        if(palette.getSelectedIndex()<0&&!paletteModel.isEmpty())palette.setSelectedIndex(0);}
    void beginInsertion(Template template){if(template==null||screen()==null)return;cancelTransient();inserting=template;insertionPose=Pose.IDENTITY;updateGhost();
        message.setText(t("placingOnScreen")+" "+screen().getName()+" · "+t("placeClickEsc"));editor.view.viewport().requestFocusInWindow();}
    boolean inserting(){return inserting!=null;}
    private void updateGhost(){ghost=FreeStructureOps.add(Assembly.forScreen("preview",screen().getId()),inserting,insertionPose);
        String id=ghost.instances().getFirst().id();editor.view.setWorldSelection(java.util.Set.of(id),id);editor.view.reload();}
    List<WorldMesh> insertionMeshes(){return ghost==null?List.of():FreeStructureGeometry.evaluate(ghost,model.getCurrentScene()).worldMeshes();}
    void moveInsertion(double[] ray){if(inserting==null)return;Pose frame=FreeStructureGeometry.screenFrame(screen());
        double d=(frame.y()-ray[1])/ray[4];if(Math.abs(ray[4])<1e-8||d<0)return;
        Vec local=frame.inverse().point(ray[0]+d*ray[3],frame.y(),ray[2]+d*ray[5]);
        insertionPose=Pose.of(Math.rint(local.x()/10)*10,0,Math.rint(local.z()/10)*10,0,0,0);updateGhost();}
    void confirmInsertion(){if(inserting==null)return;Template template=inserting;Pose pose=insertionPose;cancelInsertion();
        Assembly a=model.insertScreenSymbol(screen(),template,pose);editor.chooseInserted(a);inspectors.show(inspector,"properties");updateSelection();}
    void cancelInsertion(){if(inserting==null)return;inserting=null;ghost=null;message.setText(" ");updateSelection();}
    void cancelAutomaticPreview(){if(automatic!=null)automatic.cancel();}
    private void cancelTransient(){editor.interaction.cancel();automatic.cancel();cancelInsertion();}

    private Template selectedTemplate(){return editor.selectedId()==null||editor.assembly()==null?null:editor.assembly().instance(editor.selectedId()).templateSnapshot();}
    void showForm(){cancelTransient();if(form!=null){form.dispose();context.remove(form);}form=new StructureScreenFormPanel(model,this::showScene);context.add(form,"form");form.start();contexts.show(context,"form");}
    void showScene(){contexts.show(context,"scene");editor.view.reload();}
    void openTemplate(Template template){cancelTransient();if(author!=null){authorPair.dispose();author.dispose();context.remove(author.getParent());}
        authorSource=template;AppModel draft=model.createStructureTemplateDraft();
        if(template!=null)draft.setFreeStructureAssembly(FreeStructureOps.add(Assembly.empty(template.name()),template,Pose.IDENTITY));
        author=new FreeStructureEditorPanel(draft);author.setName("structure.templateEditor");JPanel page=new JPanel(new BorderLayout(4,4));
        JPanel bar=new JPanel(new BorderLayout(4,4));bar.add(new JLabel(t("editTemplate")),BorderLayout.WEST);authorName=new JTextField(template==null?t("symbolDefault"):template.name());authorName.setName("structure.templateName");bar.add(authorName,BorderLayout.CENTER);
        JPanel buttons=new JPanel(new FlowLayout(FlowLayout.RIGHT,4,0));buttons.add(button("saveTemplateReturn",this::saveTemplate));
        buttons.add(button("returnConstructor",this::closeTemplate));bar.add(buttons,BorderLayout.EAST);
        authorPair=new StructureRowPairPanel(author,template);JPanel header=new JPanel(new BorderLayout(4,4));header.add(bar,BorderLayout.NORTH);header.add(authorPair,BorderLayout.CENTER);
        page.add(header,BorderLayout.NORTH);page.add(author);context.add(page,"template");contexts.show(context,"template");
    }
    private void saveTemplate(){Assembly a=author.assembly();if(a==null||a.instances().isEmpty())throw new IllegalArgumentException(t("chooseSymbol"));
        Template generated=FreeStructureOps.symbol(a,a.instances().stream().map(Instance::id).collect(java.util.stream.Collectors.toSet()),authorName.getText().trim(),authorPair.left(),authorPair.right());
        if(generated.rowPair()!=null)StructureTemplateRow.validatePair(generated);
        Template current=authorSource==null?null:model.getFreeStructureTemplates().stream().filter(x->x.templateId().equals(authorSource.templateId())).findFirst().orElse(null);
        if(current!=null&&current.revision()!=authorSource.revision())throw new IllegalArgumentException(t("staleRevision"));
        Template saved=new Template(current==null?generated.templateId():current.templateId(),current==null?1:current.revision()+1,generated.name(),generated.parts(),generated.connectors(),generated.partPoses(),generated.hiddenParts(),generated.rowPair());
        model.saveFreeStructureTemplate(saved);closeTemplate();inspectors.show(inspector,"palette");palette.setSelectedValue(saved,true);message.setText(t("symbolSaved"));
    }
    private void closeTemplate(){if(author!=null){Container page=author.getParent();authorPair.dispose();author.dispose();context.remove(page);author=null;}showScene();}
    public void dispose(){if(disposed)return;disposed=true;model.removeListener(listener);editor.dispose();if(author!=null){authorPair.dispose();author.dispose();}if(form!=null)form.dispose();}

    private static final class InspectorColumn extends JPanel implements Scrollable {
        InspectorColumn(){setLayout(new BoxLayout(this,BoxLayout.Y_AXIS));setBorder(BorderFactory.createEmptyBorder(4,4,4,4));}
        public Dimension getPreferredScrollableViewportSize(){return new Dimension(260,400);}
        public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 24;}
        public int getScrollableBlockIncrement(Rectangle r,int o,int d){return Math.max(24,r.height-24);}
        public boolean getScrollableTracksViewportWidth(){return true;}
        public boolean getScrollableTracksViewportHeight(){return false;}
    }

    /** Small orthographic thumbnail of the same snapshot meshes, including hidden/rotated parts. */
    private static final class SymbolIcon implements Icon {
        private final List<WorldMesh> meshes;
        SymbolIcon(Template t){meshes=FreeStructureGeometry.evaluate(FreeStructureOps.add(Assembly.empty("icon"),t,Pose.IDENTITY)).worldMeshes();}
        public int getIconWidth(){return 68;}public int getIconHeight(){return 64;}
        public void paintIcon(Component c,Graphics graphics,int x,int y){Graphics2D g=(Graphics2D)graphics.create();g.translate(x+4,y+4);
            double minX=Double.POSITIVE_INFINITY,minY=minX,maxX=-minX,maxY=-minX;
            for(var mesh:meshes)for(var p:mesh.vertices()){double u=p.x()-.55*p.z(),v=-p.y()+.3*(p.x()+p.z());minX=Math.min(minX,u);maxX=Math.max(maxX,u);minY=Math.min(minY,v);maxY=Math.max(maxY,v);}
            double scale=54/Math.max(1,Math.max(maxX-minX,maxY-minY));g.setColor(c.getForeground());
            for(var mesh:meshes)for(var face:mesh.faces()){Polygon poly=new Polygon();for(int index:face){var p=mesh.vertices().get(index);poly.addPoint((int)((p.x()-.55*p.z()-minX)*scale),(int)((-p.y()+.3*(p.x()+p.z())-minY)*scale));}g.drawPolygon(poly);}g.dispose();}
    }
}
