package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import com.vjstb.ledscheme.service.stageviz.StageVizCabinetLayout;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/** Common AVM/AVE screen assembly workspace. Supports are edited separately in the structure editor. */
public final class Prerig3DPanel extends JPanel {
    private final AppModel model;
    private final StageVizLayout layout=new StageVizLayout();
    private final StageViz3DPanel view;
    private final JComboBox<StageVizLayout> spaces = new JComboBox<>();
    private final JPanel spaceRow = new JPanel(new FlowLayout(FlowLayout.LEADING,6,3));
    private final SceneTextureChanges textures = new SceneTextureChanges();
    private List<StageViz3DPanel.Item> items=List.of();
    private final JComboBox<Screen> selected=new JComboBox<>(),reference=new JComboBox<>();
    private final JComboBox<String> side=new JComboBox<>(new String[]{t("attach.right"),t("attach.left")});
    private final JSpinner joint=new JSpinner(new SpinnerNumberModel(180.0,1.0,180.0,.5));
    private final JCheckBox toward=new JCheckBox(t("attach.toward"),true);
    private final JCheckBox jointAngles=new JCheckBox(t("path.jointAngles"));
    private final JButton snap=new JButton(t("attach.preview"));
    private final JLabel status=new JLabel(" ");
    private final AppModel.Listener listener=this::requestRefresh;
    private boolean filling,subscribed;
    private Screen ghost;
    private Attachment pending;
    private JDialog pathDialog;
    private record Attachment(String mover,String reference,boolean right,double angle,boolean toward) { }
    private static String t(String key){return UiText.get("prerig",key);}

    public Prerig3DPanel(AppModel model) {
        super(new BorderLayout(6,6));this.model=model;
        layout.setShowLabels(true);
        view=new StageViz3DPanel(new StageViz3DPanel.Host(){
            public List<StageViz3DPanel.Item> items(){return items;}
            public StageVizLayout layout(){return layout;}
            public void onSelected(String id){
                if(id!=null)for(Screen s:screens())if(s.getId().equals(id)){model.selectScreen(s);break;}
            }
            public boolean showGizmo(){return true;}
            public void onPlacementChanged(String id,boolean finished){
                if(!finished)return;
                java.util.Map<String,StageVizPlacement> moved=new java.util.LinkedHashMap<>();
                for(var item:items)if(!item.ghost)moved.put(item.screenId,item.placement);
                model.movePrerigScreens(moved);
                offerSnap(model.getCurrentScreen());
            }
        });
        add(view,BorderLayout.CENTER);
        JPanel toolbar=new JPanel(new FlowLayout(FlowLayout.LEADING,6,3));
        selected.setPreferredSize(new Dimension(160,28));selected.setRenderer(renderer());reference.setRenderer(renderer());
        toolbar.add(selected);
        button(toolbar,"path.edit",this::editPath);
        button(toolbar,"layout.arrange",()->model.arrangeStructureScreensInLine(screens(),0));
        button(toolbar,"view.fit",view::frameAll);
        button(toolbar,"view.top",this::frameTop);
        spaces.setName("sceneSpaceLayout");
        spaces.setPreferredSize(new Dimension(180,28));
        spaces.setRenderer(new DefaultListCellRenderer(){
            public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f){
                return super.getListCellRendererComponent(l,v instanceof StageVizLayout item?item.getName():v,i,s,f);
            }
        });
        spaces.addActionListener(e->{if(!filling&&spaces.getSelectedItem() instanceof StageVizLayout item)model.selectStageVizLayout(item);});
        JLabel spaceLabel=new JLabel(UiText.get("sceneMedia","space.label"));spaceLabel.setLabelFor(spaces);
        spaceRow.add(spaceLabel);spaceRow.add(spaces);
        JPanel header=new JPanel(new GridLayout(0,1));header.add(spaceRow);header.add(toolbar);
        JPanel display=new JPanel(new FlowLayout(FlowLayout.LEADING,6,0));
        jointAngles.setName("showPreviewJointAngles");jointAngles.setToolTipText(t("path.jointAnglesHint"));
        jointAngles.addActionListener(e->view.setShowJointAngles(jointAngles.isSelected()));display.add(jointAngles);header.add(display);
        add(header,BorderLayout.NORTH);
        JPanel controls=new JPanel(new GridLayout(0,2,6,5));
        controls.add(new JLabel(t("attach.to")));controls.add(reference);
        controls.add(new JLabel(t("attach.side")));controls.add(side);
        MathFields.enableExpressions(joint);
        controls.add(new JLabel(t("attach.angle")));controls.add(joint);
        controls.add(toward);controls.add(snap);
        JButton cancel=new JButton(t("cancel"));controls.add(cancel);
        JPanel footer=new JPanel(new BorderLayout(6,4));footer.add(controls,BorderLayout.CENTER);footer.add(status,BorderLayout.SOUTH);
        add(footer,BorderLayout.SOUTH);
        selected.addActionListener(e->{if(!filling&&selected.getSelectedItem() instanceof Screen s)model.selectScreen(s);});
        reference.addActionListener(e->{if(!filling)cancelPreview();});side.addActionListener(e->cancelPreview());
        toward.addActionListener(e->cancelPreview());joint.addChangeListener(e->cancelPreview());
        snap.addActionListener(e->snap());cancel.addActionListener(e->cancelPreview());
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),"cancel");
        getActionMap().put("cancel",new AbstractAction(){public void actionPerformed(ActionEvent e){cancelPreview();}});
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_Z,InputEvent.CTRL_DOWN_MASK),"undo");
        getActionMap().put("undo",new AbstractAction(){public void actionPerformed(ActionEvent e){cancelPreview();model.undo();}});
        addHierarchyListener(e->{if((e.getChangeFlags()&HierarchyEvent.SHOWING_CHANGED)!=0&&isShowing())refresh();});
        refresh();
    }
    private void frameTop(){
        List<double[][]> points=new ArrayList<>();
        for(var item:items)for(var cabinet:item.cabinets)points.add(cabinet.mesh.world(item.placement,item.widthMm,item.heightMm));
        double[] bounds=com.vjstb.ledscheme.service.stageviz.StageVizMath.bounds(points);
        double[] centre={(bounds[0]+bounds[3])/2,(bounds[1]+bounds[4])/2,(bounds[2]+bounds[5])/2};
        double distance=Math.max(bounds[3]-bounds[0],bounds[5]-bounds[2])*1.4+2000;
        view.setCamera(com.vjstb.ledscheme.service.stageviz.StageVizMath.lookAt("",centre,0,-80,distance));
    }
    private static ListCellRenderer<? super Screen> renderer(){
        return new DefaultListCellRenderer(){
            public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f){
                return super.getListCellRendererComponent(l,v instanceof Screen screen?screen.getName():v,i,s,f);
            }
        };
    }
    private static void button(JPanel panel,String key,Runnable action){
        JButton b=new JButton(t(key));b.addActionListener(e->action.run());panel.add(b);
    }
    private List<Screen> screens(){return model.getCurrentScene()==null?List.of():model.getCurrentScene().getScreens();}
    @Override public void addNotify(){super.addNotify();if(!subscribed){model.addListener(listener);subscribed=true;}requestRefresh();}
    @Override public void removeNotify(){
        if(subscribed){model.removeListener(listener);subscribed=false;}
        if(pathDialog!=null)pathDialog.dispose();
        super.removeNotify();
    }
    public void dispose(){if(subscribed)model.removeListener(listener);subscribed=false;if(pathDialog!=null)pathDialog.dispose();view.dispose();}
    private void requestRefresh(){
        if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(this::requestRefresh);return;}
        if(isShowing())refresh(); // Hidden views rebuild once when shown, not on every edit elsewhere.
    }
    private void refresh(){
        if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(this::refresh);return;}
        filling=true;
        try{
            var space=model.activeStageVizLayout();
            if(space!=null)space=model.ensureSceneSpace();
            spaceRow.setVisible(space!=null);
            spaces.setModel(new DefaultComboBoxModel<>(model.stageVizLayouts().toArray(new StageVizLayout[0])));
            spaces.setSelectedItem(space);
            Screen current=model.getCurrentScreen();
            Screen oldRef=(Screen)reference.getSelectedItem();
            selected.removeAllItems();reference.removeAllItems();
            for(Screen s:screens()){
                selected.addItem(s);
                if(s!=current)reference.addItem(s);
            }
            selected.setSelectedItem(current);
            if(oldRef!=null)for(int i=0;i<reference.getItemCount();i++)if(reference.getItemAt(i).getId().equals(oldRef.getId()))reference.setSelectedIndex(i);
            ghost=null;pending=null;snap.setText(t("attach.preview"));
            if(current!=null&&model.typeOf(current)!=null){
                String issue=ScreenGeometryLayout.validation(current,model.typeOf(current),model.getWorkspace());
                status.setText(issue==null?t("view.hint"):t(issue));
            }
            rebuildItems();view.setSelected(current==null?null:current.getId());
        } finally {filling=false;}
    }
    private void rebuildItems(){
        List<StageViz3DPanel.Item> result=new ArrayList<>();
        for(Screen screen:screens())addItem(result,screen,false);
        if(ghost!=null)addItem(result,ghost,true);
        items=List.copyOf(result);view.reload();view.invalidateTextures(textures.changed(model,screens()));
    }
    private void addItem(List<StageViz3DPanel.Item> out,Screen screen,boolean isGhost){
        CabinetType type=model.typeOf(screen);if(type==null)return;
        var geometry=isGhost?StageVizCabinetLayout.of(screen,type,model.getWorkspace()):model.sceneGeometry(screen);
        List<StageViz3DPanel.CabinetBox> boxes=new ArrayList<>();
        for(var b:geometry.boxes())boxes.add(new StageViz3DPanel.CabinetBox(b.xMm(),b.yMm(),b.wMm(),b.hMm(),b.depthMm(),
            b.cabU0(),b.cabV0(),b.cabU1(),b.cabV1(),b.maskU0(),b.maskV0(),b.maskU1(),b.maskV1(),b.mesh()));
        var shared=model.activeStageVizLayout();
        var placement=!isGhost&&shared!=null?shared.placementFor(screen.getId()):null;
        placement=placement==null?PrerigLayouts.placement(screen,type,geometry):placement.copy();
        out.add(new StageViz3DPanel.Item((isGhost?"ghost:":"")+screen.getId(),screen.getName(),"",geometry.widthMm(),geometry.heightMm(),
            placement,boxes,geometry.maskRectMm(),List.of(),()->StageVizTextures.cabinets(screen,type,model.getWorkspace(),1024),
            ()->StageVizTextures.mask(screen,type,model.getWorkspace(),1024),isGhost,geometry.solids(),
            screen.getMountType()==ScreenMountType.FLOOR?List.of():com.vjstb.ledscheme.service.stageviz.StageVizJointAngles.of(geometry)));
    }
    private void cancelPreview(){
        if(filling)return;ghost=null;pending=null;snap.setText(t("attach.preview"));rebuildItems();
    }
    private void offerSnap(Screen mover){
        var candidate=ScreenEdgeSnap.nearest(mover,screens(),model::typeOf,model.getWorkspace(),150);
        if(candidate==null)return;
        filling=true;
        try{
            reference.setSelectedItem(candidate.reference());side.setSelectedIndex(candidate.right()?0:1);
            joint.setValue(candidate.interiorAngle());toward.setSelected(candidate.toward());
        }finally{filling=false;}
        snap();
    }
    private void snap(){
        if(!(selected.getSelectedItem() instanceof Screen mover)||!(reference.getSelectedItem() instanceof Screen ref))return;
        try{
            if(pending!=null){
                model.attachStructureScreen(mover,ref,pending.right(),pending.angle(),pending.toward());return;
            }
            boolean right=side.getSelectedIndex()==0;double angle=((Number)joint.getValue()).doubleValue();
            var pose=model.previewScreenAttachment(mover,ref,right,angle,toward.isSelected());
            ghost=mover.copy();ghost.setStructurePoseXMm(pose.anchorX());ghost.setStructurePoseZMm(pose.anchorZ());ghost.setStructurePoseYawDeg(pose.yawDeg());
            ghost.setStructureScreenElevationMm(ref.getStructureScreenElevationMm());
            pending=new Attachment(mover.getId(),ref.getId(),right,angle,toward.isSelected());
            snap.setText(t("attach.commit"));status.setText(t("attach.hint"));rebuildItems();
        }catch(IllegalArgumentException ex){status.setText(ex.getMessage());}
    }
    public void editPath(){
        Screen screen=model.getCurrentScreen();if(screen==null||model.typeOf(screen)==null)return;
        if(pathDialog!=null){pathDialog.toFront();return;}
        JDialog dialog=new JDialog(SwingUtilities.getWindowAncestor(this),t("path.title"),Dialog.ModalityType.MODELESS);
        pathDialog=dialog;
        Runnable close=dialog::dispose;
        dialog.setContentPane(new ScreenPathEditor(model,screen,s->{ghost=s;pending=null;snap.setText(t("attach.preview"));rebuildItems();},close));
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){pathDialog=null;cancelPreview();}});
        dialog.setSize(980,790);dialog.setLocationRelativeTo(this);dialog.setVisible(true);
    }
    public static void showDialog(Component owner,AppModel model){
        JDialog dialog=new JDialog(SwingUtilities.getWindowAncestor(owner),t("title"),Dialog.ModalityType.MODELESS);
        Prerig3DPanel panel=new Prerig3DPanel(model);dialog.setContentPane(panel);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.addWindowListener(new WindowAdapter(){public void windowClosed(WindowEvent e){panel.dispose();}});
        dialog.setSize(1100,800);dialog.setLocationRelativeTo(owner);dialog.setVisible(true);
    }
}
