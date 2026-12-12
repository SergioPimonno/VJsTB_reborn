package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.ScreenPath.Point;
import com.vjstb.ledscheme.model.ScreenPath.Segment;
import com.vjstb.ledscheme.model.ScreenPath.Kind;
import com.vjstb.ledscheme.service.*;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;

/** Isolated draft editor: segment topology, point editing and plan navigation have separate controls. */
public final class ScreenPathEditor extends JPanel {
    private final AppModel model;
    private final Screen screen;
    private final Consumer<Screen> preview;
    private final ScreenGeometryLayout.Columns columns;
    private final DefaultListModel<String> segmentNames=new DefaultListModel<>();
    private final JList<String> segments=new JList<>(segmentNames);
    private final PointTable pointModel=new PointTable();
    private final JTable points=new JTable(pointModel);
    private final JComboBox<String> kind=new JComboBox<>(new String[]{t("path.line"),t("path.arc"),t("path.bezier")});
    private final JCheckBox angleEnabled=new JCheckBox(t("step.angle"),true),radiusEnabled=new JCheckBox(t("step.radius"));
    private final JSpinner angle=new JSpinner(new SpinnerNumberModel(.5,.001,180,.1));
    private final JSpinner radius=new JSpinner(new SpinnerNumberModel(150.0,.001,1000000,10.0));
    private final JButton addPoint=new JButton(t("path.addPoint")),removePoint=new JButton(t("path.removePoint"));
    private final JButton split=new JButton(t("path.split")),remove=new JButton(t("path.remove"));
    private final JCheckBox jointAngles=new JCheckBox(t("path.jointAngles"));
    private final JButton apply=new JButton(t("path.apply"));
    private final JLabel status=new JLabel(" ");
    private String statusText=" ";
    private final ScreenPathPlan plan;
    private final ArrayList<ScreenPath> history=new ArrayList<>();
    private ScreenPath draft;
    private ScreenGeometry.Result fit;
    private boolean filling;

    public ScreenPathEditor(AppModel model,Screen screen,Consumer<Screen> preview,Runnable finished) {
        super(new BorderLayout(8,8));this.model=model;this.screen=screen;this.preview=preview;
        columns=ScreenGeometryLayout.columns(screen,model.typeOf(screen),model.getWorkspace());draft=initialPath();
        plan=new ScreenPathPlan(new ScreenPathPlan.Host() {
            public ScreenPath path(){return draft;}
            public ScreenGeometry.Result fit(){return fit;}
            public List<ScreenGeometry.Column> columns(){return columns.specs();}
            public List<Point> points(int section){return displayedPoints(section);}
            public int selectedSegment(){return selected();}
            public int selectedPoint(){return points.getSelectedRow();}
            public boolean showJointAngles(){return jointAngles.isSelected();}
            public void select(int section,int point){segments.setSelectedIndex(section);points.setRowSelectionInterval(point,point);}
            public void beginDrag(){commitCell();remember();}
            public void move(int section,int point,Point value){draft=ScreenPathEdits.move(draft,section,point,rounded(value));refresh(false);}
        });
        setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
        JPanel steps=new JPanel(new GridLayout(0,4,8,4));
        MathFields.enableExpressions(angle);MathFields.enableExpressions(radius);
        steps.add(angleEnabled);steps.add(angle);steps.add(radiusEnabled);steps.add(radius);
        JPanel north=new JPanel(new BorderLayout(0,4));north.add(steps,BorderLayout.NORTH);
        north.add(new JLabel(t("step.priority")),BorderLayout.SOUTH);add(north,BorderLayout.NORTH);
        JPanel planPanel=new JPanel(new BorderLayout(4,4));
        JPanel navigation=new JPanel(new FlowLayout(FlowLayout.LEADING,6,0));
        JButton frame=new JButton(t("view.fit"));frame.addActionListener(e->plan.frameAll());navigation.add(frame);
        jointAngles.setName("showPathJointAngles");jointAngles.setToolTipText(t("path.jointAnglesHint"));
        jointAngles.addActionListener(e->plan.repaint());navigation.add(jointAngles);
        navigation.add(new JLabel(t("path.frontLegend")));planPanel.add(navigation,BorderLayout.NORTH);
        planPanel.add(plan,BorderLayout.CENTER);planPanel.add(new JLabel("<html><body style='width:390px'>"+t("path.navigation")+"</body></html>"),BorderLayout.SOUTH);
        segments.setName("screenPathSegments");segments.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JPanel sections=new JPanel(new BorderLayout(4,4));sections.setBorder(BorderFactory.createTitledBorder(t("path.sections")));
        sections.add(new JScrollPane(segments),BorderLayout.CENTER);
        JPanel sectionActions=new JPanel(new GridLayout(0,1,4,4));kind.setName("screenPathKind");sectionActions.add(kind);
        split.setName("splitPathSegment");remove.setName("removePathSegment");
        sectionActions.add(split);sectionActions.add(remove);sections.add(sectionActions,BorderLayout.SOUTH);
        points.setName("screenPathPoints");points.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        points.setRowHeight(Math.max(27,points.getRowHeight()));
        points.getColumnModel().getColumn(3).setPreferredWidth(110);
        points.getColumnModel().getColumn(3).setMaxWidth(150);
        points.setToolTipText(t("path.pinHint"));
        for(JComponent control:new JComponent[]{kind,split,remove,addPoint,removePoint})control.setToolTipText(t("path.unpinForTopology"));
        JPanel pointPanel=new JPanel(new BorderLayout(4,4));pointPanel.setBorder(BorderFactory.createTitledBorder(t("path.points")));
        pointPanel.add(new JScrollPane(points),BorderLayout.CENTER);
        JPanel pointActions=new JPanel(new GridLayout(1,2,4,4));pointActions.add(addPoint);pointActions.add(removePoint);
        addPoint.setName("addPathPoint");removePoint.setName("removePathPoint");pointPanel.add(pointActions,BorderLayout.SOUTH);
        JSplitPane controls=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,sections,pointPanel);
        controls.setResizeWeight(.3);controls.setDividerLocation(230);controls.setPreferredSize(new Dimension(700,220));
        JSplitPane splitView=new JSplitPane(JSplitPane.VERTICAL_SPLIT,planPanel,controls);
        splitView.setResizeWeight(.75);splitView.setDividerLocation(330);add(splitView,BorderLayout.CENTER);
        JPanel footer=new JPanel(new BorderLayout(4,4));footer.add(status,BorderLayout.CENTER);
        JPanel buttons=new JPanel(new FlowLayout(FlowLayout.TRAILING));
        apply.setName("applyScreenPath");status.setName("screenPathStatus");
        JButton straight=new JButton(t("path.straight")),cancel=new JButton(t("cancel"));
        buttons.add(straight);buttons.add(apply);buttons.add(cancel);footer.add(buttons,BorderLayout.SOUTH);add(footer,BorderLayout.SOUTH);
        straight.addActionListener(e->{model.updateScreenCurveLive(currentScreen(),ScreenCurveType.FLAT,screen.getStructureCurveRadiusMm(),true,true);finished.run();});
        apply.addActionListener(e->{if(!commitCell())return;updatePreview();if(!apply.isEnabled())return;
            try{model.approveScreenPath(currentScreen(),draft);finished.run();}catch(RuntimeException ex){showError(ex);}});
        cancel.addActionListener(e->finished.run());
        segments.addListSelectionListener(e->{if(!filling&&!e.getValueIsAdjusting()){syncSelection();plan.repaint();}});
        points.getSelectionModel().addListSelectionListener(e->{updatePointButtons();plan.repaint();});
        kind.addActionListener(e->{if(!filling)edit(p->ScreenPathEdits.convert(p,selected(),Kind.values()[kind.getSelectedIndex()]));});
        split.addActionListener(e->edit(p->ScreenPathEdits.split(p,selected())));
        remove.addActionListener(e->edit(p->ScreenPathEdits.removeSegment(p,selected())));
        addPoint.addActionListener(e->edit(p->ScreenPathEdits.addPoint(p,selected())));
        removePoint.addActionListener(e->edit(p->ScreenPathEdits.removePoint(p,selected(),points.getSelectedRow())));
        angle.addChangeListener(e->stepsChanged());radius.addChangeListener(e->stepsChanged());
        angleEnabled.addActionListener(e->stepsChanged());radiusEnabled.addActionListener(e->stepsChanged());
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),"cancel",finished);
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_Z,InputEvent.CTRL_DOWN_MASK),"undoDraft",()->{
            if(points.isEditing())points.getCellEditor().cancelCellEditing();
            if(!history.isEmpty()){draft=history.removeLast();refresh(true);}
        });
        addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){renderStatus();}});
        refresh(true);
    }
    private Screen currentScreen(){
        return model.getCurrentScene().getScreens().stream().filter(s->s.getId().equals(screen.getId())).findFirst()
                .orElseThrow(()->new IllegalArgumentException(t("path.screenRemoved")));
    }
    private ScreenPath initialPath(){
        if(screen.getScreenPath()!=null)return screen.getScreenPath();
        double width=columns.specs().stream().mapToDouble(ScreenGeometry.Column::widthMm).sum();
        var path=new ScreenPath(new Point(0,0),List.of(Segment.line(new Point(width,0))),true,.5,false,150,0,List.of());
        if(screen.getStructureCurveType().isCurved()){
            var poses=ScreenGeometryLayout.poses(screen,model.typeOf(screen),model.getWorkspace());var list=new ArrayList<Segment>();
            for(int i=0;i<poses.size();i++)list.add(Segment.line(poses.get(i).at(columns.specs().get(i).widthMm()/2)));
            if(!list.isEmpty())path=new ScreenPath(poses.getFirst().at(-columns.specs().getFirst().widthMm()/2),list,false,.5,false,150,0,List.of());
        }
        return path;
    }
    static String t(String key){return UiText.get("prerig",key);}
    private int selected(){return Math.max(0,segments.getSelectedIndex());}
    private static Point rounded(Point p){return new Point(Math.rint(p.x()*10)/10,Math.rint(p.z()*10)/10);}
    private void bind(KeyStroke key,String name,Runnable action){
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(key,name);
        getActionMap().put(name,new AbstractAction(){public void actionPerformed(ActionEvent e){action.run();}});
    }
    private boolean commitCell(){return !points.isEditing()||points.getCellEditor().stopCellEditing();}
    private void remember(){history.add(draft);if(history.size()>100)history.removeFirst();}
    private void edit(UnaryOperator<ScreenPath> operation){
        if(!commitCell())return;
        try{ScreenPath next=operation.apply(draft);if(!next.equals(draft)){remember();draft=next;refresh(true);}}
        catch(RuntimeException ex){showError(ex);}
    }
    private void stepsChanged(){
        if(filling)return;
        edit(p->new ScreenPath(p.start(),p.segments(),angleEnabled.isSelected(),((Number)angle.getValue()).doubleValue(),
                radiusEnabled.isSelected(),((Number)radius.getValue()).doubleValue(),0,List.of()));
    }
    private void refresh(boolean topology){
        filling=true;
        try{
            if(topology){
                int index=Math.min(selected(),draft.segments().size()-1);segmentNames.clear();
                for(int i=0;i<draft.segments().size();i++)segmentNames.addElement((i+1)+" · "+t("path."+draft.segments().get(i).kind().name().toLowerCase(java.util.Locale.ROOT)));
                segments.setSelectedIndex(index);
            }
            angleEnabled.setSelected(draft.angleStepEnabled());radiusEnabled.setSelected(draft.radiusStepEnabled());
            angle.setValue(draft.angleStepDeg());radius.setValue(draft.radiusStepMm());
        }finally{filling=false;}
        updatePreview();syncSelection();
    }
    private void syncSelection(){
        filling=true;try{kind.setSelectedIndex(draft.segments().get(selected()).kind().ordinal());}finally{filling=false;}
        int row=points.getSelectedRow();pointModel.fireTableDataChanged();
        if(row>=0&&row<pointModel.getRowCount())points.setRowSelectionInterval(row,row);updatePointButtons();
    }
    private void updatePointButtons(){
        if(draft==null||filling)return;
        boolean bezier=draft.segments().get(selected()).kind()==Kind.BEZIER;int count=ScreenPathEdits.points(draft,selected()).size(),row=points.getSelectedRow();
        boolean pinnedControls=ScreenPathEdits.hasPinnedControls(draft,selected());
        kind.setEnabled(!pinnedControls);split.setEnabled(!pinnedControls);
        remove.setEnabled(ScreenPathEdits.canRemoveSegment(draft,selected()));
        addPoint.setEnabled(bezier&&!pinnedControls);
        removePoint.setEnabled(bezier&&count>3&&row>0&&row<count-1&&!ScreenPathEdits.anchored(draft,selected(),row));
    }
    private void showError(RuntimeException ex){apply.setEnabled(false);showStatus(String.valueOf(ex.getMessage()));}
    private void updatePreview(){
        try{
            if(!columns.compatible())throw new IllegalArgumentException(t(columns.incompatibility()));
            fit=ScreenGeometry.fit(draft,columns.specs());if(fit.columns().isEmpty())throw new IllegalArgumentException(t("path.empty"));
            if(fit.endpointsClosed()){
                Screen ghost=screen.copy();ghost.setScreenPath(draft.approved(fit.columns().getFirst().yawDeg(),fit.joints()));preview.accept(ghost);
            } else preview.accept(null);
            String message=t("path.edgeHint")+" · "+t("path.deviation")+" "+String.format(UiText.locale(),"%.1f",fit.maxDeviationMm())+" "+t("mm")
                    +(fit.targetTooShort()?" · "+t("path.short"):"")
                    +((fit.unknownLimits()||columns.unknownLimits())?" · "+t("path.unknownLimits"):"");
            if(!fit.endpointsClosed())message=t("path.endpointConflict").replace("{0}",String.format(UiText.locale(),"%.1f",fit.endpointDeviationMm()))+" · "+message;
            showStatus(message);apply.setEnabled(fit.endpointsClosed());plan.repaint();
        }catch(RuntimeException ex){fit=null;preview.accept(null);showError(ex);plan.repaint();}
    }
    private void showStatus(String message){statusText=message;renderStatus();}
    private void renderStatus(){
        int width=Math.max(200,getWidth()>0?getWidth()-32:560);var fm=status.getFontMetrics(status.getFont());
        StringBuilder html=new StringBuilder("<html>");int used=0;
        for(String word:statusText.split(" ")){int size=fm.stringWidth(word+" ");if(used>0&&used+size>width){html.append("<br>");used=0;}
            html.append(word.replace("&","&amp;").replace("<","&lt;")).append(' ');used+=size;}
        status.setText(html.append("</html>").toString());
    }
    private List<Point> displayedPoints(int index){
        // Handles and numeric cells must edit the same requested coordinates. Fitted edges can differ.
        return ScreenPathEdits.points(draft,index);
    }
    private final class PointTable extends AbstractTableModel {
        public int getRowCount(){return draft==null?0:ScreenPathEdits.points(draft,selected()).size();}
        public int getColumnCount(){return 4;}
        public Class<?> getColumnClass(int c){return c==3?Boolean.class:String.class;}
        public String getColumnName(int c){return c==0?t("path.point"):c==1?"X, "+t("mm"):c==2?"Z, "+t("mm"):t("path.pinned");}
        public Object getValueAt(int row,int col){
            if(col==0)return (selected()+1)+"."+(row+1)+(ScreenPathEdits.outerEdge(draft,selected(),row)?" · "+t(row==0?"path.leftEdge":"path.rightEdge"):"");
            if(col==3)return ScreenPathEdits.anchored(draft,selected(),row);
            Point p=displayedPoints(selected()).get(row);return String.format(java.util.Locale.ROOT,"%.1f",col==1?p.x():p.z());
        }
        public boolean isCellEditable(int row,int col){return col==3||col>0&&!ScreenPathEdits.anchored(draft,selected(),row);}
        public void setValueAt(Object value,int row,int col){
            try{
                ScreenPath changed;
                if(col==3)changed=ScreenPathEdits.setPinned(draft,selected(),row,Boolean.TRUE.equals(value));
                else {
                    if(col!=1&&col!=2)return;
                    double n=MathExpr.eval(String.valueOf(value));Point old=ScreenPathEdits.points(draft,selected()).get(row);
                    Point next=rounded(new Point(col==1?n:old.x(),col==2?n:old.z()));changed=ScreenPathEdits.move(draft,selected(),row,next);
                }
                if(!changed.equals(draft)){remember();draft=changed;refresh(false);}
            }catch(RuntimeException ex){showError(ex);}
        }
    }
}
