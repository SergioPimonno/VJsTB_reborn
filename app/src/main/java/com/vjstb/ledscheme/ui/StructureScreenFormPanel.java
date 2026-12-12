package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.FreeStructureTemplatePanel.t;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.service.*;
import java.awt.*;
import java.util.List;
import javax.swing.*;

/** Embeds the existing draft editor; the side preview reads only a detached screen. */
final class StructureScreenFormPanel extends JPanel {
    private final AppModel model;
    private final Runnable back;
    private final StageVizLayout layout=new StageVizLayout();
    private final StageViz3DPanel view;
    private Screen ghost;
    private String screenId;
    StructureScreenFormPanel(AppModel model,Runnable back){
        super(new BorderLayout());this.model=model;this.back=back;
        view=new StageViz3DPanel(new StageViz3DPanel.Host(){
            public StageVizLayout layout(){return layout;}
            public List<StageViz3DPanel.Item> items(){
                if(ghost==null||model.typeOf(ghost)==null)return List.of();
                Scene scene=new Scene();scene.getScreens().add(ghost);layout.getPlacements().clear();
                layout.getPlacements().add(PrerigLayouts.placement(ghost,model.typeOf(ghost),model.getWorkspace()));
                return StageVizSceneItems.build(model,scene,layout,0,2048,2048);
            }
            public void onSelected(String id){}
            public void onPlacementChanged(String id,boolean finished){}
        });view.setName("structureFormPreview");
    }
    void start(){
        removeAll();Screen screen=model.getCurrentScreen();screenId=screen==null?null:screen.getId();ghost=null;
        JPanel header=new JPanel(new BorderLayout(6,4));
        header.add(new JLabel(t("screenForm")+": "+(screen==null?t("chooseScreen"):screen.getName())),BorderLayout.CENTER);
        JButton returnButton=new JButton(t("returnConstructor"));returnButton.setName("structure.formBack");returnButton.addActionListener(e->back.run());
        header.add(returnButton,BorderLayout.EAST);add(header,BorderLayout.NORTH);
        if(screen==null||model.typeOf(screen)==null){add(new JLabel(t("formNeedsCabinet")),BorderLayout.CENTER);revalidate();repaint();return;}
        var columns=ScreenGeometryLayout.columns(screen,model.typeOf(screen),model.getWorkspace());
        if(!columns.compatible()||columns.specs().isEmpty()){add(new JLabel(t("formNeedsCabinet")),BorderLayout.CENTER);revalidate();repaint();return;}
        ScreenPathEditor path=new ScreenPathEditor(model,screen,s->{ghost=s;view.reload();view.frameAll();},back);
        path.setName("structureScreenPathEditor");path.setMinimumSize(new Dimension(560,300));view.setMinimumSize(new Dimension(240,200));
        JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,path,view);split.setResizeWeight(.65);split.setDividerLocation(720);
        add(split,BorderLayout.CENTER);revalidate();repaint();view.frameAll();
    }
    void refresh(){if(!java.util.Objects.equals(screenId,model.getCurrentScreen()==null?null:model.getCurrentScreen().getId()))start();}
    void dispose(){view.dispose();}
}
