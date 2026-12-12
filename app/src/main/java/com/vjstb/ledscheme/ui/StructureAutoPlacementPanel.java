package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.FreeStructureTemplatePanel.t;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.ScreenMountType;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.StructureTemplateRow;
import com.vjstb.ledscheme.model.FreeStructure.*;
import java.awt.*;
import javax.swing.*;

/** An explicit proposal, never a live auto mode. The proposal is detached until Apply. */
final class StructureAutoPlacementPanel extends JPanel {
    private final AppModel model;
    private final FreeStructureEditorPanel editor;
    private final JPanel proposal=new JPanel();
    private final JSpinner count=new JSpinner(new SpinnerNumberModel(0,0,500,1));
    private final JSpinner gap=new JSpinner(new SpinnerNumberModel(100d,1d,30000d,10d));
    private final JCheckBox replace=new JCheckBox(t("replaceTowersConfirm"));
    private final JButton apply=new JButton(t("applyArrangement"));
    final JButton open=new JButton(t("arrangeOnce"));
    private final JLabel result=new JLabel(" ");
    private final JComboBox<Object> source=new JComboBox<>();
    private final JPanel standard=new JPanel(new GridLayout(0,1,6,6));
    private final JLabel rowHint=new JLabel();
    private StructureTemplateRow.Proposal row;
    private boolean filling;
    private String screenId;
    StructureAutoPlacementPanel(AppModel model,FreeStructureEditorPanel editor){
        super(new BorderLayout(4,4));this.model=model;this.editor=editor;
        proposal.setLayout(new BoxLayout(proposal,BoxLayout.Y_AXIS));
        open.setName("structure.arrangeOnce");add(open,BorderLayout.NORTH);
        count.setName("structure.autoCount");gap.setName("structure.autoGap");replace.setName("structure.replaceTowers");apply.setName("structure.applyArrangement");
        source.setName("structure.autoSource");source.setRenderer(new DefaultListCellRenderer(){@Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f){
            return super.getListCellRendererComponent(l,v instanceof Template tp?tp.name():t("rowStandard"),i,s,f);}});
        JLabel sourceLabel=new JLabel(t("rowSource"));sourceLabel.setLabelFor(source);proposal.add(sourceLabel);proposal.add(source);
        standard.add(new JLabel(t("proposedCount")));standard.add(count);
        standard.add(new JLabel(t("proposedGap")));standard.add(gap);proposal.add(standard);
        rowHint.setText("<html><body style='width:170px'>"+t("rowContract")+"</body></html>");rowHint.setBorder(BorderFactory.createEmptyBorder(5,0,5,0));proposal.add(rowHint);
        result.setName("structure.rowResult");result.setBorder(BorderFactory.createEmptyBorder(4,0,4,0));
        proposal.add(result);replace.setText("<html>"+t("replaceTowersConfirm")+"</html>");proposal.add(replace);
        JButton cancel=new JButton(t("cancel"));cancel.setName("structure.cancelArrangement");
        proposal.add(apply);proposal.add(cancel);add(proposal,BorderLayout.CENTER);proposal.setVisible(false);
        open.addActionListener(e->{if(proposal.isVisible()){cancel();return;}Screen s=model.getCurrentScreen();if(s==null)return;
            filling=true;source.removeAllItems();source.addItem(t("rowStandard"));for(Template tp:model.getFreeStructureTemplates())source.addItem(tp);source.setSelectedIndex(0);
            screenId=s.getId();count.setValue(s.getStructureSeparateTowerCount());gap.setValue(Math.max(100,s.getStructureTowerGapMm()));filling=false;
            replace.setSelected(false);proposal.setVisible(true);preview();});
        count.addChangeListener(e->{if(proposal.isVisible())preview();});gap.addChangeListener(e->{if(proposal.isVisible())preview();});
        replace.addActionListener(e->preview());cancel.addActionListener(e->cancel());
        source.addActionListener(e->{if(!filling&&proposal.isVisible())preview();});
        apply.addActionListener(e->{Screen s=model.getCurrentScreen();if(s==null||!s.getId().equals(screenId))return;
            if(source.getSelectedItem() instanceof Template){
                if(row==null||!apply.isEnabled())return;
                // Immutable preview is exactly what gets added. No existing assemblies/towers are replaced.
                model.setFreeStructureAssembly(row.assembly());cancel();return;
            }
            if(hasExisting(s)&&!replace.isSelected())return;
            try{model.arrangeStructureOnce(s,((Number)count.getValue()).intValue(),((Number)gap.getValue()).doubleValue());cancel();}
            catch(RuntimeException ex){result.setText(ex.getMessage());}});
        refresh();
    }
    private boolean hasExisting(Screen s){return !s.getStructureFrameCells().isEmpty()||!s.getStructureTowerPlacements().isEmpty();}
    private void preview(){Screen s=model.getCurrentScreen();if(s==null||!s.getId().equals(screenId))return;
        if(filling)return;
        row=null;editor.previewRow(null);boolean template=source.getSelectedItem() instanceof Template;
        standard.setVisible(!template);rowHint.setVisible(template);replace.setVisible(!template&&hasExisting(s));
        apply.setText(t(template?"rowAdd":"applyArrangement"));
        result.setForeground(UIManager.getColor("Label.foreground"));
        try{if(template){
                editor.previewTowers(null);row=StructureTemplateRow.preview(s,model.typeOf(s),(Template)source.getSelectedItem());
                editor.previewRow(row.assembly());apply.setEnabled(true);
                result.setText("<html><body style='width:170px'>"+com.vjstb.ledscheme.i18n.UiText.get("freeStructure","rowResult",row.assembly().instances().size(),Math.round(row.end()),Math.round(row.width()))+"</body></html>");
            }else{Screen draft=model.previewAutomaticStructure(s,((Number)count.getValue()).intValue(),((Number)gap.getValue()).doubleValue());
            editor.previewTowers(draft);result.setText(t("proposedTowers")+": "+draft.getStructureTowerPlacements().size());
            replace.setVisible(hasExisting(s));apply.setEnabled(!hasExisting(s)||replace.isSelected());
            }
        }catch(RuntimeException ex){row=null;rowHint.setVisible(false);editor.previewRow(null);editor.previewTowers(null);apply.setEnabled(false);result.setForeground(Palette.WARN);result.setText("<html><body style='width:170px'>"+ex.getMessage()+"</body></html>");}
        for(Component c:proposal.getComponents())if(c instanceof JComponent jc){jc.setAlignmentX(LEFT_ALIGNMENT);jc.setMaximumSize(new Dimension(Integer.MAX_VALUE,jc.getPreferredSize().height));}
        revalidate();repaint();
    }
    void refresh(){Screen s=model.getCurrentScreen();open.setEnabled(s!=null&&s.getMountType()==ScreenMountType.STRUCTURE&&model.typeOf(s)!=null);
        if(proposal.isVisible())cancel();}
    void cancel(){row=null;editor.previewRow(null);if(proposal.isVisible()){proposal.setVisible(false);editor.previewTowers(null);revalidate();repaint();}}
}
