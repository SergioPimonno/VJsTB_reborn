package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.FreeStructureTemplatePanel.t;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.FreeStructure;
import com.vjstb.ledscheme.model.FreeStructure.*;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.service.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/** Inline authoring of the planner's primitives. No modal geometry/library/connector windows. */
final class UnifiedStructureToolsPanel extends JPanel {
    final JTabbedPane tabs=new JTabbedPane();
    final JPanel points=column();
    private final FreeStructureEditorPanel editor;
    private final JTextField name=new JTextField(),groupName=new JTextField(),connectorName=new JTextField(),compatibility=new JTextField("visual");
    private final JTextField[] dimensions={new JTextField(),new JTextField(),new JTextField()};
    private final JComboBox<Integer> block=new JComboBox<>();
    private final JCheckBox hidden=new JCheckBox(t("hiddenBlock"));
    private final JSpinner twist=new JSpinner(new SpinnerNumberModel(0d,-180d,180d,15d));
    private final JToggleButton createPoint=new JToggleButton(t("pointOnFace")),movePoint=new JToggleButton(t("movePointOnFace"));
    private final JComboBox<Screen> screens=new JComboBox<>();
    private final JComboBox<Integer> towers=new JComboBox<>();
    private final JButton applyBlock,group,ungroup,rename,symbol,alongside,replace;
    private int mode;
    private boolean syncing;

    UnifiedStructureToolsPanel(FreeStructureEditorPanel editor){
        super(new BorderLayout());this.editor=editor;
        JPanel blocks=column();JPanel palette=new JPanel(new GridLayout(0,2,4,4));
        for(String key:RoomPartsDialog.primitiveKeys()){
            JButton button=new JButton("+ "+UiText.get("room",key));button.setName("constructor."+key);
            button.addActionListener(e->run(()->{var p=RoomPartsDialog.primitive(key);
                editor.insert(new Template(FreeStructure.newId(),1,p.getName(),List.of(p),List.of()));}));palette.add(button);
        }
        blocks.add(palette);blocks.add(new JLabel(t("selectedBlock")));block.setName("constructor.block");blocks.add(block);
        blocks.add(fields(new String[]{t("elementName"),t("width"),t("height"),t("depth")},new JComponent[]{name,dimensions[0],dimensions[1],dimensions[2]}));
        name.setName("constructor.blockName");for(int k=0;k<3;k++)dimensions[k].setName("constructor.dimension"+k);
        hidden.setName("constructor.hidden");blocks.add(hidden);applyBlock=button("applyBlock",this::applyBlock);blocks.add(applyBlock);
        blocks.add(hint("blockHint"));
        JPanel groups=column();groupName.setName("constructor.groupName");groups.add(new JLabel(t("groupName")));groups.add(groupName);
        group=button("makeGroup",()->{editor.commit(FreeStructureOps.group(editor.assembly(),editor.selectedIds,required(groupName)));});
        rename=button("renameGroup",()->editor.commit(FreeStructureOps.renameGroup(editor.assembly(),editor.selectedGroup().id(),required(groupName))));
        ungroup=button("ungroup",()->editor.commit(FreeStructureOps.ungroup(editor.assembly(),editor.selectedGroup().id())));
        symbol=button("saveSymbol",()->{Template s=FreeStructureOps.symbol(editor.assembly(),editor.selectedIds,required(groupName));
            editor.model.saveFreeStructureTemplate(s);editor.showError(t("symbolSaved"));});
        groups.add(group);groups.add(rename);groups.add(ungroup);groups.add(symbol);groups.add(hint("groupHint"));
        connectorName.setName("constructor.connectorName");compatibility.setName("constructor.compatibility");twist.setName("constructor.twist");
        points.add(fields(new String[]{t("connector"),t("compatibility"),t("normalTwist")},new JComponent[]{connectorName,compatibility,twist}));
        createPoint.setName("constructor.pointOnFace");movePoint.setName("constructor.movePointOnFace");
        createPoint.addActionListener(e->surfaceMode(createPoint.isSelected()?1:0));movePoint.addActionListener(e->surfaceMode(movePoint.isSelected()?2:0));
        twist.addChangeListener(e->{if(!syncing)editor.view.reload();});
        points.add(createPoint);points.add(movePoint);points.add(hint("faceHint"));
        JPanel towerPanel=column();screens.setName("constructor.screens");towers.setName("constructor.towers");
        screens.setRenderer(new DefaultListCellRenderer(){@Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f){
            return super.getListCellRendererComponent(l,v instanceof Screen screen?screen.getName():"",i,s,f);}});
        towers.setRenderer(new DefaultListCellRenderer(){@Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f){
            return super.getListCellRendererComponent(l,v instanceof Integer n?t("tower")+" "+(n+1):"",i,s,f);}});
        towerPanel.add(new JLabel(t("screenTowers")));towerPanel.add(screens);towerPanel.add(towers);
        alongside=button("symbolAlongside",()->place(false));replace=button("symbolInstead",()->place(true));

        towerPanel.add(alongside);towerPanel.add(replace);towerPanel.add(hint("towerSymbolHint"));
        tabs.setName("constructorTools");tabs.addTab(t("blocks"),new JScrollPane(blocks));tabs.addTab(t("groupsSymbols"),new JScrollPane(groups));
        tabs.addTab(t("connectors"),new JScrollPane(points));tabs.addTab(t("towers"),new JScrollPane(towerPanel));add(tabs);
        block.addActionListener(e->{if(!syncing)loadBlock();});
        screens.addActionListener(e->{if(!syncing){Screen chosen=(Screen)screens.getSelectedItem();if(chosen!=null&&chosen!=editor.selectedScreen())editor.model.selectScreen(chosen);refreshTowers();}});
        groupName.setText(t("symbolDefault"));connectorName.setText(t("connector"));
    }
    private static final class Column extends JPanel implements Scrollable {
        Column(){setLayout(new BoxLayout(this,BoxLayout.Y_AXIS));setBorder(BorderFactory.createEmptyBorder(6,6,6,6));}
        @Override protected void addImpl(Component c,Object constraints,int index){
            if(c instanceof JComponent component){component.setAlignmentX(LEFT_ALIGNMENT);
                component.setMaximumSize(new Dimension(Integer.MAX_VALUE,component.getPreferredSize().height));}
            super.addImpl(c,constraints,index);
        }
        public Dimension getPreferredScrollableViewportSize(){return new Dimension(320,400);}
        public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 24;}
        public int getScrollableBlockIncrement(Rectangle r,int o,int d){return Math.max(24,r.height-24);}
        public boolean getScrollableTracksViewportWidth(){return true;}
        public boolean getScrollableTracksViewportHeight(){return false;}
    }
    private static JPanel column(){return new Column();}
    private static JPanel fields(String[] labels,JComponent[] values){JPanel p=new JPanel(new GridLayout(0,2,4,4));for(int k=0;k<labels.length;k++){
        JLabel label=new JLabel(labels[k]);label.setLabelFor(values[k]);p.add(label);p.add(values[k]);}p.setMaximumSize(new Dimension(Integer.MAX_VALUE,p.getPreferredSize().height));return p;}
    private static JLabel hint(String key){JLabel label=new JLabel("<html><body style='width:235px'>"+t(key)+"</body></html>");label.setBorder(BorderFactory.createEmptyBorder(8,0,0,0));return label;}
    private JButton button(String key,Runnable action){JButton b=new JButton(t(key));b.setName("constructor."+key);b.addActionListener(e->run(action));return b;}
    private void run(Runnable action){try{editor.interaction.cancel();action.run();}catch(RuntimeException e){editor.showError(e.getMessage());}}
    private static String required(JTextField f){return FreeStructure.text(f.getText().trim());}
    private Instance selected(){Assembly a=editor.assembly();return a==null||editor.selectedId()==null?null:a.instance(editor.selectedId());}
    void refresh(){syncing=true;Instance i=selected();Integer old=(Integer)block.getSelectedItem();block.removeAllItems();
        if(i!=null)for(int k=0;k<i.templateSnapshot().parts().size();k++)block.addItem(k);
        if(old!=null&&old<block.getItemCount())block.setSelectedItem(old);
        block.setRenderer(new DefaultListCellRenderer(){@Override public Component getListCellRendererComponent(JList<?> l,Object v,int n,boolean s,boolean f){
            var item=selected();String label=v instanceof Integer k&&item!=null?(k+1)+" · "+item.templateSnapshot().parts().get(k).getName():"";
            return super.getListCellRendererComponent(l,label,n,s,f);}});
        loadBlock();Group g=editor.selectedGroup();if(g!=null)groupName.setText(g.name());
        group.setEnabled(editor.selectedIds.size()>1);ungroup.setEnabled(g!=null);rename.setEnabled(g!=null);symbol.setEnabled(i!=null);
        createPoint.setEnabled(editor.scene()!=null);movePoint.setEnabled(i!=null&&editor.connectorId()!=null);
        if(i!=null&&editor.connectorId()!=null){Connector c=i.templateSnapshot().connector(editor.connectorId());connectorName.setText(c.name());compatibility.setText(c.group());}
        String oldScreen=editor.selectedScreen()==null?null:editor.selectedScreen().getId();screens.removeAllItems();
        if(editor.scene()!=null)for(Screen screen:editor.scene().getScreens())if(screen.getMountType()==com.vjstb.ledscheme.model.ScreenMountType.STRUCTURE){screens.addItem(screen);if(screen.getId().equals(oldScreen))screens.setSelectedItem(screen);}
        syncing=false;refreshTowers();
    }
    private void loadBlock(){Instance i=selected();Integer index=(Integer)block.getSelectedItem();boolean exists=i!=null&&index!=null;
        applyBlock.setEnabled(exists);hidden.setEnabled(exists);name.setEnabled(exists);for(JTextField f:dimensions)f.setEnabled(exists);
        if(!exists){name.setText("");for(JTextField f:dimensions)f.setText("");hidden.setSelected(false);return;}
        var p=i.templateSnapshot().parts().get(index);name.setText(p.getName());double[] d={p.getWidthMm(),p.getHeightMm(),p.getDepthMm()};
        for(int k=0;k<3;k++)dimensions[k].setText(Double.toString(d[k]));hidden.setSelected(i.templateSnapshot().hiddenParts().contains(index));
    }
    private void applyBlock(){Instance i=selected();if(i==null)return;int index=(Integer)block.getSelectedItem();Template t=i.templateSnapshot();
        var parts=new ArrayList<>(t.parts());var p=parts.get(index);p.setName(required(name));
        double[] d=new double[3];for(int k=0;k<3;k++){d[k]=Double.parseDouble(dimensions[k].getText().trim().replace(',','.'));if(!Double.isFinite(d[k])||d[k]<=0)throw new IllegalArgumentException(t("positiveDimensions"));}
        p.setWidthMm(d[0]);p.setHeightMm(d[1]);p.setDepthMm(d[2]);
        var hide=new ArrayList<>(t.hiddenParts());hide.remove(Integer.valueOf(index));if(hidden.isSelected())hide.add(index);
        Template next=new Template(t.templateId(),t.revision()+1,t.parts().size()==1?p.getName():t.name(),parts,t.connectors(),t.partPoses(),hide,t.rowPair());
        editor.commit(FreeStructureOps.replaceSnapshot(editor.assembly(),i.id(),next));
    }
    void surfaceMode(int value){editor.interaction.cancel();mode=value;createPoint.setSelected(value==1);movePoint.setSelected(value==2);editor.view.reload();}
    int surfaceMode(){return mode;}
    String connectorName(){return required(connectorName);}
    String compatibility(){return required(compatibility);}
    double twist(){return ((Number)twist.getValue()).doubleValue();}
    private void refreshTowers(){Integer old=(Integer)towers.getSelectedItem();towers.removeAllItems();Screen s=(Screen)screens.getSelectedItem();
        if(s!=null){var setup=StructureCurveMath.setupOf(s,editor.model.typeOf(s),editor.model.getWorkspace());for(int k=0;k<setup.towerCount();k++)towers.addItem(k);}
        if(old!=null&&old<towers.getItemCount())towers.setSelectedItem(old);
        alongside.setEnabled(towers.getItemCount()>0);replace.setEnabled(s!=null&&(s.isStructureManualLayout()||StructureCurveMath.separateTowers(s))&&towers.getItemCount()>0);

    }
    private void place(boolean instead){Template t=editor.chosenTemplate();if(t==null)throw new IllegalArgumentException(t("chooseSymbol"));
        Screen screen=(Screen)screens.getSelectedItem();
        Assembly a=editor.assembly();if(a==null||!java.util.Objects.equals(a.screenId(),screen.getId()))
            a=editor.scene().getFreeStructureAssemblies().stream().filter(x->screen.getId().equals(x.screenId())).findFirst().orElseGet(()->Assembly.forScreen(screen.getName(),screen.getId()));
        var next=editor.model.placeStructureSymbol(a,t,(Screen)screens.getSelectedItem(),(Integer)towers.getSelectedItem(),instead);editor.chooseInserted(next);
    }
}
